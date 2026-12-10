import time
import json
import asyncio
from typing import TYPE_CHECKING

if TYPE_CHECKING:
    from core.connection import ConnectionHandler
from core.utils.util import audio_to_data, strip_wakeup_prefix, detect_sleep_intent
from core.utils.voiceprint_provider import UNKNOWN_SPEAKER_NAME
from core.handle.abortHandle import handleAbortMessage
from core.handle.intentHandler import handle_user_intent
from core.utils.output_counter import check_device_output_limit
from core.handle.sendAudioHandle import send_stt_message, SentenceType

TAG = __name__


async def handleAudioMessage(conn: "ConnectionHandler", pcm_frame):
    # 当前片段是否有人说话
    have_voice = conn.vad.is_vad(conn, pcm_frame)
    # 如果设备刚刚被唤醒，短暂忽略VAD检测
    if hasattr(conn, "just_woken_up") and conn.just_woken_up:
        have_voice = False
        # 设置一个短暂延迟后恢复VAD检测
        if not hasattr(conn, "vad_resume_task") or conn.vad_resume_task.done():
            conn.vad_resume_task = asyncio.create_task(resume_vad_detection(conn))
        return
    # 服务端AEC功能需要实时触发打断
    if conn.client_aec and have_voice:
        if conn.client_is_speaking and conn.client_listen_mode != "manual":
            await handleAbortMessage(conn)
    # 设备长时间空闲检测，用于say goodbye
    await no_voice_close_connect(conn, have_voice)
    # 接收音频
    await conn.asr.receive_audio(conn, pcm_frame, have_voice)


async def resume_vad_detection(conn: "ConnectionHandler"):
    # 唤醒应答很短，只需要短暂忽略回声，尽快恢复拾音，方便唤醒后立刻说话
    ignore_seconds = float(conn.config.get("wakeup_vad_ignore_seconds", 0.6))
    await asyncio.sleep(ignore_seconds)
    conn.just_woken_up = False


async def startToChat(conn: "ConnectionHandler", text, speaker=None):
    """speaker: 本轮声纹身份快照，随调用链传递。"""
    # 检查输入是否是JSON格式（包含说话人信息）
    speaker_name = None
    actual_text = text
    # 本轮 ASR 返回的语音情绪（FunASR 等支持时才有），供情感感知使用
    emotion = None

    try:
        # 尝试解析JSON格式的输入
        if text.strip().startswith("{") and text.strip().endswith("}"):
            data = json.loads(text)
            if "speaker" in data and "content" in data:
                speaker_name = data["speaker"]
                actual_content = data["content"]
                emotion = data.get("emotion")
                conn.logger.bind(tag=TAG).info(f"解析到说话人信息: {speaker_name}")

                # 仅在该说话人首次出现时保留 {"speaker":...} JSON，让模型自然称呼一次；
                # 后续轮降为纯文本，避免每轮重复出现名字诱导模型反复称呼
                if speaker_name not in conn.introduced_speakers:
                    conn.introduced_speakers.add(speaker_name)
                    actual_text = text
                else:
                    actual_text = actual_content
            elif "content" in data:
                # FunASR 等返回 {"content","language","emotion"}：只把识别正文交给 LLM，
                # 否则整段 JSON 会进入对话历史
                actual_text = data["content"]
                emotion = data.get("emotion")
    except (json.JSONDecodeError, KeyError):
        # 如果解析失败，继续使用原始文本
        pass

    conn.asr_emotion = emotion

    # 说话人名供提示词注入；声纹身份走 speaker 快照，不挂连接
    conn.current_speaker = speaker_name
    # 记录最近一次成功识别的说话人，供短句/噪声导致本轮漏识别时沿用
    if speaker_name and speaker_name != UNKNOWN_SPEAKER_NAME:
        conn.last_known_speaker = speaker_name
        conn.last_known_speaker_time = time.time()

    # 用户已经开口，立即取消等待中的沉默接话
    try:
        conn.cancel_silence_followup()
    except Exception:
        pass

    # 唤醒词和问题一起说出时（如“你好小智今天天气怎么样”），去掉开头唤醒词直接回答
    wakeup_words = conn.config.get("wakeup_words") or []
    if actual_text:
        if actual_text.lstrip().startswith("{"):
            try:
                obj = json.loads(actual_text)
                if isinstance(obj, dict) and isinstance(obj.get("content"), str):
                    rest = strip_wakeup_prefix(obj["content"], wakeup_words)
                    if rest != obj["content"]:
                        obj["content"] = rest
                        actual_text = json.dumps(obj, ensure_ascii=False)
            except (json.JSONDecodeError, TypeError):
                pass
        else:
            actual_text = strip_wakeup_prefix(actual_text, wakeup_words)

    # 明确的休眠/告别意图（退下吧、我要睡了、拜拜等）优先处理，直接进入休眠
    if detect_sleep_intent(actual_text):
        await enter_sleep(conn, actual_text)
        return

    if conn.need_bind:
        await check_bind_device(conn)
        return

    # 如果当日的输出字数大于限定的字数
    if conn.max_output_size > 0:
        if check_device_output_limit(
            conn.headers.get("device-id"), conn.max_output_size
        ):
            await max_out_size(conn)
            return

    # manual 模式下不打断正在播放的内容
    if conn.client_is_speaking and conn.client_listen_mode != "manual":
        await handleAbortMessage(conn)

    # 对话前按需刷新设备私有配置，使角色提示词/音色切换在下次对话生效
    try:
        await conn.refresh_private_config_if_stale()
    except Exception:
        pass

    # 首先进行意图分析，使用实际文本内容
    intent_handled = await handle_user_intent(conn, actual_text, speaker=speaker)

    if intent_handled:
        # 如果意图已被处理，不再进行聊天
        return

    # 意图未被处理，继续常规聊天流程，使用实际文本内容
    await send_stt_message(conn, actual_text)

    # 准备开始新会话
    conn.client_abort = False

    conn.executor.submit(conn.chat, actual_text, depth=0, speaker=speaker)


