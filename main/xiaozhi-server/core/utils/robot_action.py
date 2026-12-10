"""实体机器人动作预留接口。

当前设备只有表情屏：情绪表情沿用原有的 llm/emotion 消息。
这里把情绪映射成一组通用姿态指令，只有配置 enable_robot_action=true 时才下发，
老固件会忽略额外消息，后续接实体机器人时可以直接复用。
"""

# 情绪 -> (动作名, 强度 0~1)
_ACTION_MAP = {
    "happy": ("sway", 0.6),
    "excited": ("bounce", 0.8),
    "sad": ("head_down", 0.4),
    "angry": ("stomp", 0.5),
    "scared": ("shrink", 0.4),
    "sick": ("head_down", 0.3),
    "tired": ("slow_blink", 0.3),
    "sleepy": ("sleep", 0.2),
    "curious": ("tilt_head", 0.5),
    "bored": ("look_around", 0.4),
    "gentle": ("nod", 0.3),
    "affectionate": ("nod", 0.3),
    "neutral": ("idle", 0.2),
    "living": ("idle", 0.2),
}


def build_robot_action(emotion, emoji=None):
    action, intensity = _ACTION_MAP.get(emotion or "", _ACTION_MAP["neutral"])
    return {
        "type": "robot_action",
        "action": action,
        "intensity": intensity,
        "emotion": emotion,
        "emoji": emoji,
    }
