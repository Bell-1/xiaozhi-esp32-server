import json
from typing import TYPE_CHECKING

if TYPE_CHECKING:
    from core.connection import ConnectionHandler

TAG = __name__
EMOJI_MAP = {
    "😂": "funny",
    "😭": "crying",
    "😠": "angry",
    "😔": "sad",
    "😍": "loving",
    "😲": "surprised",
    "😱": "shocked",
    "🤔": "thinking",
    "😌": "relaxed",
    "😴": "sleepy",
    "😜": "silly",
    "🙄": "confused",
    "😶": "neutral",
    "🙂": "happy",
    "😆": "laughing",
    "😳": "embarrassed",
    "😉": "winking",
    "😎": "cool",
    "🤤": "delicious",
    "😘": "kissy",
    "😏": "confident",
    # 车载/设备端专用情绪（单码位 emoji，可按需由固件扩展）
    "🧭": "navigating",
    "🔋": "charging",
    "✅": "arrived",
    "🪫": "low_battery",
    "⚠": "warning",
}
# 用户情绪识别：儿童场景下的常见情绪线索，命中即停止，顺序即优先级
_USER_EMOTION_RULES = (
    ("sad", ("难过", "伤心", "想哭", "哭了", "委屈", "不开心", "好孤单", "没人陪", "不理我",
             "输了", "失败了", "都怪我", "讨厌自己", "好惨")),
    ("scared", ("害怕", "怕怕", "好怕", "不敢", "做噩梦", "有鬼", "恐怖", "吓死", "好黑")),
    ("angry", ("生气", "气死", "烦死", "坏蛋", "不公平", "凭什么", "讨厌你", "哼")),
    ("sick", ("头疼", "肚子疼", "不舒服", "发烧", "难受", "生病")),
    ("tired", ("好累", "累了", "好困", "想睡", "没力气", "不想动", "困死")),
    ("excited", ("超级", "迫不及待", "好期待", "哇塞", "太酷", "耶")),
    ("happy", ("开心", "高兴", "太棒", "好棒", "喜欢", "哈哈", "好玩", "赢啦", "成功啦", "太好了")),
    ("bored", ("无聊", "没意思", "不想玩", "没事干")),
    ("curious", ("为什么", "是什么", "怎么", "会怎样", "好奇")),
)

# 情绪 → 给大模型的回应方式提示 + TTS 语气偏置
_USER_EMOTION_PROFILE = {
    "sad": {
        "hint": "贝希芮听起来有点难过。请先温柔地共情安慰（例如“我在呢，陪着你”），"
                "语速放慢，不要急着讲道理、追问或说教。",
        "tts": {"rate": -120, "force_emotion": "affectionate"},
    },
    "scared": {
        "hint": "贝希芮有点害怕。请用温暖、稳定的语气安抚她，让她有安全感，不要吓她。",
        "tts": {"rate": -100, "force_emotion": "gentle"},
    },
    "angry": {
        "hint": "贝希芮在生气。先认可她的感受，再温和引导，不要指责或讲大道理。",
        "tts": {"rate": -80, "force_emotion": "gentle"},
    },
    "sick": {
        "hint": "贝希芮身体不舒服。请关心她，建议她告诉家长，不要给出医疗建议。",
        "tts": {"rate": -100, "force_emotion": "gentle"},
    },
    "tired": {
        "hint": "贝希芮累了。请简短温柔地回应，不要长篇大论，可以建议她休息。",
        "tts": {"rate": -100, "force_emotion": "gentle"},
    },
    "excited": {
        "hint": "贝希芮很兴奋。请用同样兴奋的语气回应，保持简单有趣。",
        "tts": {"rate": 30, "force_emotion": "happy"},
    },
    "happy": {
        "hint": "贝希芮很开心。请和她一起分享快乐，语气活泼。",
        "tts": {"rate": 20},
    },
    "bored": {
        "hint": "贝希芮觉得无聊。可以提议一起玩个小游戏或讲个小故事。",
        "tts": {"rate": -20},
    },
    "curious": {
        "hint": "贝希芮在好奇提问。请用简单、有趣、适合7岁孩子的话回答。",
        "tts": None,
    },
    "neutral": {"hint": "", "tts": None},
}


def detect_user_emotion(text):
    """基于文本线索轻量识别用户情绪，返回情绪标签（低延迟，不额外调用大模型）"""
    if not text:
        return "neutral"
    for label, words in _USER_EMOTION_RULES:
        if any(word in text for word in words):
            return label
    return "neutral"


