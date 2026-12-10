import re
import time
import json
import uuid
import random
import asyncio
from typing import TYPE_CHECKING
from config.logger import setup_logging

if TYPE_CHECKING:
    from core.connection import ConnectionHandler
from core.utils.dialogue import Message
from core.utils.util import audio_to_data, audio_file_to_wav_bytes
from core.providers.tts.dto.dto import SentenceType
from core.utils.wakeup_word import WakeupWordsConfig
from core.handle.sendAudioHandle import sendAudioMessage, send_tts_message
from core.utils.util import remove_punctuation_and_length, opus_datas_to_wav_bytes
from core.providers.tools.device_mcp import (
    MCPClient,
    send_mcp_initialize_message,
    send_mcp_tools_list_request,
)

TAG = __name__
_wakeup_logger = setup_logging()

WAKEUP_CONFIG = {
    "refresh_time": 10,
    # 唤醒应答只回两三个字的极短口语回应，避免孩子等待一长串文案
    "responses": [
        "在呢。",
        "我在呢。",
        "我在。",
        "您说。",
        "诶。",
        "怎么了？",
    ],
}

# 允许缓存的短应答文案；命中旧的长文案（如“我一直都在呢，您请说。”）时自动换成短应答
SHORT_WAKEUP_TEXTS = set(WAKEUP_CONFIG["responses"])

# 唤醒时常带的称呼/语气词，去掉后只剩唤醒词就按纯唤醒处理
_WAKEUP_FILLERS = (
    "你好", "您好", "嗨", "嘿", "喂",
    "小智", "小志", "小助手", "在吗", "在不在",
    "呀", "啊", "哦", "啦", "呢",
)


def _wakeup_words(conn: "ConnectionHandler"):
    words = conn.config.get("wakeup_words") or []
    if isinstance(words, str):
        words = re.split(r"[;；,，]", words)
    return [str(w).strip() for w in words if str(w).strip()]


def _normalize_wakeup_word(word):
    _, filtered = remove_punctuation_and_length(word)
    return filtered


def is_pure_wakeup_text(conn: "ConnectionHandler", filtered_text):
    """判断一句话是否只是唤醒词（允许“你好毛球”“毛球毛球”“毛球呀”等变体）。"""
    if not filtered_text:
        return False
    words = [
        w for w in (_normalize_wakeup_word(x) for x in _wakeup_words(conn)) if w
    ]
    if not words:
        return False
    if filtered_text in words:
        return True
    # 必须真的包含唤醒词，避免把普通短句误判成唤醒
    if not any(w in filtered_text for w in words):
        return False

    rest = filtered_text
    for token in _WAKEUP_FILLERS:
        rest = rest.replace(token, "")
    for word in sorted(words, key=len, reverse=True):
        rest = rest.replace(word, "")
    return rest == ""

# 创建全局的唤醒词配置管理器
wakeup_words_config = WakeupWordsConfig()

# 用于防止并发调用wakeupWordsResponse的锁
_wakeup_response_lock = asyncio.Lock()


async def handleHelloMessage(conn: "ConnectionHandler", msg_json):
    """处理hello消息"""
    audio_params = msg_json.get("audio_params")
    if audio_params:
        format = audio_params.get("format")
        conn.logger.bind(tag=TAG).debug(f"客户端音频格式: {format}")
        conn.audio_format = format
        conn.welcome_msg["audio_params"] = audio_params
    features = msg_json.get("features")
    if features:
        conn.logger.bind(tag=TAG).debug(f"客户端特性: {features}")
        conn.features = features
        emotions = features.get("emotions")
        if isinstance(emotions, list) and emotions:
            conn.device_emotions = {str(name) for name in emotions}
            conn.logger.bind(tag=TAG).debug(
                f"设备支持情绪: {sorted(conn.device_emotions)}"
            )
        else:
            conn.device_emotions = None
        if features.get("mcp"):
            conn.logger.bind(tag=TAG).debug("客户端支持MCP")
            conn.mcp_client = MCPClient()
        if features.get("aec"):
            conn.logger.bind(tag=TAG).debug("客户端启用了服务端AEC")
            conn.client_aec = True

    await conn.websocket.send(json.dumps(conn.welcome_msg))

    # The device waits for the server hello before processing MCP messages.
    if features and features.get("mcp"):
        asyncio.create_task(send_mcp_initialize_message(conn))
        # 并发预发 tools/list，让帧排在 audio 流之前到达 client
        asyncio.create_task(send_mcp_tools_list_request(conn))


async def _wait_tts_ready(conn: "ConnectionHandler", timeout=3):
    start_time = time.time()
    while time.time() - start_time < timeout:
        if conn.tts:
            return True
        await asyncio.sleep(0.1)
    return False


