import copy
import os
import re
from typing import TYPE_CHECKING

from config.logger import setup_logging
from plugins_func.register import register_function, ToolType, ActionResponse, Action

if TYPE_CHECKING:
    from core.connection import ConnectionHandler

TAG = __name__
logger = setup_logging()

# 本地故事库目录：main/xiaozhi-server/data/stories
STORY_DIR = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))),
    "data",
    "stories",
)
SUPPORTED_EXTS = (".txt", ".md")

PLAY_STORY_DESC = {
    "type": "function",
    "function": {
        "name": "play_story",
        "description": "从本地故事库中朗读一首诗、儿歌或一个故事。用户想听故事、听古诗、听儿歌时调用。",
        "parameters": {
            "type": "object",
            "properties": {
                "title": {
                    "type": "string",
                    "description": "用户说出的篇目名称，原样传入即可（如“当归必归”）。用户没有说具体篇目时留空，会列出所有可讲的篇目。",
                }
            },
            "required": [],
        },
    },
}

LIST_STORIES_DESC = {
    "type": "function",
    "function": {
        "name": "list_stories",
        "description": "列出本地故事库里所有可以讲的诗、儿歌和故事的名字。",
        "parameters": {"type": "object", "properties": {}, "required": []},
    },
}


def _list_story_files():
    if not os.path.isdir(STORY_DIR):
        return []
    files = []
    for name in sorted(os.listdir(STORY_DIR)):
        if name.lower().endswith(SUPPORTED_EXTS):
            files.append(name)
    return files


def _clean_script(text):
    """清理剧本类文本：去掉舞台提示、角色标签、人物/道具等元信息，只保留要读的台词"""
    lines = []
    for raw in text.splitlines():
        line = raw.strip()
        if not line:
            continue
        # 整行都是舞台提示、音乐、灯光说明
        if re.match(r"^[（(【\[]", line) and re.search(r"[）)】\]]$", line):
            # 停顿/留白类提示转成省略号，让朗读有呼吸感
            if lines and re.search(r"停顿|留白|静默|片刻|稍停|停顿一下", line):
                lines[-1] = lines[-1] + "……"
            continue
        # 人物、道具、舞台、场景等元信息行
        if re.match(r"^(人物|道具|舞台|场景|背景|灯光|音效|音乐|时间|地点|旁白)[^：:]{0,6}\s*[:：]", line):
            continue
        # 去掉行内括号提示，如（欣喜，抬眼望向地球仪）
        line = re.sub(r"[（(【\[][^）)】\]]*[）)】\]]", "", line)
        # 去掉角色标签，如 A： / 合： / 全体：
        line = re.sub(r"^(?:[A-Za-z]{1,3}|合|全体|众人|齐)\s*[:：]\s*", "", line)
        line = line.strip()
        if line:
            lines.append(line)
    return "\n".join(lines)


def _read_story(filename):
    path = os.path.join(STORY_DIR, filename)
    # 防止路径穿越
    if os.path.commonpath([os.path.abspath(path), os.path.abspath(STORY_DIR)]) != os.path.abspath(STORY_DIR):
        return ""
    try:
        with open(path, "r", encoding="utf-8") as f:
            content = f.read().strip()
        # 去掉 Markdown 标题符号，避免被读出来
        content = re.sub(r"(?m)^#{1,6}\s*", "", content)
        return _clean_script(content)
    except OSError as e:
        logger.bind(tag=TAG).error(f"读取故事失败 {filename}: {e}")
        return ""


def _titles():
    return [os.path.splitext(name)[0] for name in _list_story_files()]


def _norm(text):
    """归一化：去掉标点、空格、符号，只留文字和数字（ASR 常丢失标点）"""
    return re.sub(r"[\W_]+", "", text or "").lower()


def _match_story(query):
    """按篇目名称做宽松匹配"""
    query = (query or "").strip()
    files = _list_story_files()
    if not files:
        return None
    if not query:
        return None

    q = _norm(query)
    if not q:
        return None

    # 1. 名称完全一致
    for name in files:
        stem = os.path.splitext(name)[0]
        if _norm(stem) == q:
            return name
    # 2. 名称包含关系（忽略标点、大小写）
    for name in files:
        stem = _norm(os.path.splitext(name)[0])
        if q in stem or stem in q:
            return name
    # 3. 正文首行匹配（很多诗文件名就是标题，这里作为兜底）
    for name in files:
        content = _read_story(name)
        if content and q in _norm(content.splitlines()[0]):
            return name
    return None


def _play_story_desc():
    """生成工具描述，并把当前故事库篇目告诉模型，避免模型自己编故事"""
    desc = copy.deepcopy(PLAY_STORY_DESC)
    titles = _titles()
    if titles:
        hint = (
            "本地故事库当前有这些篇目："
            + "、".join(f"《{t}》" for t in titles)
            + "。"
            "只要用户说“讲 / 播放 / 念 / 读 XX”且 XX 命中以上篇目（含同音、少标点的情况，如“当归必归”），"
            "必须调用本工具朗读原文，不要自己编故事，也不要回答“没有这个故事”。"
        )
    else:
        hint = "本地故事库当前为空。"
    desc["function"]["description"] = (
        "从本地故事库中朗读一首诗、儿歌或故事。" + hint
        + "用户没有指定篇目时留空 title，会列出所有可讲的篇目。"
    )
    return desc


@register_function("play_story", _play_story_desc(), ToolType.SYSTEM_CTL)
def play_story(conn: "ConnectionHandler", title=None):
    titles = _titles()
    if not titles:
        return ActionResponse(
            action=Action.RESPONSE,
            result="故事库为空",
            response="我的故事库还是空的，等放进去故事再讲给你听吧。",
        )

    if not title:
        return ActionResponse(
            action=Action.RESPONSE,
            result="未指定篇目",
            response="我这里有这些：" + "、".join(titles) + "。你想听哪一个？",
        )

    filename = _match_story(title)
    if not filename:
        return ActionResponse(
            action=Action.RESPONSE,
            result=f"未找到篇目: {title}",
            response="我没有找到《" + title + "》。我这里有这些：" + "、".join(titles) + "。",
        )

    content = _read_story(filename)
    if not content:
        return ActionResponse(
            action=Action.RESPONSE,
            result="读取失败",
            response="这个故事我一下子没找到，我们再试一次好不好？",
        )

    logger.bind(tag=TAG).info(f"朗读故事: {filename}, {len(content)} 字")
    # 讲故事时降速并使用“故事”情绪，让朗读更从容有感情；下一轮对话会清空
    conn.tts_style = {"emotion": "story", "rate": -150}
    return ActionResponse(
        action=Action.RESPONSE, result=f"朗读: {filename}", response=content
    )


@register_function("list_stories", LIST_STORIES_DESC, ToolType.SYSTEM_CTL)
def list_stories(conn: "ConnectionHandler"):
    titles = _titles()
    if not titles:
        return ActionResponse(
            action=Action.RESPONSE,
            result="故事库为空",
            response="我的故事库还是空的。",
        )
    return ActionResponse(
        action=Action.RESPONSE,
        result="列出故事",
        response="我会讲这些：" + "、".join(titles) + "。你想听哪一个？",
    )
