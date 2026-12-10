#!/usr/bin/env python3
# -*- coding:utf-8 -*-
"""大模型与语音链路可用性自检脚本。

在 xiaozhi-server 的虚拟环境中运行：
    .venv/bin/python check_llm_voice.py

检查项：
    1. 各服务端口是否在监听（8000/8001/8002/8003）
    2. LLM：读取智控台当前默认大模型配置并真实发起一次对话
    3. TTS：EdgeTTS 合成一段语音
    4. ASR：用 SenseVoiceSmall 识别上一步合成的语音，并与原文比对
    5. VAD：用 silero_vad.onnx 检测上一步语音中的语音概率
"""

import argparse
import asyncio
import difflib
import json
import os
import re
import socket
import subprocess
import sys
import tempfile
import time

PROJECT_DIR = os.path.dirname(os.path.abspath(__file__))
ASR_MODEL_DIR = os.path.join(PROJECT_DIR, "models", "SenseVoiceSmall")
VAD_MODEL_PATH = os.path.join(
    PROJECT_DIR,
    "models",
    "snakers4_silero-vad",
    "src",
    "silero_vad",
    "data",
    "silero_vad.onnx",
)

DEFAULT_TEXT = "小智小智，今天天气怎么样，给我讲个简短的笑话吧。"
DEFAULT_VOICE = "zh-CN-XiaoxiaoNeural"

results = []


def record(name, ok, detail):
    results.append({"name": name, "ok": ok, "detail": detail})
    print(f"[{'PASS' if ok else 'FAIL'}] {name}: {detail}")


def check_port(name, port, host="127.0.0.1", timeout=2):
    try:
        with socket.create_connection((host, port), timeout=timeout):
            record(name, True, f"{host}:{port} 正在监听")
            return True
    except OSError as e:
        record(name, False, f"{host}:{port} 无法连接: {e}")
        return False


def fetch_default_llm_from_mysql(args):
    """从智控台数据库读取默认 LLM 配置，返回 config_json。"""
    if not args.mysql_password:
        return None
    sql = (
        "SELECT config_json FROM ai_model_config "
        "WHERE model_type='LLM' AND is_default=1 LIMIT 1;"
    )
    cmd = [
        "mysql",
        f"-u{args.mysql_user}",
        f"-p{args.mysql_password}",
        "-N",
        "-B",
        args.mysql_db,
        "-e",
        sql,
    ]
    try:
        out = subprocess.run(
            cmd, capture_output=True, text=True, timeout=15
        )
    except FileNotFoundError:
        return None
    except subprocess.TimeoutExpired:
        return None
    if out.returncode != 0:
        print(f"  提示：读取 MySQL 默认模型配置失败：{out.stderr.strip()}")
        return None
    line = out.stdout.strip()
    if not line:
        return None
    try:
        return json.loads(line)
    except json.JSONDecodeError:
        return None


def resolve_llm_config(args):
    """优先使用数据库中的智控台配置，其次使用环境变量。"""
    cfg = fetch_default_llm_from_mysql(args)
    if cfg:
        base_url = (cfg.get("base_url") or "").rstrip("/")
        return {
            "source": "MySQL 智控台默认模型",
            "type": cfg.get("type", "openai"),
            "base_url": base_url,
            "model": cfg.get("model_name") or cfg.get("model") or "",
            "api_key": cfg.get("api_key", ""),
        }

    api_key = os.getenv("DEEPSEEK_API_KEY", "")
    if api_key:
        return {
            "source": "环境变量 DEEPSEEK_API_KEY",
            "type": "openai",
            "base_url": "https://api.deepseek.com/v1",
            "model": os.getenv("DEEPSEEK_MODEL", "deepseek-flash"),
            "api_key": api_key,
        }
    return None


