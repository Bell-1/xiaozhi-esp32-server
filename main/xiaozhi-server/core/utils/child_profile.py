"""孩子的偏好档案：让毛球记住她常聊的话题，慢慢形成相处默契。

只记录轻量的兴趣关键词和聊天次数，不做画像、不收集敏感信息；
用于在提示词里自然接上她喜欢的话题，而不是制造情感依赖。
"""

import json
import os
import re
import threading
import time

_LOCK = threading.Lock()
_CACHE = {}

_MAX_TOPICS = 6

# 话题 -> 关键词（儿童日常里常见、家长可预期的话题）
_TOPIC_RULES = (
    ("恐龙", ("恐龙", "霸王龙", "三角龙", "翼龙")),
    ("小动物", ("小猫", "小狗", "小兔", "仓鼠", "猫咪", "狗狗", "熊猫", "动物")),
    ("画画", ("画画", "画了", "彩笔", "涂色", "画一")),
    ("唱歌跳舞", ("唱歌", "跳舞", "舞蹈", "音乐", "儿歌")),
    ("故事", ("故事", "绘本", "童话", "讲一个")),
    ("积木拼图", ("积木", "乐高", "拼图", "搭一个")),
    ("公主魔法", ("公主", "魔法", "仙女", "城堡", "精灵")),
    ("汽车飞机", ("汽车", "飞机", "火车", "挖土机", "火箭")),
    ("幼儿园", ("幼儿园", "老师", "同学", "小朋友", "上学")),
    ("家人", ("妈妈", "爸爸", "奶奶", "爷爷", "外婆", "外公")),
    ("游戏", ("游戏", "捉迷藏", "跳绳", "比赛", "玩什么")),
    ("天气", ("天气", "下雨", "下雪", "晴天", "彩虹")),
    ("海洋", ("大海", "海洋", "鲨鱼", "鲸鱼", "海底")),
    ("太空", ("太空", "星球", "宇航员", "月亮", "星星")),
)

_JSON_CONTENT = re.compile(r'"content"\s*:\s*"([^"]*)"')


def _default_base_dir():
    return os.path.abspath(
        os.path.join(os.path.dirname(__file__), "..", "..", "data", "child_profiles")
    )


def _safe_name(device_id):
    return re.sub(r"[^0-9A-Za-z_.-]", "_", str(device_id))


def _profile_path(base_dir, device_id):
    return os.path.join(base_dir, f"{_safe_name(device_id)}.json")


def _extract_text(text):
    """把 {"speaker":...,"content":...} 之类的输入还原成纯文本"""
    if not text:
        return ""
    text = str(text).strip()
    if text.startswith("{"):
        try:
            data = json.loads(text)
            if isinstance(data, dict) and isinstance(data.get("content"), str):
                return data["content"]
        except (json.JSONDecodeError, TypeError, ValueError):
            pass
        matched = _JSON_CONTENT.search(text)
        if matched:
            return matched.group(1)
    return text


def _load(base_dir, device_id):
    path = _profile_path(base_dir, device_id)
    if path in _CACHE:
        return _CACHE[path]
    profile = {"turns": 0, "topics": {}, "last_seen": None}
    try:
        if os.path.exists(path):
            with open(path, "r", encoding="utf-8") as f:
                data = json.load(f)
            if isinstance(data, dict):
                profile["turns"] = int(data.get("turns") or 0)
                topics = data.get("topics")
                if isinstance(topics, dict):
                    profile["topics"] = {
                        str(k): int(v) for k, v in topics.items() if int(v) > 0
                    }
                profile["last_seen"] = data.get("last_seen")
    except Exception:
        pass
    _CACHE[path] = profile
    return profile


def _save(base_dir, device_id, profile):
    path = _profile_path(base_dir, device_id)
    try:
        os.makedirs(base_dir, exist_ok=True)
        tmp_path = f"{path}.tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(profile, f, ensure_ascii=False, indent=2)
        os.replace(tmp_path, path)
    except Exception:
        # 档案只是锦上添花，写失败不影响对话
        pass


def _top_topic(profile):
    topics = profile.get("topics") or {}
    if not topics:
        return None
    return max(topics.items(), key=lambda item: item[1])[0]


def _build_hint(profile, previous_top):
    turns = int(profile.get("turns") or 0)
    topics = profile.get("topics") or {}
    ranked = [
        name
        for name, _ in sorted(topics.items(), key=lambda item: item[1], reverse=True)
    ][:3]
    if turns < 2 and not ranked:
        return ""

    lines = []
    # 每聊满 10 次，给一个小彩蛋：自然地接上以前的话题，只提一次
    if turns > 0 and turns % 10 == 0 and previous_top:
        lines.append(
            f"你们已经聊到第 {turns} 轮了，可以轻轻提一句她以前说过的『{previous_top}』，只提一次。"
        )
    if turns >= 2:
        lines.append(f"你和孩子已经聊过 {turns} 轮。")
    if ranked:
        lines.append("她最近常提到：" + "、".join(ranked) + "。")
    lines.append(
        "有合适的机会可以自然接上她喜欢的话题，但不要每轮都主动提起，"
        "也不要说“我一直在等你”“我好想你”这类让人有负担的话。"
    )
    return "\n".join(lines)


def record_turn(device_id, text, base_dir=None):
    """记录一轮用户发言，返回可注入提示词的偏好片段（无内容时返回空串）。"""
    if not device_id:
        return ""
    base_dir = base_dir or _default_base_dir()
    content = _extract_text(text)
    if not content:
        return ""

    with _LOCK:
        profile = _load(base_dir, device_id)
        previous_top = _top_topic(profile)
        profile["turns"] = int(profile.get("turns") or 0) + 1

        counts = profile.setdefault("topics", {})
        for topic, keywords in _TOPIC_RULES:
            if any(keyword in content for keyword in keywords):
                counts[topic] = int(counts.get(topic) or 0) + 1

        if len(counts) > _MAX_TOPICS:
            kept = dict(
                sorted(counts.items(), key=lambda item: item[1], reverse=True)[
                    :_MAX_TOPICS
                ]
            )
            profile["topics"] = kept

        profile["last_seen"] = time.strftime("%Y-%m-%d %H:%M:%S")
        _save(base_dir, device_id, profile)
        return _build_hint(profile, previous_top)


def reset_cache():
    """测试用：清空内存缓存"""
    with _LOCK:
        _CACHE.clear()
