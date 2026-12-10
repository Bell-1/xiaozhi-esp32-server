"""定时提醒 / 闹钟。

任务统一存储在 manager-api 数据库，本模块负责时间理解与调用内部接口；
WebSocketServer 每秒认领一次到期任务，设备在线时播报，离线时标记 missed。
"""

import json
import os
import re
import threading
import time
from datetime import datetime, timedelta

from core.utils import reminder_api

_LOCK = threading.RLock()
_TASKS = None
_PATH = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "data", "schedules.json")
)

_CN_NUM = {
    "一": 1, "二": 2, "两": 2, "三": 3, "四": 4, "五": 5,
    "六": 6, "七": 7, "八": 8, "九": 9, "十": 10,
    "十一": 11, "十二": 12,
}

_WEEKDAY_MAP = {
    "一": 0, "二": 1, "三": 2, "四": 3, "五": 4, "六": 5, "日": 6, "天": 6,
}

_DAY = 86400
_WEEK = 7 * _DAY


def configure(path):
    """测试用：切换存储路径"""
    global _PATH, _TASKS
    with _LOCK:
        _PATH = path
        _TASKS = None


def _load_locked():
    global _TASKS
    if _TASKS is not None:
        return _TASKS
    tasks = []
    try:
        if os.path.exists(_PATH):
            with open(_PATH, "r", encoding="utf-8") as f:
                data = json.load(f)
            if isinstance(data, list):
                for item in data:
                    if not isinstance(item, dict) or not item.get("id"):
                        continue
                    item.setdefault("kind", "reminder")
                    item.setdefault("repeat", "none")
                    item.setdefault("missed", False)
                    item["delivering"] = False
                    tasks.append(item)
    except Exception:
        tasks = []
    _TASKS = tasks
    return _TASKS


def _save_locked():
    try:
        os.makedirs(os.path.dirname(_PATH), exist_ok=True)
        tmp = f"{_PATH}.tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(_TASKS or [], f, ensure_ascii=False, indent=2)
        os.replace(tmp, _PATH)
    except Exception:
        pass


def create_task(device_id, text, due_dt, kind="reminder", repeat="none", external_id=None):
    return reminder_api.create_task(device_id, text, due_dt, kind=kind, repeat=repeat,
                                    external_id=external_id)


def list_tasks(device_id):
    return reminder_api.list_tasks(device_id)


def has_pending(device_id):
    """设备是否还有未触发的提醒（用于避免静默休眠提前断开）。"""
    return reminder_api.has_pending(device_id)


def cancel_tasks(device_id, keyword=None, task_id=None):
    return reminder_api.cancel_tasks(device_id, keyword=keyword, task_id=task_id)


def fetch_due(now=None, device_id=None, limit=20):
    """向服务端原子认领到期任务，返回的任务已被标记为发送中。"""
    return reminder_api.fetch_due(now=now, device_id=device_id, limit=limit)


def build_announcement(task):
    text = (task.get("text") or "时间到了").strip()
    if task.get("missed"):
        if task.get("kind") == "alarm":
            return f"刚才你不在的时候，闹钟响过了：{text}。"
        return f"刚才你不在的时候，有一个提醒：{text}。"
    if task.get("kind") == "alarm":
        return f"叮铃铃，闹钟响啦！{text}"
    # 不要以唤醒词开头，否则设备会把扬声器里的声音当成唤醒词而打断自己
    return f"提醒你：{text}。"


def release_task(task_id, missed=True):
    reminder_api.release_task(task_id, missed=missed)


def complete_task(task_id, now=None):
    reminder_api.complete_task(task_id)


def mark_missed(task_id):
    reminder_api.mark_missed(task_id)


def migrate_legacy_json(path=None):
    """升级时把历史 data/schedules.json 导入数据库。"""
    return reminder_api.migrate_legacy_json(path or _PATH)


# ------------------------- 时间理解与表达 -------------------------

def _normalize_time_text(text):
    t = (text or "").strip()
    t = t.replace("：", ":")
    # 中文数字转阿拉伯数字，限定在“点/时/分”前的 1~12
    def repl(m):
        token = m.group(1)
        value = _CN_NUM.get(token)
        return str(value) if value is not None else token

    t = re.sub(
        r"([一二两三四五六七八九十]{1,2})(?=\s*(?:个)?\s*(?:[点时:]|秒钟?|分钟|分|小时|钟头))",
        repl,
        t,
    )
    return t


