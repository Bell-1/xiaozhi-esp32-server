import json
from typing import TYPE_CHECKING

if TYPE_CHECKING:
    from core.connection import ConnectionHandler
TAG = __name__


def _capture_interrupted_reply(conn: "ConnectionHandler"):
    """记录被用户打断时，助手已经说出和原本准备说的内容。

    下一轮对话把它作为轻量提示交给大模型，让模型顺着用户的新话接住，
    而不是从头重复或机械补完没说完的部分。
    """
    if not getattr(conn, "client_is_speaking", False):
        return
    try:
        sentence_id = conn.sentence_id
        if not sentence_id:
            return
        full_text = conn.tts.get_tts_text(sentence_id) or ""
        spoken_text = (getattr(conn, "_spoken_text", {}) or {}).get(sentence_id, "")
        if not full_text and not spoken_text:
            return
        conn.interrupted_reply = {
            "spoken": spoken_text[-120:],
            "full": full_text[:300],
        }
        conn.logger.bind(tag=TAG).info(
            f"记录打断上下文: 已说 {len(spoken_text)} 字, 原文 {len(full_text)} 字"
        )
    except Exception:
        pass


async def handleAbortMessage(conn: "ConnectionHandler"):
    conn.logger.bind(tag=TAG).info("Abort message received")
    # 记录打断前的播报进度，供下一轮衔接
    _capture_interrupted_reply(conn)
    # 设置成打断状态，会自动打断llm、tts任务
    conn.close_after_chat = False
    conn.client_abort = True
    conn.clear_queues()
    # 用户打断时停止循环铃声
    try:
        conn.stop_alarm_ring()
    except Exception:
        pass
    # 打断客户端说话状态
    await conn.websocket.send(
        json.dumps({"type": "tts", "state": "stop", "session_id": conn.session_id})
    )
    conn.clearSpeakStatus()
    conn.logger.bind(tag=TAG).info("Abort message received-end")