def emotion_label_from_asr(value):
    """把 ASR 返回的情绪（emoji 或英文标签）归一化为情绪标签"""
    if not value:
        return None
    value = str(value).strip()
    if not value:
        return None
    if value in EMOJI_MAP:
        emoji_emotion = EMOJI_MAP[value]
        mapping = {
            "happy": "happy", "loving": "happy", "laughing": "happy",
            "funny": "happy", "kissy": "happy", "winking": "happy",
            "sad": "sad", "crying": "sad",
            "angry": "angry",
            "surprised": "excited", "shocked": "scared", "embarrassed": "neutral",
            "thinking": "curious", "confused": "curious",
            "sleepy": "tired", "relaxed": "neutral", "neutral": "neutral",
        }
        return mapping.get(emoji_emotion, None)
    upper = value.upper()
    mapping = {
        "HAPPY": "happy", "SAD": "sad", "ANGRY": "angry", "FEARFUL": "scared",
        "DISGUSTED": "angry", "SURPRISED": "excited", "NEUTRAL": "neutral",
        "EMO_UNKNOWN": "neutral",
    }
    return mapping.get(upper, None)


def get_user_emotion_profile(label):
    """返回 (情绪标签, 提示词片段, TTS 语气偏置)"""
    label = label or "neutral"
    profile = _USER_EMOTION_PROFILE.get(label, _USER_EMOTION_PROFILE["neutral"])
    return label, profile.get("hint", ""), profile.get("tts")


EMOJI_RANGES = [
    (0x1F600, 0x1F64F),
    (0x1F300, 0x1F5FF),
    (0x1F680, 0x1F6FF),
    (0x1F900, 0x1F9FF),
    (0x1FA70, 0x1FAFF),
    (0x2600, 0x26FF),
    (0x2700, 0x27BF),
]


def get_string_no_punctuation_or_emoji(s):
    """去除字符串首尾的空格、标点符号和表情符号"""
    chars = list(s)
    # 处理开头的字符
    start = 0
    while start < len(chars) and is_punctuation_or_emoji(chars[start]):
        start += 1
    # 处理结尾的字符
    end = len(chars) - 1
    while end >= start and is_punctuation_or_emoji(chars[end]):
        end -= 1
    return "".join(chars[start : end + 1])


def is_punctuation_or_emoji(char):
    """检查字符是否为空格、指定标点或表情符号"""
    # 定义需要去除的中英文标点（包括全角/半角）
    punctuation_set = {
        "，",
        ",",  # 中文逗号 + 英文逗号
        "。",
        ".",  # 中文句号 + 英文句号
        "！",
        "!",  # 中文感叹号 + 英文感叹号
        "“",
        "”",
        '"',  # 中文双引号 + 英文引号
        "：",
        ":",  # 中文冒号 + 英文冒号
        "-",
        "－",  # 英文连字符 + 中文全角横线
        "、",  # 中文顿号
        "[",
        "]",  # 方括号
        "【",
        "】",  # 中文方括号
    }
    if char.isspace() or char in punctuation_set:
        return True
    return is_emoji(char)


async def get_emotion(conn: "ConnectionHandler", text):
    """获取文本内的情绪消息

    若设备在 hello 的 features.emotions 中上报了可用情绪，只从中挑选；
    命中不支持的 emoji 会继续向后找，全部不支持时回退到设备能渲染的安全情绪。
    """
    supported = getattr(conn, "device_emotions", None)
    emoji = "🙂"
    emotion = None
    for char in text or "":
        if char in EMOJI_MAP:
            candidate = EMOJI_MAP[char]
            if supported and candidate not in supported:
                continue
            emoji = char
            emotion = candidate
            break
    if emotion is None:
        if supported:
            for fallback in ("happy", "neutral", "relaxed"):
                if fallback in supported:
                    emotion = fallback
                    emoji = next(
                        (e for e, m in EMOJI_MAP.items() if m == fallback), "🙂"
                    )
                    break
            else:
                emotion = sorted(supported)[0]
                emoji = "🙂"
        else:
            emotion = "happy"
    try:
        await conn.websocket.send(
            json.dumps(
                {
                    "type": "llm",
                    "text": emoji,
                    "emotion": emotion,
                    "session_id": conn.session_id,
                }
            )
        )
    except Exception as e:
        conn.logger.bind(tag=TAG).warning(f"发送情绪表情失败，错误:{e}")

    # 实体机器人动作预留：默认关闭，老设备会忽略这条额外消息
    try:
        if (conn.config or {}).get("enable_robot_action", False):
            from core.utils.robot_action import build_robot_action

            action_msg = build_robot_action(emotion, emoji)
            action_msg["session_id"] = conn.session_id
            await conn.websocket.send(json.dumps(action_msg))
    except Exception as e:
        conn.logger.bind(tag=TAG).warning(f"发送机器人动作失败，错误:{e}")
    return


def is_emoji(char):
    """检查字符是否为emoji表情"""
    code_point = ord(char)
    return any(start <= code_point <= end for start, end in EMOJI_RANGES)


def check_emoji(text):
    """去除文本中的所有emoji表情"""
    return "".join(char for char in text if not is_emoji(char) and char != "\n")