def check_llm(args):
    cfg = resolve_llm_config(args)
    if not cfg:
        record(
            "LLM 对话",
            False,
            "未取到模型配置（MySQL 不可用且未设置 DEEPSEEK_API_KEY）",
        )
        return
    if cfg["type"] != "openai":
        record("LLM 对话", False, f"当前默认模型类型 {cfg['type']} 不是 OpenAI 兼容接口，脚本跳过")
        return
    if not cfg["api_key"] or "你的" in cfg["api_key"]:
        record("LLM 对话", False, "API Key 未配置，请在智控台「模型配置」中填写")
        return

    url = f"{cfg['base_url']}/chat/completions"
    payload = {
        "model": cfg["model"],
        "messages": [
            {"role": "system", "content": "你是小智，回答简洁，控制在两句话以内。"},
            {"role": "user", "content": args.text},
        ],
        # deepseek-flash 属于推理模型，预留足够的 token 给推理过程和正式回答
        "max_tokens": 512,
    }
    import httpx

    started = time.time()
    try:
        resp = httpx.post(
            url,
            headers={
                "Authorization": f"Bearer {cfg['api_key']}",
                "Content-Type": "application/json",
            },
            json=payload,
            timeout=60,
        )
        elapsed = time.time() - started
        if resp.status_code != 200:
            record("LLM 对话", False, f"HTTP {resp.status_code}: {resp.text[:200]}")
            return
        data = resp.json()
        message = data["choices"][0]["message"]
        content = (message.get("content") or "").strip()
        if not content:
            content = (message.get("reasoning_content") or "").strip()
        record(
            "LLM 对话",
            bool(content),
            f"{cfg['source']} / {cfg['model']} / {elapsed:.2f}s / 回复：{content[:80]}",
        )
    except Exception as e:
        record("LLM 对话", False, f"请求异常: {e}")


def fetch_model_config(args, model_type):
    """从智控台数据库读取指定类型的默认模型配置。"""
    sql = (
        f"SELECT config_json FROM ai_model_config WHERE model_type='{model_type}' "
        "AND is_default=1 LIMIT 1;"
    )
    cmd = [
        "mysql",
        f"-u{args.mysql_user}",
        f"-p{args.mysql_password}",
        "-N",
        "-B",
        args.mysql_db,
        "-e",
        sql,
    ]
    try:
        out = subprocess.run(cmd, capture_output=True, text=True, timeout=15)
    except (FileNotFoundError, subprocess.TimeoutExpired):
        return None
    if out.returncode != 0 or not out.stdout.strip():
        return None
    try:
        return json.loads(out.stdout.strip())
    except json.JSONDecodeError:
        return None


def get_aliyun_token(cfg):
    """用阿里云 AccessKey 换取 NLS Token。"""
    from core.providers.asr.aliyun import AccessToken

    token, _ = AccessToken.create_token(
        cfg.get("access_key_id"), cfg.get("access_key_secret")
    )
    if not token:
        raise RuntimeError("创建阿里云 NLS Token 失败")
    return token


def check_tts(args):
    """按智控台当前默认 TTS 配置合成语音：edge 走 EdgeTTS，aliyun* 走阿里云 NLS。"""
    cfg = fetch_model_config(args, "TTS")
    provider = (cfg or {}).get("type", "edge")

    if provider in ("aliyun", "aliyun_stream"):
        return _check_tts_aliyun(args, cfg)
    return _check_tts_edge(args)


def _check_tts_edge(args):
    import edge_tts

    mp3_path = os.path.join(tempfile.gettempdir(), "xiaozhi_check_tts.mp3")
    wav_path = os.path.join(tempfile.gettempdir(), "xiaozhi_check_tts.wav")

    async def _synth():
        communicate = edge_tts.Communicate(args.text, args.voice)
        await communicate.save(mp3_path)

    started = time.time()
    try:
        asyncio.run(_synth())
        from pydub import AudioSegment

        segment = (
            AudioSegment.from_file(mp3_path)
            .set_frame_rate(16000)
            .set_channels(1)
            .set_sample_width(2)
        )
        segment.export(wav_path, format="wav")
        elapsed = time.time() - started
        record(
            "TTS 语音合成",
            segment.duration_seconds > 0,
            f"EdgeTTS({args.voice}) / {elapsed:.2f}s / 音频时长 {segment.duration_seconds:.2f}s / {wav_path}",
        )
        return wav_path
    except Exception as e:
        record("TTS 语音合成", False, f"异常: {e}")
        return None