async def enter_sleep(conn: "ConnectionHandler", reason: str = ""):
    """识别到明确的休眠意图后，立即停止当前播报并进入休眠。"""
    conn.logger.bind(tag=TAG).info(f"识别到休眠意图，进入休眠: {reason}")
    conn.close_after_chat = True
    conn.client_abort = True
    try:
        conn.clear_queues()
    except Exception:
        pass
    await conn.close()


async def no_voice_close_connect(conn: "ConnectionHandler", have_voice):
    if have_voice:
        conn.last_activity_time = time.time() * 1000
        return
    # 只有在已经初始化过时间戳的情况下才进行超时检查
    if conn.last_activity_time > 0.0:
        no_voice_time = time.time() * 1000 - conn.last_activity_time
        close_connection_no_voice_time = int(
            conn.config.get("close_connection_no_voice_time", 30)
        )
        # <=0 表示不因长时间无语音断开连接（休眠时保持在线）
        if close_connection_no_voice_time <= 0:
            return
        if (
            not conn.close_after_chat
            and no_voice_time > 1000 * close_connection_no_voice_time
        ):
            # 还有未触发的提醒/闹钟时保持连接，否则到点无法播放
            try:
                from core.utils import scheduled_tasks as st
                if st.has_pending(conn.device_id):
                    return
            except Exception:
                pass
            conn.close_after_chat = True
            conn.client_abort = False
            # 静默休眠：不播放提示音，close() 会先把表情切到睡眠状态
            conn.logger.bind(tag=TAG).info("长时间无语音，静默结束会话")
            await conn.close()


async def max_out_size(conn: "ConnectionHandler"):
    # 播放超出最大输出字数的提示
    conn.client_abort = False
    text = "不好意思，我现在有点事情要忙，明天这个时候我们再聊，约好了哦！明天不见不散，拜拜！"
    await send_stt_message(conn, text)
    file_path = "config/assets/max_output_size.wav"
    opus_packets = await audio_to_data(file_path)
    conn.tts.tts_audio_queue.put((SentenceType.LAST, opus_packets, text))
    conn.close_after_chat = True


async def check_bind_device(conn: "ConnectionHandler"):
    if conn.bind_code:
        # 确保bind_code是6位数字
        if len(conn.bind_code) != 6:
            conn.logger.bind(tag=TAG).error(f"无效的绑定码格式: {conn.bind_code}")
            text = "绑定码格式错误，请检查配置。"
            await send_stt_message(conn, text)
            return

        text = f"请登录控制面板，输入{conn.bind_code}，绑定设备。"
        await send_stt_message(conn, text)

        # 播放提示音
        music_path = "config/assets/bind_code.wav"
        opus_packets = await audio_to_data(music_path)
        conn.tts.tts_audio_queue.put((SentenceType.FIRST, opus_packets, text))

        # 逐个播放数字
        for i in range(6):  # 确保只播放6位数字
            try:
                digit = conn.bind_code[i]
                num_path = f"config/assets/bind_code/{digit}.wav"
                num_packets = await audio_to_data(num_path)
                conn.tts.tts_audio_queue.put((SentenceType.MIDDLE, num_packets, None))
            except Exception as e:
                conn.logger.bind(tag=TAG).error(f"播放数字音频失败: {e}")
                continue
        conn.tts.tts_audio_queue.put((SentenceType.LAST, [], None))
    else:
        # 播放未绑定提示
        conn.client_abort = False
        text = f"没有找到该设备的版本信息，请正确配置 OTA地址，然后重新编译固件。"
        await send_stt_message(conn, text)
        music_path = "config/assets/bind_not_found.wav"
        opus_packets = await audio_to_data(music_path)
        conn.tts.tts_audio_queue.put((SentenceType.LAST, opus_packets, text))
