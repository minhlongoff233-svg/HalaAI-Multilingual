"""Gọi LLM và đọc kết quả có kiểm tra; sai định dạng thì thử lại có giới hạn rồi báo lỗi (không bịa kết quả)."""
from __future__ import annotations

import logging
from typing import Callable, TypeVar

from .ai.base import BadOutputError, LlmMessage, LlmProvider

log = logging.getLogger("hala.llm")
T = TypeVar("T")


async def ask_json(
    llm: LlmProvider,
    system: str,
    messages: list[LlmMessage],
    parse: Callable[[str], T],
    *,
    max_tokens: int,
    temperature: float,
    attempts: int = 2,
) -> T:
    """`parse` ném BadOutputError khi nội dung sai. Lỗi mạng/HTTP (ProviderError khác) không thử lại."""
    last: BadOutputError | None = None
    for _ in range(max(1, attempts)):
        text = await llm.complete(system, messages, json_mode=True, max_tokens=max_tokens, temperature=temperature)
        try:
            return parse(text)
        except BadOutputError as e:
            last = e
            log.warning("LLM trả nội dung sai định dạng: %s", e)
    raise last or BadOutputError("AI không trả về nội dung hợp lệ")
