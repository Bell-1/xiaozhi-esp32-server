import json
import uuid
import base64
import requests

from urllib.parse import quote

from config.logger import setup_logging
from core.utils.util import check_model_key
from core.providers.tts.base import TTSProviderBase


TAG = __name__
logger = setup_logging()


class TTSProvider(TTSProviderBase):
    """豆包语音合成大模型 3.0（HTTP 单向流式）"""

    def __init__(self, config, delete_audio_file):
        super().__init__(config, delete_audio_file)
        self.api_key = config.get("api_key")
        self.model_id = config.get("model_id", "doubao-seed-tts-3.0")
        self.language_code = config.get("language_code", "zh")
        self.api_url = config.get(
            "api_url", "https://voice.cn-beijing.volces.com/api/v3/text-to-speech"
        )
        if config.get("private_voice"):
            self.voice = config.get("private_voice")
        else:
            self.voice = config.get("voice") or config.get("speaker")

        raw_format = config.get("output_format") or {}
        self.output_format = {
            "format": raw_format.get("format", "mp3"),
            "sample_rate": int(raw_format.get("sample_rate", 24000)),
        }
        if self.output_format["format"] in ("mp3", "ogg_opus"):
            self.output_format["bit_rate"] = int(raw_format.get("bit_rate", 64000))
        self.audio_file_type = self.output_format["format"]

        self.voice_settings = config.get("voice_settings") or {}
        self.text_normalization = config.get("text_normalization", True)
        self.enable_markdown_filter = config.get("enable_markdown_filter", False)
        self.request_timeout = float(
            config.get("request_timeout", self.tts_timeout or 30)
        )

        model_key_msg = check_model_key("TTS", self.api_key)
        if model_key_msg:
            logger.bind(tag=TAG).error(model_key_msg)

    async def text_to_speak(self, text, output_file):
        if not self.voice:
            raise Exception("豆包TTS3.0 未配置音色")

        url = f"{self.api_url}/{quote(self.voice, safe='')}/streaming"
        headers = {
            "X-Api-Key": self.api_key or "",
            "Content-Type": "application/json",
            "X-Request-Id": str(uuid.uuid4()),
        }
        payload = {
            "text": text,
            "model_id": self.model_id,
            "language_code": self.language_code,
            "output_format": self.output_format,
            "text_normalization": self.text_normalization,
            "enable_markdown_filter": self.enable_markdown_filter,
            "session_id": str(uuid.uuid4()),
        }
        if self.voice_settings:
            payload["voice_settings"] = self.voice_settings

        audio_bytes = bytearray()
        with requests.post(
            url,
            json=payload,
            headers=headers,
            stream=True,
            timeout=self.request_timeout,
        ) as resp:
            if resp.status_code != 200:
                raise Exception(
                    f"{__name__} status_code: {resp.status_code} response: {resp.text[:300]}"
                )
            for raw_line in resp.iter_lines(decode_unicode=False):
                if not raw_line:
                    continue
                try:
                    event = json.loads(raw_line)
                except Exception:
                    continue
                event_type = event.get("event")
                if event_type == "audio":
                    audio_data = event.get("audio")
                    if audio_data:
                        audio_bytes.extend(base64.b64decode(audio_data))
                elif event_type == "error":
                    error = event.get("error") or {}
                    raise Exception(
                        f"{__name__} error: {error.get('code')} {error.get('message')}"
                    )
                elif event_type == "final":
                    if event.get("reason") == "TTS_STREAM_FINAL_REASON_CLOSED":
                        break

        if not audio_bytes:
            raise Exception(f"{__name__} 未返回音频数据")
        result = bytes(audio_bytes)
        if output_file:
            with open(output_file, "wb") as file_to_save:
                file_to_save.write(result)
            return None
        return result
