#!/usr/bin/env python
# -*- coding: UTF-8 -*-
"""PowerContext 记忆联通性自检：直接驱动 MemoryProvider 完成写入与检索。"""
import asyncio
import sys
from types import SimpleNamespace

from core.providers.memory.powercontext.powercontext import MemoryProvider


def msg(role, content):
    return SimpleNamespace(role=role, content=content)


async def main():
    cfg = {
        "type": "powercontext",
        "base_url": "http://127.0.0.1:8010",
        "token": "",
        "limit": 5,
        "mode": "auto",
        "kind": "conversation",
        "scope_prefix": "xiaozhi",
        "auto_create_scope": True,
        "timeout": 10,
    }
    p = MemoryProvider(cfg)
    p.init_memory(role_id="selftest-device-01", llm=None)

    msgs = [
        msg("user", "我叫小明，最喜欢喝茉莉花茶。"),
        msg("assistant", "好的小明，我记住了你喜欢茉莉花茶。"),
        msg("user", "我养了一只叫团子的橘猫。"),
        msg("assistant", "团子这个名字真可爱。"),
    ]
    await p.save_memory(msgs, "selftest-session-1")
    got = await p.query_memory("我喜欢喝什么茶")
    print("检索结果1:", got or "<空>")
    got2 = await p.query_memory("我的猫叫什么")
    print("检索结果2:", got2 or "<空>")
    ok1 = "茉莉花茶" in got
    ok2 = "团子" in got2
    print("PASS" if ok1 and ok2 else "FAIL")
    return 0 if ok1 and ok2 else 1


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
