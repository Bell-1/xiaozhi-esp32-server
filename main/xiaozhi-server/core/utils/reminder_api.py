"""提醒/闹钟的服务端存储客户端。

任务统一保存在 manager-api 数据库，语音端通过内部接口认领、回执与迁移；
本地 data/schedules.json 只在首次升级时导入一次。
"""

import json
import logging
import os
import threading
import time
from datetime import datetime

import requests
import yaml

logger = logging.getLogger("reminder_api")

_PROJECT_DIR = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

_DEFAULT_BASE = "http://127.0.0.1:8002/xiaozhi"
_DEFAULT_TOKEN = "xiaozhi-internal-2026"
_DATE_FMT = "%Y-%m-%d %H:%M:%S"

_pending_cache = {}
_pending_lock = threading.Lock()
_PENDING_TTL = 5.0


def _load_yaml(path):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return yaml.safe_load(f) or {}
    except Exception:
        return {}


def _settings():
    url = os.environ.get("XIAOZHI_MANAGER_API_URL", "").strip()
    token = os.environ.get("XIAOZHI_SERVICE_TOKEN", "").strip()
    custom = _load_yaml(os.path.join(_PROJECT_DIR, "data", ".config.yaml"))
    default = _load_yaml(os.path.join(_PROJECT_DIR, "config.yaml"))
    if not url:
        url = ((custom.get("manager-api") or {}).get("url")
               or (default.get("manager-api") or {}).get("url") or _DEFAULT_BASE)
    if not token:
        token = (custom.get("server") or {}).get("service_token") \
            or (default.get("server") or {}).get("service_token") or _DEFAULT_TOKEN
    return url.rstrip("/"), token


def _call(method, path, payload=None, timeout=3.0):
    base, token = _settings()
    headers = {
        "X-Service-Token": token,
        "X-Tenant-Id": "1",
        "Content-Type": "application/json",
    }
    try:
        resp = requests.request(
            method, f"{base}/internal/reminder/{path}",
            json=payload, headers=headers, timeout=timeout,
        )
        data = resp.json()
        if data.get("code") != 0:
            logger.warning("提醒接口返回异常: %s", data.get("msg"))
            return None
        return data.get("data")
    except Exception as e:
        logger.warning("提醒接口调用失败(%s): %s", path, e)
        return None


def _parse_due(value):
    if not value:
        return 0.0
    try:
        return datetime.strptime(str(value), _DATE_FMT).timestamp()
    except Exception:
        return 0.0


def _normalize(item):
    if not isinstance(item, dict) or item.get("id") is None:
        return None
    due_ts = item.get("due_ts")
    if due_ts in (None, 0, 0.0):
        due_ts = _parse_due(item.get("dueAt") or item.get("due_at"))
    return {
        "id": str(item.get("id")),
        "device_id": item.get("device_id") or item.get("deviceId"),
        "kind": item.get("kind") or "reminder",
        "text": item.get("text") or item.get("content") or "",
        "due_ts": float(due_ts or 0),
        "repeat": item.get("repeat") or "none",
        "created_ts": float(item.get("created_ts") or time.time()),
        "missed": bool(item.get("missed")),
        "delivering": False,
    }


def _invalidate(device_id=None):
    with _pending_lock:
        if device_id:
            _pending_cache.pop(device_id, None)
        else:
            _pending_cache.clear()


def create_task(device_id, text, due_dt, kind="reminder", repeat="none", external_id=None):
    if not device_id or not text or due_dt is None:
        return None
    data = _call("POST", "create", {
        "deviceId": device_id,
        "content": str(text).strip(),
        "dueAt": due_dt.strftime(_DATE_FMT),
        "kind": kind,
        "repeat": repeat,
        "externalId": external_id,
    })
    _invalidate(device_id)
    return _normalize(data)


def list_tasks(device_id):
    data = _call("GET", f"list?deviceId={device_id}")
    tasks = [t for t in (_normalize(i) for i in (data or [])) if t]
    return sorted(tasks, key=lambda t: t["due_ts"])


def has_pending(device_id):
    if not device_id:
        return False
    now = time.time()
    with _pending_lock:
        cached = _pending_cache.get(device_id)
        if cached and now - cached[0] < _PENDING_TTL:
            return cached[1]
    data = _call("GET", f"pending?deviceId={device_id}")
    pending = bool(data and data.get("pending"))
    with _pending_lock:
        _pending_cache[device_id] = (now, pending)
    return pending


def cancel_tasks(device_id, keyword=None, task_id=None):
    payload = {"deviceId": device_id}
    if task_id:
        payload["id"] = str(task_id)
    if keyword:
        payload["keyword"] = keyword
    data = _call("POST", "cancel", payload)
    _invalidate(device_id)
    return [t for t in (_normalize(i) for i in (data or [])) if t]


def fetch_due(now=None, device_id=None, limit=20):
    """向服务端原子认领到期任务。"""
    payload = {"limit": limit}
    if device_id:
        payload["deviceId"] = device_id
    data = _call("POST", "fetch-due", payload)
    return [t for t in (_normalize(i) for i in (data or [])) if t]


def complete_task(task_id, now=None):
    _call("POST", "complete", {"id": str(task_id)})
    _invalidate()


def release_task(task_id, missed=True):
    _call("POST", "release", {"id": str(task_id), "missed": bool(missed)})
    _invalidate()


def mark_missed(task_id):
    release_task(task_id, missed=True)


def migrate_legacy_json(path=None):
    """把历史 data/schedules.json 导入数据库，成功后改名备份。"""
    path = path or os.path.join(_PROJECT_DIR, "data", "schedules.json")
    if not os.path.exists(path):
        return 0
    try:
        with open(path, "r", encoding="utf-8") as f:
            tasks = json.load(f)
        if not isinstance(tasks, list) or not tasks:
            os.replace(path, f"{path}.migrated")
            return 0
        payload = {"tasks": tasks}
        data = _call("POST", "import", payload, timeout=10.0)
        if data is None:
            logger.warning("历史提醒迁移失败，保留原文件")
            return 0
        os.replace(path, f"{path}.migrated")
        imported = int(data.get("imported", 0))
        logger.info("历史提醒迁移完成: %s 条", imported)
        return imported
    except Exception as e:
        logger.warning("历史提醒迁移异常: %s", e)
        return 0
