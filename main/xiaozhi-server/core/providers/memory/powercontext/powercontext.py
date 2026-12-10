#!/usr/bin/env python
# -*- coding: UTF-8 -*-
"""
PowerContext 记忆提供者。

通过 PowerContext Server 的 HTTP API 实现长期记忆：
  - POST /v1/memory/remember  写入记忆（Atomic Memory）
  - POST /v1/memory/search    检索记忆
  - GET  /v1/scopes           按标题查找 Scope
  - POST /v1/scopes           创建 Scope

每台设备（role_id = 设备 MAC）对应一个 Scope，实现记忆隔离。

配置项（控制台“记忆模型”里填写）：
  - base_url          PowerContext Server 地址，默认 http://127.0.0.1:8010
  - token             访问令牌，服务端关闭认证时留空
  - limit             检索返回条数，默认 5
  - mode              检索模式 auto/text/vector，默认 auto（无 embedding 时自动退回 text）
  - kind              写入记忆的类型，默认 conversation
  - scope_prefix      Scope 标题前缀，默认 xiaozhi
  - auto_create_scope 首次使用时自动创建设备 Scope，默认 true
  - timeout           HTTP 超时秒数，默认 10
"""

import asyncio
import hashlib
import json
import os
import traceback

import httpx

from ..base import MemoryProviderBase, logger
from config.config_loader import get_project_dir

TAG = __name__

MAX_TEXT_BYTES = 8000
MAX_SAVED_HASHES = 1000


def _extract_content(content):
    """ASR 结果可能是 JSON（含 content/emotion 等），取出真正的文本。"""
    if not isinstance(content, str):
        return ""
    text = content.strip()
    if text.startswith("{") and text.endswith("}"):
        try:
            data = json.loads(text)
            if isinstance(data, dict) and "content" in data:
                return str(data["content"] or "").strip()
        except (json.JSONDecodeError, TypeError, ValueError):
            pass
    return text


def _clip_bytes(text, limit=MAX_TEXT_BYTES):
    """按 UTF-8 字节数截断，避免超过服务端 8192 字节限制。"""
    data = text.encode("utf-8")
    if len(data) <= limit:
        return text
    return data[:limit].decode("utf-8", errors="ignore")