def _check_tts_aliyun(args, cfg):
    import httpx

    wav_path = os.path.join(tempfile.gettempdir(), "xiaozhi_check_tts.wav")
    host = cfg.get("host", "nls-gateway-cn-shanghai.aliyuncs.com")
    voice = cfg.get("voice", "xiaoyun")
    started = time.time()
    try:
        token = get_aliyun_token(cfg)
        resp = httpx.post(
            f"https://{host}/stream/v1/tts",
            headers={"X-NLS-Token": token, "Content-Type": "application/json"},
            json={
                "appkey": cfg.get("appkey"),
                "token": token,
                "text": args.text,
                "format": "wav",
                "voice": voice,
                "sample_rate": 16000,
            },
            timeout=60,
        )
        content_type = resp.headers.get("Content-Type", "")
        if resp.status_code != 200 or "audio" not in content_type:
            record(
                "TTS 语音合成",
                False,
                f"阿里云 NLS 返回 HTTP {resp.status_code}: {resp.text[:200]}",
            )
            return None
        with open(wav_path, "wb") as f:
            f.write(resp.content)
        from pydub import AudioSegment

        segment = (
            AudioSegment.from_file(wav_path)
            .set_frame_rate(16000)
            .set_channels(1)
            .set_sample_width(2)
        )
        segment.export(wav_path, format="wav")
        elapsed = time.time() - started
        record(
            "TTS 语音合成",
            segment.duration_seconds > 0,
            f"阿里云 NLS({voice}) / {elapsed:.2f}s / 音频时长 {segment.duration_seconds:.2f}s / {wav_path}",
        )
        return wav_path
    except Exception as e:
        record("TTS 语音合成", False, f"异常: {e}")
        return None


def normalize(text):
    return re.sub(r"[^\w\u4e00-\u9fff]", "", text or "").lower()


def check_asr(wav_path, args):
    """按智控台当前默认 ASR 配置识别语音：fun_local 走本地模型，aliyun* 走阿里云 NLS。"""
    if not wav_path:
        record("ASR 语音识别", False, "没有可用的合成音频，跳过")
        return

    cfg = fetch_model_config(args, "ASR") or {}
    provider = cfg.get("type", "fun_local")

    if provider in ("aliyun", "aliyun_stream"):
        _check_asr_aliyun(wav_path, args, cfg)
    else:
        _check_asr_funasr(wav_path, args)


def _check_asr_funasr(wav_path, args):
    if not os.path.exists(ASR_MODEL_DIR):
        record("ASR 语音识别", False, f"模型目录不存在: {ASR_MODEL_DIR}")
        return

    started = time.time()
    try:
        from pydub import AudioSegment
        from funasr import AutoModel

        segment = (
            AudioSegment.from_file(wav_path)
            .set_frame_rate(16000)
            .set_channels(1)
            .set_sample_width(2)
        )
        pcm_bytes = segment.raw_data

        model = AutoModel(
            model=ASR_MODEL_DIR,
            vad_kwargs={"max_single_segment_time": 30000},
            disable_update=True,
            hub="hf",
        )
        result = model.generate(
            input=pcm_bytes,
            cache={},
            language="auto",
            use_itn=True,
            batch_size_s=60,
        )
        raw_text = result[0].get("text", "") if result else ""
        # 去掉 SenseVoice 输出的 <|zh|><|NEUTRAL|> 等标签
        text = re.sub(r"<\|[^|]*\|>", "", raw_text).strip()
        elapsed = time.time() - started

        expected = normalize(args.text)
        actual = normalize(text)
        ratio = difflib.SequenceMatcher(None, expected, actual).ratio()
        record(
            "ASR 语音识别",
            ratio >= 0.5,
            f"FunASR本地 / {elapsed:.2f}s / 识别结果：{text} / 与原文相似度 {ratio:.0%}",
        )
    except Exception as e:
        record("ASR 语音识别", False, f"异常: {e}")


def _check_asr_aliyun(wav_path, args, cfg):
    import httpx

    host = cfg.get("host", "nls-gateway-cn-shanghai.aliyuncs.com")
    started = time.time()
    try:
        token = get_aliyun_token(cfg)
        with open(wav_path, "rb") as f:
            wav_bytes = f.read()
        resp = httpx.post(
            f"https://{host}/stream/v1/asr",
            params={
                "appkey": cfg.get("appkey"),
                "format": "wav",
                "sample_rate": 16000,
            },
            headers={
                "X-NLS-Token": token,
                "Content-Type": "application/octet-stream",
            },
            content=wav_bytes,
            timeout=60,
        )
        elapsed = time.time() - started
        data = resp.json()
        if data.get("status") != 20000000:
            record(
                "ASR 语音识别",
                False,
                f"阿里云 NLS 返回 status={data.get('status')}: {data.get('message')}",
            )
            return
        text = data.get("result", "")
        expected = normalize(args.text)
        actual = normalize(text)
        ratio = difflib.SequenceMatcher(None, expected, actual).ratio()
        record(
            "ASR 语音识别",
            ratio >= 0.5,
            f"阿里云 NLS / {elapsed:.2f}s / 识别结果：{text} / 与原文相似度 {ratio:.0%}",
        )
    except Exception as e:
        record("ASR 语音识别", False, f"异常: {e}")


