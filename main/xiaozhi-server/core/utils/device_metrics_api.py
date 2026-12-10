"""设备运行指标上报客户端。

语音服务通过设备 MCP 工具（get_device_status）获取电量、音量与网络信息后，
上报到 manager-api 内部接口，供家长端展示。
"""

import logging
import os

import requests
import yaml

logger = logging.getLogger("device_metrics_api")

_PROJECT_DIR = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

_DEFAULT_BASE = "http://127.0.0.1:8002/xiaozhi"
_DEFAULT_TOKEN = "xiaozhi-internal-2026"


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


def _post_internal(path, payload=None):
    base, token = _settings()
    headers = {
        "X-Service-Token": token,
        "X-Tenant-Id": "1",
        "Content-Type": "application/json",
    }
    resp = requests.post(f"{base}{path}", json=payload or {}, headers=headers, timeout=3.0)
    data = resp.json()
    if data.get("code") != 0:
        logger.warning("内部接口返回异常: %s", data.get("msg"))


def report_device_heartbeat(mac_address):
    """设备在线心跳：连接期间定期调用，断连后由过期时间自动失效。"""
    if not mac_address:
        return
    try:
        _post_internal(f"/internal/device/{mac_address}/heartbeat")
    except Exception as e:
        logger.warning("设备在线心跳上报失败: %s", e)


def report_device_offline(mac_address):
    """设备连接断开时立即标记离线。"""
    if not mac_address:
        return
    try:
        _post_internal(f"/internal/device/{mac_address}/offline")
    except Exception as e:
        logger.warning("设备离线状态上报失败: %s", e)


def report_device_metrics(mac_address, battery_level=None, battery_charging=None,
                          volume=None, wifi_ssid=None, wifi_rssi=None, wifi_ip=None,
                          ota_status=None, ota_progress=None, ota_error=None):
    if not mac_address:
        return
    payload = {
        "batteryLevel": battery_level,
        "batteryCharging": battery_charging,
        "volume": volume,
        "wifiSsid": wifi_ssid,
        "wifiRssi": wifi_rssi,
        "wifiIp": wifi_ip,
        "otaStatus": ota_status,
        "otaProgress": ota_progress,
        "otaError": ota_error,
    }
    payload = {k: v for k, v in payload.items() if v is not None}
    if not payload:
        return

    base, token = _settings()
    headers = {
        "X-Service-Token": token,
        "X-Tenant-Id": "1",
        "Content-Type": "application/json",
    }
    try:
        resp = requests.post(
            f"{base}/internal/device/{mac_address}/metrics",
            json=payload, headers=headers, timeout=3.0,
        )
        data = resp.json()
        if data.get("code") != 0:
            logger.warning("设备指标上报返回异常: %s", data.get("msg"))
    except Exception as e:
        logger.warning("设备指标上报失败: %s", e)