class MemoryProvider(MemoryProviderBase):
    def __init__(self, config, summary_memory=None):
        super().__init__(config)
        self.base_url = str(config.get("base_url") or "http://127.0.0.1:8010").rstrip("/")
        self.token = str(config.get("token") or "").strip()
        try:
            self.limit = max(1, min(50, int(config.get("limit") or 5)))
        except (TypeError, ValueError):
            self.limit = 5
        self.mode = str(config.get("mode") or "auto")
        self.kind = str(config.get("kind") or "conversation")
        self.scope_prefix = str(config.get("scope_prefix") or "xiaozhi").strip()
        try:
            self.timeout = max(1.0, float(config.get("timeout") or 10))
        except (TypeError, ValueError):
            self.timeout = 10.0
        self.auto_create_scope = str(
            config.get("auto_create_scope", True)
        ).lower() in ("true", "1", "yes")

        self.state_path = os.path.join(
            get_project_dir(), "data", ".powercontext_scopes.json"
        )
        self.state = self._load_state()
        self._scope_lock = asyncio.Lock()

        logger.bind(tag=TAG).info(
            f"PowerContext 记忆已启用: base_url={self.base_url}, "
            f"limit={self.limit}, scope_prefix={self.scope_prefix}"
        )

    # ---------- 本地状态 ----------

    def _load_state(self):
        try:
            if os.path.exists(self.state_path):
                with open(self.state_path, "r", encoding="utf-8") as f:
                    data = json.load(f)
                if isinstance(data, dict):
                    data.setdefault("scopes", {})
                    data.setdefault("saved", {})
                    return data
        except Exception as e:
            logger.bind(tag=TAG).warning(f"读取 PowerContext 作用域缓存失败: {e}")
        return {"scopes": {}, "saved": {}}

    def _save_state(self):
        try:
            os.makedirs(os.path.dirname(self.state_path), exist_ok=True)
            tmp = f"{self.state_path}.tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(self.state, f, ensure_ascii=False, indent=2)
            os.replace(tmp, self.state_path)
        except Exception as e:
            logger.bind(tag=TAG).warning(f"写入 PowerContext 作用域缓存失败: {e}")

    # ---------- HTTP ----------

    def _headers(self):
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        return headers

    async def _post(self, path, payload):
        async with httpx.AsyncClient(timeout=self.timeout) as client:
            resp = await client.post(
                f"{self.base_url}{path}", json=payload, headers=self._headers()
            )
        if resp.status_code >= 400:
            raise RuntimeError(
                f"{path} 返回 {resp.status_code}: {resp.text[:300]}"
            )
        return resp.json()

    async def _get(self, path, params):
        async with httpx.AsyncClient(timeout=self.timeout) as client:
            return await client.get(
                f"{self.base_url}{path}", params=params, headers=self._headers()
            )

    # ---------- Scope ----------

    def _scope_title(self, role_id):
        return f"{self.scope_prefix}-{role_id}"[:200]

    async def _ensure_scope(self):
        role_id = getattr(self, "role_id", None)
        if not role_id:
            return None

        cached = self.state["scopes"].get(role_id)
        if cached:
            return cached

        async with self._scope_lock:
            cached = self.state["scopes"].get(role_id)
            if cached:
                return cached

            title = self._scope_title(role_id)

            # 先按标题查找，避免重启后重复创建
            try:
                resp = await self._get(
                    "/v1/scopes",
                    {"query": title, "query_field": "title", "limit": 20},
                )
                if resp.status_code < 400:
                    for item in resp.json().get("items", []):
                        if item.get("title") == title:
                            scope_id = item["scope_id"]
                            self.state["scopes"][role_id] = scope_id
                            self._save_state()
                            logger.bind(tag=TAG).info(
                                f"复用 PowerContext 记忆空间: {title} -> {scope_id}"
                            )
                            return scope_id
            except Exception as e:
                logger.bind(tag=TAG).warning(f"查找 PowerContext 记忆空间失败: {e}")

            if not self.auto_create_scope:
                logger.bind(tag=TAG).warning(
                    f"未找到 PowerContext 记忆空间 {title}，且未开启自动创建"
                )
                return None

            created = await self._post(
                "/v1/scopes",
                {
                    "title": title,
                    "summary": f"小智设备 {role_id} 的长期记忆空间",
                    "idempotency_key": f"{self.scope_prefix}-scope-{role_id}"[:256],
                    "external_references": [
                        {"kind": "xiaozhi_device", "value": str(role_id)}
                    ],
                },
            )
            scope_id = created.get("scope_id")
            if scope_id:
                self.state["scopes"][role_id] = scope_id
                self._save_state()
                logger.bind(tag=TAG).info(
                    f"创建 PowerContext 记忆空间: {title} -> {scope_id}"
                )
            return scope_id

    # ---------- 记忆写入 ----------

    @staticmethod
    def _build_turns(msgs):
        """把对话整理成若干条“用户提问 + 助手回答”的记忆文本。"""
        turns = []
        pending_user = None
        last_assistant = None

        for msg in msgs:
            role = getattr(msg, "role", None)
            if role in ("system", "tool"):
                continue
            content = _extract_content(getattr(msg, "content", ""))
            if not content:
                continue
            if role == "user":
                # 上一轮用户话没有回复，也保留
                if pending_user:
                    turns.append((pending_user, last_assistant))
                pending_user = content
                last_assistant = None
            elif role == "assistant":
                if pending_user:
                    turns.append((pending_user, content))
                    pending_user = None
                    last_assistant = None
                else:
                    last_assistant = content

        if pending_user:
            turns.append((pending_user, last_assistant))
        return turns

    async def save_memory(self, msgs, session_id=None):
        if not getattr(self, "role_id", None):
            return None

        try:
            turns = self._build_turns(msgs or [])
            if not turns:
                return None

            scope_id = await self._ensure_scope()
            if not scope_id:
                return None

            saved_hashes = self.state["saved"].setdefault(self.role_id, [])
            saved_set = set(saved_hashes)
            existing_texts = set()
            try:
                existing = await self._post(
                    "/v1/memory/entries/list", {"scope_id": scope_id, "limit": 100}
                )
                for entry in existing.get("entries") or []:
                    existing_texts.add((entry.get("text") or "").strip())
            except Exception as e:
                logger.bind(tag=TAG).warning(f"读取已有记忆失败，跳过服务端去重: {e}")
            new_count = 0

            for user_text, assistant_text in turns:
                if len(user_text) < 2:
                    continue
                if len(user_text) > 500:
                    user_text = user_text[:500]
                if assistant_text:
                    text = f"用户：{user_text}\n助手：{assistant_text[:1000]}"
                else:
                    text = f"用户：{user_text}"
                text = _clip_bytes(text)

                digest = hashlib.sha256(text.encode("utf-8")).hexdigest()
                if digest in saved_set or text in existing_texts:
                    continue

                await self._post(
                    "/v1/memory/remember",
                    {
                        "scope_id": scope_id,
                        "kind": self.kind,
                        "text": text,
                        "reason": f"session:{session_id}" if session_id else None,
                    },
                )
                saved_set.add(digest)
                existing_texts.add(text)
                saved_hashes.append(digest)
                new_count += 1

            if new_count:
                self.state["saved"][self.role_id] = saved_hashes[-MAX_SAVED_HASHES:]
                self._save_state()
                logger.bind(tag=TAG).info(
                    f"PowerContext 已写入 {new_count} 条记忆 - Role: {self.role_id}"
                )
            return None
        except Exception as e:
            logger.bind(tag=TAG).error(f"PowerContext 保存记忆失败: {e}")
            logger.bind(tag=TAG).debug(traceback.format_exc())
            return None

    # ---------- 记忆检索 ----------

    @staticmethod
    def _compact(text):
        return "".join(
            ch for ch in text if ch.isalnum()
        ).lower()

    @classmethod
    def _local_rank(cls, entries, query, limit):
        """服务端只做分词 AND 匹配，中文自然提问常常检不到；用字/双字重合度兜底。"""
        q = cls._compact(query)
        if not q:
            return []
        q_chars = set(q)
        q_bigrams = {q[i:i + 2] for i in range(len(q) - 1)}

        scored = []
        for entry in entries:
            text = (entry.get("text") or "").strip()
            if not text:
                continue
            t = cls._compact(text)
            if not t:
                continue
            char_hits = len(q_chars & set(t))
            t_bigrams = {t[i:i + 2] for i in range(len(t) - 1)}
            bigram_hits = len(q_bigrams & t_bigrams)
            if bigram_hits < 2 and char_hits < 3:
                continue
            scored.append((bigram_hits * 2 + char_hits, text))

        scored.sort(key=lambda item: item[0], reverse=True)
        return [text for _, text in scored[:limit]]

    async def _fallback_search(self, scope_id, search_query):
        try:
            data = await self._post(
                "/v1/memory/entries/list",
                {"scope_id": scope_id, "limit": 100},
            )
            return self._local_rank(data.get("entries") or [], search_query, self.limit)
        except Exception as e:
            logger.bind(tag=TAG).warning(f"PowerContext 兜底检索失败: {e}")
            return []

    async def query_memory(self, query: str) -> str:
        if not getattr(self, "role_id", None):
            return ""

        try:
            search_query = _extract_content(query)
            if not search_query:
                return ""
            search_query = _clip_bytes(search_query, 2000)

            scope_id = await self._ensure_scope()
            if not scope_id:
                return ""

            payload = {
                "scope_id": scope_id,
                "query": search_query,
                "limit": self.limit,
            }
            if self.mode and self.mode != "auto":
                payload["mode"] = self.mode

            data = await self._post("/v1/memory/search", payload)
            hits = data.get("hits") or []
            lines = []
            for hit in hits:
                memory = hit.get("memory") or {}
                text = (memory.get("text") or "").strip()
                if text:
                    lines.append(f"- {text}")

            if not lines:
                for text in await self._fallback_search(scope_id, search_query):
                    lines.append(f"- {text}")

            if not lines:
                return ""
            logger.bind(tag=TAG).debug(f"PowerContext 命中 {len(lines)} 条记忆")
            return "\n".join(lines)
        except Exception as e:
            logger.bind(tag=TAG).error(f"PowerContext 查询记忆失败: {e}")
            logger.bind(tag=TAG).debug(traceback.format_exc())
            return ""