def parse_when(text, now=None):
    """把“10分钟后/早上7点/明天下午3点半/每周一7点”解析成 (datetime, repeat)。

    解析失败返回 (None, "none")。
    """
    now = now or datetime.now()
    t = _normalize_time_text(text)
    if not t:
        return None, "none"

    # 相对时间
    m = re.search(r"(\d+(?:\.\d+)?)\s*(?:个)?\s*(秒|分钟|分|小时|钟头)\s*(?:之?后|以后)", t)
    if m:
        value = float(m.group(1))
        unit = m.group(2)
        seconds = value * (60 if unit in ("分钟", "分") else 3600 if unit in ("小时", "钟头") else 1)
        return now + timedelta(seconds=seconds), "none"
    if re.search(r"半\s*(?:个)?\s*(?:小时|钟头)\s*(?:之?后|以后)", t):
        return now + timedelta(minutes=30), "none"
    if re.search(r"半\s*分钟\s*(?:之?后|以后)", t):
        return now + timedelta(seconds=30), "none"
    if re.search(r"半\s*秒钟?\s*(?:之?后|以后)", t):
        return now + timedelta(seconds=0.5), "none"

    repeat = "none"
    if re.search(r"每天|每日", t):
        repeat = "daily"

    day_offset = 0
    explicit_today = bool(re.search(r"今天|今晚|今早", t))
    if re.search(r"后天", t):
        day_offset = 2
    elif re.search(r"明天|明早|明晚|明日", t):
        day_offset = 1
    elif explicit_today:
        day_offset = 0

    weekday = None
    wm = re.search(r"(?:每|下)?(?:周|星期)([一二三四五六日天])", t)
    if wm:
        weekday = _WEEKDAY_MAP.get(wm.group(1))
        if "每" in t[: wm.start() + 1]:
            repeat = "weekly"

    period = None
    for p in ("凌晨", "早上", "早晨", "上午", "中午", "下午", "傍晚", "晚上", "夜里"):
        if p in t:
            period = p
            break

    hour = minute = None
    tm = re.search(r"(\d{1,2})\s*[:点时]\s*(\d{1,2})?\s*(分|半)?", t)
    if tm:
        hour = int(tm.group(1))
        if tm.group(2):
            minute = int(tm.group(2))
        elif "半" in (tm.group(3) or ""):
            minute = 30
        else:
            minute = 0
    elif re.search(r"半\s*(?:夜|晚)", t):
        hour, minute = 23, 30
    else:
        # 没有“之后”等字眼时，若没有其他时刻标记，也把“半分钟/10分钟”当作从现在起算
        if not re.search(r"[点时:]|早上|上午|中午|下午|傍晚|晚上|夜里|凌晨|明天|后天|每天|每周|周[一二三四五六日天]", t):
            if re.search(r"半\s*分钟", t):
                return now + timedelta(seconds=30), repeat
            m2 = re.search(r"(\d+(?:\.\d+)?)\s*(?:个)?\s*(秒|分钟|分|小时|钟头)", t)
            if m2:
                value = float(m2.group(1))
                unit = m2.group(2)
                seconds = value * (60 if unit in ("分钟", "分") else 3600 if unit in ("小时", "钟头") else 1)
                return now + timedelta(seconds=seconds), repeat
        # 其余无法解析
        return None, repeat

    if hour > 24 or (minute or 0) > 59:
        return None, repeat

    if period in ("下午", "傍晚", "晚上", "夜里"):
        if hour < 12:
            hour += 12
        elif hour == 12 and period in ("晚上", "夜里"):
            hour = 0
            day_offset += 1
    elif period == "中午":
        if hour < 11:
            hour += 12
    elif period == "凌晨" and hour == 12:
        hour = 0

    base = now.replace(second=0, microsecond=0)

    if weekday is not None:
        target = base + timedelta(days=(weekday - base.weekday()) % 7)
        candidate = target.replace(hour=hour % 24, minute=minute or 0)
        if candidate <= base:
            candidate += timedelta(days=7)
        return candidate, repeat

    candidate = (base + timedelta(days=day_offset)).replace(
        hour=hour % 24, minute=minute or 0
    )
    # 没说“今天”且时间已过，视为明天
    if candidate <= base and not explicit_today:
        candidate += timedelta(days=1)
    elif candidate <= base and explicit_today:
        candidate += timedelta(days=1)
    return candidate, repeat


def describe_clock(dt):
    """只描述当天的时段和钟点，如“早上7点”“下午3点半”。"""
    h = dt.hour
    if h < 6:
        period = "凌晨"
    elif h < 9:
        period = "早上"
    elif h < 12:
        period = "上午"
    elif h == 12:
        period = "中午"
    elif h < 18:
        period = "下午"
    else:
        period = "晚上"
    display_hour = h % 12 or 12
    if dt.minute:
        return f"{period}{display_hour}点{dt.minute}分"
    return f"{period}{display_hour}点"


def describe_time(dt, now=None):
    now = now or datetime.now()
    days = (dt.date() - now.date()).days
    if days == 0:
        day = "今天"
    elif days == 1:
        day = "明天"
    elif days == 2:
        day = "后天"
    else:
        day = f"{dt.month}月{dt.day}日"

    h = dt.hour
    if h < 6:
        period = "凌晨"
    elif h < 9:
        period = "早上"
    elif h < 12:
        period = "上午"
    elif h == 12:
        period = "中午"
    elif h < 18:
        period = "下午"
    else:
        period = "晚上"

    display_hour = h % 12 or 12
    if dt.minute:
        return f"{day}{period}{display_hour}点{dt.minute}分"
    return f"{day}{period}{display_hour}点"


def describe_interval(due_ts, now_ts=None):
    now_ts = now_ts or time.time()
    seconds = max(0, int(due_ts - now_ts))
    if seconds < 60:
        return f"{seconds}秒后"
    if seconds < 3600:
        return f"{seconds // 60}分钟后"
    if seconds < _DAY:
        return f"{seconds // 3600}小时后"
    return f"{seconds // _DAY}天后"