def check_vad(wav_path, args):
    if not wav_path:
        record("VAD 语音检测", False, "没有可用的合成音频，跳过")
        return
    if not os.path.exists(VAD_MODEL_PATH):
        record("VAD 语音检测", False, f"模型文件不存在: {VAD_MODEL_PATH}")
        return

    try:
        import numpy as np
        import onnxruntime
        from pydub import AudioSegment

        segment = (
            AudioSegment.from_file(wav_path)
            .set_frame_rate(16000)
            .set_channels(1)
            .set_sample_width(2)
        )
        audio = np.frombuffer(segment.raw_data, dtype=np.int16).astype(np.float32) / 32768.0

        opts = onnxruntime.SessionOptions()
        opts.inter_op_num_threads = 1
        opts.intra_op_num_threads = 1
        session = onnxruntime.InferenceSession(
            VAD_MODEL_PATH, providers=["CPUExecutionProvider"], sess_options=opts
        )

        state = np.zeros((2, 1, 128), dtype=np.float32)
        context = np.zeros((1, 64), dtype=np.float32)
        probs = []
        for start in range(0, len(audio) - 512 + 1, 512):
            frame = audio[start : start + 512].reshape(1, -1)
            audio_input = np.concatenate([context, frame], axis=1).astype(np.float32)
            out, state = session.run(
                None,
                {
                    "input": audio_input,
                    "state": state,
                    "sr": np.array(16000, dtype=np.int64),
                },
            )
            context = audio_input[:, -64:]
            probs.append(float(out.item()))

        max_prob = max(probs) if probs else 0.0
        mean_prob = sum(probs) / len(probs) if probs else 0.0
        record(
            "VAD 语音检测",
            max_prob >= 0.5,
            f"帧数 {len(probs)} / 最大语音概率 {max_prob:.2f} / 平均 {mean_prob:.2f}",
        )
    except Exception as e:
        record("VAD 语音检测", False, f"异常: {e}")


def main():
    parser = argparse.ArgumentParser(description="小智服务大模型与语音链路可用性自检")
    parser.add_argument("--text", default=DEFAULT_TEXT, help="用于 TTS/LLM 的测试文本")
    parser.add_argument("--voice", default=DEFAULT_VOICE, help="EdgeTTS 音色")
    parser.add_argument("--mysql-user", default=os.getenv("MYSQL_USER", "root"))
    parser.add_argument(
        "--mysql-password", default=os.getenv("MYSQL_PASSWORD", "123456")
    )
    parser.add_argument(
        "--mysql-db", default=os.getenv("MYSQL_DB", "xiaozhi_esp32_server")
    )
    parser.add_argument("--skip-llm", action="store_true", help="跳过 LLM 检查")
    parser.add_argument("--skip-tts", action="store_true", help="跳过 TTS 检查")
    parser.add_argument("--skip-asr", action="store_true", help="跳过 ASR 检查")
    parser.add_argument("--skip-vad", action="store_true", help="跳过 VAD 检查")
    args = parser.parse_args()

    print("=" * 60)
    print("小智服务可用性自检")
    print("=" * 60)

    check_port("manager-web 端口", 8001)
    check_port("manager-api 端口", 8002)
    check_port("xiaozhi-server WS 端口", 8000)
    check_port("xiaozhi-server HTTP 端口", 8003)

    if not args.skip_llm:
        check_llm(args)

    wav_path = None
    if not args.skip_tts:
        wav_path = check_tts(args)

    if not args.skip_asr:
        check_asr(wav_path, args)

    if not args.skip_vad:
        check_vad(wav_path, args)

    print("-" * 60)
    failed = [r for r in results if not r["ok"]]
    print(f"共 {len(results)} 项，通过 {len(results) - len(failed)} 项，失败 {len(failed)} 项")
    if failed:
        for item in failed:
            print(f"  失败：{item['name']} - {item['detail']}")
        print("提示：服务未启动请先参考 comand.md 中的重启命令。")
        return 1
    print("全部检查通过。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