async def speak_short_wakeup(conn: "ConnectionHandler", start_ts=None):
    """播放一句两三个字的唤醒应答，返回是否成功。

    快速路径完全不依赖 TTS 初始化：唤醒音频在启动/连接时已预热进内存，
    检测到唤醒词后只需要取缓存并发送首帧。
    """
    t0 = start_ts or time.time()

    voice = getattr(getattr(conn, "tts", None), "voice", "default") or "default"
    response = wakeup_words_config.get_wakeup_response(voice)
    stale_response = bool(response) and response.get("text") not in SHORT_WAKEUP_TEXTS

    opus_packets = None
    text = "在呢。"
    if response and not stale_response and response.get("file_path"):
        try:
            opus_packets = await audio_to_data(response["file_path"], use_cache=True)
            text = response.get("text") or text
        except Exception:
            opus_packets = None

    if not opus_packets:
        # 缓存缺失时才需要 TTS，即时合成一句“在呢”
        if not await _wait_tts_ready(conn):
            return False
        try:
            result = await asyncio.to_thread(conn.tts.to_tts, text)
            if isinstance(result, str) and result:
                opus_packets = await audio_to_data(result, use_cache=False)
            elif result:
                opus_packets = result
        except Exception:
            opus_packets = None
    if not opus_packets:
        # 最后的兜底：内置短音频
        opus_packets = await audio_to_data(
            "config/assets/wakeup_words_short.wav", use_cache=True
        )

    conn.just_woken_up = True
    conn.client_abort = False
    conn.sentence_id = str(uuid.uuid4().hex)
    conn.dialogue.put(Message(role="assistant", content=text))

    await send_tts_message(conn, "start")
    await sendAudioMessage(conn, SentenceType.FIRST, opus_packets, text)
    asyncio.create_task(_finish_wakeup_reply(conn))

    elapsed_ms = (time.time() - t0) * 1000
    conn.logger.bind(tag=TAG).info(
        f"播放唤醒词回复: {text}（首帧耗时 {elapsed_ms:.1f}ms）"
    )

    # 缓存无效时后台刷新，不影响本次极短应答
    if stale_response or not response or time.time() - response.get("time", 0) > WAKEUP_CONFIG["refresh_time"]:
        if not _wakeup_response_lock.locked():
            asyncio.create_task(wakeupWordsResponse(conn))
    return True


async def checkWakeupWords(conn: "ConnectionHandler", text):
    _, filtered_text = remove_punctuation_and_length(text)
    if not is_pure_wakeup_text(conn, filtered_text):
        return False

    return await speak_short_wakeup(conn)


async def _finish_wakeup_reply(conn: "ConnectionHandler"):
    """等音频队列清空后再发 stop（时序：全部音频帧→stop），期间不阻塞接收循环"""
    try:
        await sendAudioMessage(conn, SentenceType.LAST, [], None)
    except asyncio.CancelledError:
        raise
    except Exception as e:
        conn.logger.bind(tag=TAG).error(f"唤醒词回复收尾失败: {e}")


async def wakeupWordsResponse(conn: "ConnectionHandler"):
    if not conn.tts:
        return

    try:
        # 尝试获取锁，如果获取不到就返回
        if not await _wakeup_response_lock.acquire():
            return

        # 从预定义回复列表中随机选择一个回复
        result = random.choice(WAKEUP_CONFIG["responses"])
        if not result or len(result) == 0:
            return

        # 生成TTS音频
        tts_result = await asyncio.to_thread(conn.tts.to_tts, result)
        if not tts_result:
            return

        # 获取当前音色
        voice = getattr(conn.tts, "voice", "default")

        # 保留的 TTS 音频是文件路径而非 Opus 帧：直接转目标采样率 wav，跳过有损 Opus 往返
        if isinstance(tts_result, str):
            wav_bytes = await asyncio.to_thread(
                audio_file_to_wav_bytes, tts_result, conn.sample_rate
            )
        else:
            wav_bytes = opus_datas_to_wav_bytes(tts_result, sample_rate=conn.sample_rate)
        file_path = wakeup_words_config.generate_file_path(voice)
        with open(file_path, "wb") as f:
            f.write(wav_bytes)
        # 更新配置
        wakeup_words_config.update_wakeup_response(voice, file_path, result)
        # 覆写文件后 mtime 变化使旧缓存失效，此处立刻预编码新文件，
        # 下次唤醒直接命中缓存，编码成本不占用唤醒响应路径
        await audio_to_data(file_path, use_cache=True)
    finally:
        # 确保在任何情况下都释放锁
        if _wakeup_response_lock.locked():
            _wakeup_response_lock.release()


async def ensure_short_wakeup_response(conn: "ConnectionHandler"):
    """连接建立后在后台准备好短唤醒应答，并把 Opus 帧预热进内存。"""
    if not conn.tts:
        return
    voice = getattr(conn.tts, "voice", "default") or "default"
    try:
        response = wakeup_words_config.get_wakeup_response(voice)
        if not (response and response.get("text") in SHORT_WAKEUP_TEXTS):
            await wakeupWordsResponse(conn)
            response = wakeup_words_config.get_wakeup_response(voice)
        # 关键：提前把音频编码进缓存，唤醒时只剩取内存 + 发首帧
        if response and response.get("file_path"):
            await audio_to_data(response["file_path"], use_cache=True)
        await audio_to_data("config/assets/wakeup_words_short.wav", use_cache=True)
    except Exception as e:
        _wakeup_logger.bind(tag=TAG).warning(f"预生成唤醒应答失败: {e}")


async def preheat_wakeup_audio_cache(config=None):
    """进程启动时预热唤醒词音频编码缓存

    把 wakeup_words/{voice}.wav 在 Opus 编码结果一次性算好塞进全局 cache，
    后续每条连接上来就能直接命中，省掉 wav→PCM→Opus 的数百毫秒开销。
    """
    # 进程启动时 tts 还未初始化，从配置里取音色名，外加常见 fallback
    preheat_voices = ["default", "female-shaonv", "male-qn-jingying"]
    try:
        for provider in ((config or {}).get("TTS") or {}).values():
            if not isinstance(provider, dict):
                continue
            voice = provider.get("voice") or provider.get("private_voice")
            if voice and voice not in preheat_voices:
                preheat_voices.append(voice)
    except Exception:
        pass
    fallback_path = "config/assets/wakeup_words_short.wav"
    for voice in preheat_voices:
        file_path = fallback_path
        try:
            response = wakeup_words_config.get_wakeup_response(voice)
            if response and response.get("file_path"):
                file_path = response["file_path"]
            await audio_to_data(file_path, use_cache=True)
        except Exception as e:
            _wakeup_logger.bind(tag=TAG).warning(
                f"预热 voice={voice} 失败: {e}"
            )
