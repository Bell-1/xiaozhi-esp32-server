import asyncio
import json
import os
import tempfile

import requests
from aiohttp import web

from config.logger import setup_logging

TAG = __name__

DEFAULT_PREVIEW_TEXT = "你好呀，很高兴认识你。今天想聊点什么，还是听我讲个有趣的小故事？"

# 按音色特征挑选的试听文案，避免所有音色都只念同一句问候
PREVIEW_TEXTS = {
    "taiwan": "嗨，你好呀！今天天气超好的耶，我们一起出去走走吧，顺便聊聊天嘛。",
    "cantonese": "你好呀，我係你嘅新朋友，今日天气好唔错，一齐出去行下啦。",
    "sichuan": "你好嘛！今天天气巴适得很，走嘛，我们一起去耍一下噻。",
    "henan": "恁好呀！今儿个天气可中，咱一块儿出去转转吧，中不中？",
    "child": "哇，你好呀！我是你的新朋友，今天想听我给你讲一个超级有趣的故事吗？",
    "news": "各位听众朋友大家好，欢迎收听今天的节目，下面我们来看一则最新的消息。",
    "story": "从前有一座小房子，住着一只爱冒险的小猫，故事呀，就从这里开始啦。",
    "male": "你好，我是你的新搭档。今天有什么想聊的，不管是开心的还是烦心的，都可以跟我说。",
    "female_1": "你好呀，很高兴认识你。今天阳光正好，要不要坐下来聊聊天，说说你最近的小心情？",
    "female_2": "嗨，你来啦！我刚泡好一杯热茶，正好想听你讲讲今天遇到的有趣事儿。",
}

# 关键词 -> 文案类别（按顺序匹配，方言、童声优先于性别）
PREVIEW_KEYWORDS = [
    ("taiwan", "taiwan"), ("台湾", "taiwan"), ("臺", "taiwan"),
    ("cantonese", "cantonese"), ("粤语", "cantonese"), ("粤", "cantonese"),
    ("sichuan", "sichuan"), ("四川", "sichuan"),
    ("henan", "henan"), ("河南", "henan"),
    ("tiancai", "child"), ("童声", "child"), ("child", "child"),
    ("boy", "child"), ("girl", "child"), ("kid", "child"),
    ("news", "news"), ("播报", "news"), ("新闻", "news"),
    ("story", "story"), ("故事", "story"),
]

MIME_BY_FORMAT = {
    "mp3": "audio/mpeg",
    "wav": "audio/wav",
    "ogg": "audio/ogg",
    "opus": "audio/ogg",
}


