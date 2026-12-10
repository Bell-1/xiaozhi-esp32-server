from datetime import datetime
from typing import TYPE_CHECKING

from config.logger import setup_logging
from plugins_func.register import register_function, ToolType, ActionResponse, Action
from core.utils import scheduled_tasks as st

if TYPE_CHECKING:
    from core.connection import ConnectionHandler

TAG = __name__
logger = setup_logging()

MANAGE_SCHEDULE_DESC = {
    "type": "function",
    "function": {
        "name": "manage_schedule",
        "description": (
            "管理定时提醒和闹钟。用户说“定个闹钟”“提醒我”“X分钟后叫我”“明天早上7点叫我起床”"
            "“我有哪些提醒”“取消提醒”时必须调用本工具，不要让大模型自己猜测时间。"
            "action=create 新建；action=list 查询；action=cancel 取消。"
            "when 必须填写用户原话中的时间说法，例如“10分钟后”“早上7点”“明天下午3点半”“每天7点”。"
            "text 填要提醒的事情，例如“喝水”“起床”“写作业”。"
            "kind=alarm 表示闹钟，kind=reminder 表示普通提醒，默认 reminder。"
        ),
        "parameters": {
            "type": "object",
            "properties": {
                "action": {
                    "type": "string",
                    "enum": ["create", "list", "cancel"],
                    "description": "create 新建提醒/闹钟，list 查询，cancel 取消",
                },
                "text": {
                    "type": "string",
                    "description": "提醒内容，例如喝水、起床、写作业；取消时也可作为关键词",
                },
                "when": {
                    "type": "string",
                    "description": "用户原话里的时间说法，例如 10分钟后 / 早上7点 / 明天下午3点半 / 每天7点",
                },
                "kind": {
                    "type": "string",
                    "enum": ["alarm", "reminder"],
                    "description": "alarm=闹钟，reminder=普通提醒，默认 reminder",
                },
                "keyword": {
                    "type": "string",
                    "description": "取消时用来匹配提醒内容的关键词",
                },
                "task_id": {
                    "type": "string",
                    "description": "取消指定任务时的任务ID，可选",
                },
            },
            "required": ["action"],
        },
    },
}


@register_function("manage_schedule", MANAGE_SCHEDULE_DESC, ToolType.SYSTEM_CTL)
def manage_schedule(
    conn: "ConnectionHandler",
    action: str = "create",
    text: str = None,
    when: str = None,
    kind: str = "reminder",
    keyword: str = None,
    task_id: str = None,
):
    device_id = getattr(conn, "device_id", None)
    if not device_id:
        return ActionResponse(Action.RESPONSE, response="设备还没有准备好，请稍后再试。")

    kind = "alarm" if kind == "alarm" else "reminder"
    action = (action or "create").lower()

    if action == "list":
        return _list_tasks(device_id)
    if action == "cancel":
        return _cancel_task(device_id, keyword or text, task_id)
    return _create_task(device_id, text, when, kind)


def _create_task(device_id, text, when, kind):
    content = (text or "").strip()
    generic = {
        "提醒", "提醒我", "提醒一下", "叫我", "叫我一下", "喊我", "叫我起床",
        "闹钟", "定闹钟", "时间到", "时间到了",
    }
    if not content or content in generic:
        content = "起床" if kind == "alarm" else "时间到啦"
    if len(content) > 30:
        content = content[:30]

    due_dt, repeat = st.parse_when(when or "")
    if due_dt is None:
        return ActionResponse(
            Action.RESPONSE,
            response="我没听清具体时间，可以说“10分钟后”，或者“明天早上7点”吗？",
        )

    task = st.create_task(device_id, content, due_dt, kind=kind, repeat=repeat)
    if not task:
        return ActionResponse(Action.RESPONSE, response="提醒设置失败了，再试一次好吗？")

    when_desc = st.describe_time(due_dt)
    if repeat == "daily":
        when_desc = "每天" + st.describe_clock(due_dt)
    elif repeat == "weekly":
        weekday_cn = "一二三四五六日"[due_dt.weekday()]
        when_desc = "每周" + weekday_cn + st.describe_clock(due_dt)
    label = "闹钟" if kind == "alarm" else "提醒"
    logger.bind(tag=TAG).info(
        f"创建定时任务: {label} {when_desc} {content} device={device_id}"
    )
    suffix = "" if content in ("时间到啦",) else f"：{content}"
    return ActionResponse(
        Action.RESPONSE, response=f"好的，{when_desc}的{label}设好了{suffix}。"
    )


def _list_tasks(device_id):
    tasks = st.list_tasks(device_id)
    if not tasks:
        return ActionResponse(Action.RESPONSE, response="现在还没有提醒哦。")

    now = datetime.now()
    parts = []
    for index, task in enumerate(tasks[:5], start=1):
        due = datetime.fromtimestamp(task["due_ts"])
        label = "闹钟" if task.get("kind") == "alarm" else "提醒"
        when_desc = st.describe_time(due, now)
        prefix = "（已错过，" + when_desc + "）" if task.get("missed") else when_desc
        parts.append(f"{index}，{prefix}的{label}，{task.get('text')}")
    more = "" if len(tasks) <= 5 else f"，还有{len(tasks) - 5}个没念"
    return ActionResponse(
        Action.RESPONSE,
        response=f"现在有{len(tasks)}个提醒：" + "；".join(parts) + more + "。",
    )


def _cancel_task(device_id, keyword, task_id):
    removed = st.cancel_tasks(device_id, keyword=keyword, task_id=task_id)
    if not removed:
        return ActionResponse(
            Action.RESPONSE, response="没有找到要取消的提醒，可以说一下提醒的内容。"
        )
    task = removed[0]
    label = "闹钟" if task.get("kind") == "alarm" else "提醒"
    when_desc = st.describe_time(datetime.fromtimestamp(task["due_ts"]))
    suffix = "" if len(removed) == 1 else f"等{len(removed)}个"
    return ActionResponse(
        Action.RESPONSE,
        response=f"好的，取消了{when_desc}的{label}{suffix}：{task.get('text')}。",
    )
