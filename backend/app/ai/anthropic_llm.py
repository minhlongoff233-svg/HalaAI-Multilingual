"""Nhà cung cấp LLM Anthropic (Messages API). Khoá chỉ nằm trên máy chủ."""
from __future__ import annotations

import logging
from typing import Any

from .base import BadOutputError, LlmMessage, LlmProvider, ProviderError
from .http import HttpClient, error_snippet

log = logging.getLogger("hala.ai.anthropic")

API_VERSION = "2023-06-01"
START_TURN = "(Bắt đầu cuộc trò chuyện.)"


def normalize_messages(messages: list[LlmMessage]) -> list[dict[str, str]]:
    """Anthropic yêu cầu: bắt đầu bằng lượt 'user', không có nội dung rỗng; gộp các lượt liền kề cùng vai."""
    out: list[dict[str, str]] = []
    for m in messages:
        text = m.content.strip()
        if not text or m.role not in ("user", "assistant"):
            continue
        if out and out[-1]["role"] == m.role:
            out[-1]["content"] += "\n\n" + text
        else:
            out.append({"role": m.role, "content": text})
    if not out or out[0]["role"] != "user":
        out.insert(0, {"role": "user", "content": START_TURN})
    return out


class AnthropicLlm(LlmProvider):
    name = "anthropic"

    def __init__(
        self,
        http: HttpClient,
        api_key: str,
        model: str,
        base_url: str = "https://api.anthropic.com",
        *,
        timeout: float = 60.0,
    ) -> None:
        self._http = http
        self._key = api_key
        self.model = model
        self._base = base_url.rstrip("/")
        self._timeout = timeout

    async def complete(
        self,
        system: str,
        messages: list[LlmMessage],
        *,
        json_mode: bool = True,
        max_tokens: int = 900,
        temperature: float = 0.6,
    ) -> str:
        body: dict[str, Any] = {
            "model": self.model,
            "max_tokens": max_tokens,
            "system": system,
            "messages": normalize_messages(messages),
            "temperature": temperature,
        }
        headers = {"x-api-key": self._key, "anthropic-version": API_VERSION, "content-type": "application/json"}

        resp = None
        for attempt in range(2):
            resp = await self._http.post(f"{self._base}/v1/messages", headers=headers, json=body, timeout=self._timeout)
            if 200 <= resp.status_code < 300:
                break
            snippet = error_snippet(resp)
            if resp.status_code == 400 and attempt == 0 and "temperature" in snippet.lower() and "temperature" in body:
                body.pop("temperature")  # một số mô hình không cho đặt temperature
                continue
            log.warning("Anthropic lỗi HTTP %s: %s", resp.status_code, snippet)
            raise ProviderError(f"Anthropic HTTP {resp.status_code}")
        if resp is None or not (200 <= resp.status_code < 300):
            raise ProviderError("Anthropic không phản hồi")

        try:
            blocks = resp.json()["content"]
            text = "".join(str(b.get("text", "")) for b in blocks if isinstance(b, dict) and b.get("type") == "text")
        except (ValueError, KeyError, TypeError, AttributeError) as e:
            raise BadOutputError("Anthropic trả về cấu trúc không đọc được") from e
        if not text.strip():
            raise BadOutputError("Anthropic trả về nội dung rỗng")
        return text