class TtsPreviewHandler:
    """运营后台音色试听生成接口（内部调用）"""

    def __init__(self, config: dict):
        self.config = config
        self.logger = setup_logging()

    def _authorized(self, request) -> bool:
        secret = (self.config.get("manager-api") or {}).get("secret")
        if not secret:
            return True
        return request.headers.get("Authorization", "") == f"Bearer {secret}"

    async def handle_post(self, request):
        if not self._authorized(request):
            return web.json_response({"code": 1, "msg": "未授权的内部调用"}, status=401)

        try:
            body = await request.json()
        except Exception:
            return web.json_response({"code": 1, "msg": "请求体格式错误"}, status=400)

        model_config = body.get("ttsModelConfig") or {}
        voice_code = (body.get("voiceCode") or "").strip()
        voice_name = (body.get("voiceName") or "").strip()
        model_code = body.get("modelCode") or "TTS"
        text = (body.get("text") or "").strip() or self._preview_text(voice_code, voice_name)
        if not isinstance(model_config, dict) or not model_config:
            return web.json_response({"code": 1, "msg": "缺少 TTS 模型配置"}, status=400)
        if not voice_code:
            return web.json_response({"code": 1, "msg": "缺少音色编码"}, status=400)

        try:
            audio, audio_format = await asyncio.get_running_loop().run_in_executor(
                None, lambda: self._synthesize(model_config, model_code, voice_code, text)
            )
        except Exception as e:
            message = str(e)
            self.logger.bind(tag=TAG).warning(f"生成试听失败: {message}")
            if "resource ID is mismatched" in message:
                message = (
                    "该音色编码与豆包3.0不匹配，请使用豆包3.0音色"
                    "（编码通常以 _v3_uranus_bigtts 结尾，例如 multi_female_tuanzi_v3_uranus_bigtts）"
                )
            elif "Engine return error code: 418" in message:
                message = "该音色编码在所选运营商下不可用，请检查音色编码是否正确"
            return web.json_response({"code": 1, "msg": message}, status=400)

        return web.Response(
            body=audio,
            content_type=MIME_BY_FORMAT.get(audio_format, "application/octet-stream"),
            headers={"X-Audio-Format": audio_format},
        )

    def _preview_text(self, voice_code: str, voice_name: str) -> str:
        """根据音色编码/名称推断特征，挑选更有辨识度的试听文案"""
        haystack = f"{voice_name} {voice_code}".lower()
        for keyword, category in PREVIEW_KEYWORDS:
            if keyword in haystack:
                return PREVIEW_TEXTS[category]

        if "female" in haystack or "女" in haystack:
            index = sum(ord(c) for c in voice_code) % 2 + 1
            return PREVIEW_TEXTS[f"female_{index}"]
        if "male" in haystack or "男" in haystack:
            return PREVIEW_TEXTS["male"]
        return DEFAULT_PREVIEW_TEXT

    def _synthesize(self, model_config, model_code, voice_code, text):
        tts_type = model_config.get("type") or model_code
        if tts_type in ("aliyun", "aliyun_stream"):
            return self._synth_aliyun(model_config, voice_code, text), "mp3"
        if tts_type == "doubao_v3":
            return self._synth_doubao_v3(model_config, voice_code, text), "mp3"
        return self._synth_by_provider(model_config, model_code, tts_type, voice_code, text)

    def _synth_aliyun(self, config, voice_code, text):
        """阿里云语音合成 REST 接口，兼容流式模型的音色"""
        from core.providers.tts.aliyun import AccessToken

        access_key_id = config.get("access_key_id", "")
        access_key_secret = config.get("access_key_secret", "")
        host = config.get("host", "nls-gateway-cn-shanghai.aliyuncs.com")
        token, _ = AccessToken.create_token(access_key_id, access_key_secret, 30)
        if not token:
            raise RuntimeError("获取阿里云 Token 失败")

        payload = {
            "appkey": config.get("appkey", ""),
            "token": token,
            "text": text,
            "format": "mp3",
            "sample_rate": 24000,
            "voice": voice_code,
            "volume": config.get("volume", 50),
            "speech_rate": config.get("speech_rate", 0),
            "pitch_rate": config.get("pitch_rate", 0),
        }
        resp = requests.post(
            f"https://{host}/stream/v1/tts",
            json.dumps(payload, ensure_ascii=False),
            headers={"Content-Type": "application/json"},
            timeout=40,
        )
        if not resp.headers.get("Content-Type", "").startswith("audio/"):
            raise RuntimeError(f"阿里云合成失败: HTTP {resp.status_code} {resp.content[:200]}")
        return resp.content

    def _synth_doubao_v3(self, config, voice_code, text):
        from core.providers.tts.doubao_v3 import TTSProvider as DoubaoV3Provider

        cfg = dict(config)
        cfg["voice"] = voice_code
        output_format = dict(cfg.get("output_format") or {})
        output_format.update({"format": "mp3", "sample_rate": 24000, "bit_rate": 64000})
        cfg["output_format"] = output_format
        provider = DoubaoV3Provider(cfg, False)

        fd, path = tempfile.mkstemp(suffix=".mp3")
        os.close(fd)
        try:
            asyncio.run(provider.text_to_speak(text, path))
            with open(path, "rb") as f:
                return f.read()
        finally:
            try:
                os.remove(path)
            except OSError:
                pass

    def _synth_by_provider(self, config, model_code, tts_type, voice_code, text):
        from core.utils.modules_initialize import initialize_tts

        tts_config = dict(config)
        tts_config["type"] = tts_type
        tts_config["voice"] = voice_code
        tts_config.setdefault("speaker", voice_code)
        tts_config["output_dir"] = "tmp/"
        os.makedirs("tmp", exist_ok=True)

        full_config = {
            "selected_module": {"TTS": tts_type},
            "TTS": {tts_type: tts_config},
            "delete_audio": False,
        }
        tts = initialize_tts(full_config)
        path = tts.to_tts(text)
        if isinstance(path, list) or not path or not os.path.exists(path):
            raise RuntimeError("当前运营商暂不支持一键生成试听，请手动填写试听地址")
        try:
            with open(path, "rb") as f:
                audio = f.read()
        finally:
            try:
                os.remove(path)
            except OSError:
                pass

        audio_format = (getattr(tts, "audio_file_type", None) or "wav").lower()
        if audio_format not in MIME_BY_FORMAT:
            raise RuntimeError(f"当前运营商输出格式 {audio_format} 暂不支持试听")
        return audio, audio_format
