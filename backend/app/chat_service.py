"""Luồng trò chuyện AI dùng chung cho REST (/v1/chat) và WebSocket (/v1/ws/chat)."""
from __future__ import annotations

import logging
from typing import Any

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from .ai.base import BadOutputError, LlmMessage, LlmProvider, ProviderError
from .ai.registry import Providers
from .config import Settings
from .errors import bad_request, not_found, provider_error
from .models import ChatMessage, ChatSession, User
from .prompts import build_chat_messages, build_chat_system, clean_free_text, parse_chat_output
from .schemas import ChatReq
from .usage import Reservation, UsageService
from .utils import utcnow

log = logging.getLogger("hala.chat")

HISTORY_LIMIT = 12  # số tin nhắn gần nhất đưa vào ngữ cảnh
SCENARIO_TITLES = {
    "free_talk": "Trò chuyện tự do",
    "order_food": "Gọi món ăn",
    "introduce": "Làm quen, tự giới thiệu",
    "travel": "Du lịch",
    "shopping": "Mua sắm",
    "job_interview": "Phỏng vấn xin việc",
}


def _title(req: ChatReq) -> str:
    if req.start or not req.message.strip():
        return SCENARIO_TITLES.get(req.scenario) or clean_free_text(req.scenario, 40) or "Trò chuyện"
    return clean_free_text(req.message, 40) or "Trò chuyện"


async def _ask(llm: LlmProvider, system: str, messages: list[LlmMessage], *, explain: bool, start: bool) -> dict[str, Any]:
    """Gọi LLM; nếu trả sai định dạng JSON thì thử lại đúng một lần (lỗi mạng/HTTP không thử lại)."""
    last: BadOutputError | None = None
    for _ in range(2):
        try:
            text = await llm.complete(system, messages, json_mode=True, max_tokens=900, temperature=0.6)
            return parse_chat_output(text, explain=explain, start=start)
        except BadOutputError as e:
            last = e
            log.warning("LLM trả sai định dạng: %s", e)
    raise last or BadOutputError("AI không trả lời")


async def run_chat(
    *, session: AsyncSession, settings: Settings, providers: Providers, user: User, req: ChatReq
) -> tuple[dict[str, Any], Reservation]:
    llm = providers.require_llm()  # chưa cấu hình → 503 AI_NOT_CONFIGURED, chưa tốn hạn mức

    chat: ChatSession | None = None
    history: list[tuple[str, str]] = []
    if req.session_id:
        chat = await session.scalar(select(ChatSession).where(ChatSession.id == req.session_id, ChatSession.user_id == user.id))
        if chat is None:
            raise not_found("Không tìm thấy phiên trò chuyện.")
        rows = (
            await session.execute(
                select(ChatMessage.role, ChatMessage.text).where(ChatMessage.session_id == chat.id).order_by(ChatMessage.id.desc()).limit(HISTORY_LIMIT)
            )
        ).all()
        history = [(role, text) for role, text in reversed(rows)]
    if req.start and history:
        raise bad_request("start=true chỉ dùng cho phiên trò chuyện mới.")

    usage = UsageService(session, settings)
    reservation = await usage.reserve(user, "chat")
    try:
        system = build_chat_system(
            source_lang=req.source_lang,
            target_lang=req.target_lang,
            level=req.level,
            scenario=req.scenario,
            explain=req.explain,
            start=req.start,
            input_mode=req.input_mode,
            stt_confidence=req.stt_confidence,
            expected_text=req.expected_text,
        )
        messages = build_chat_messages(history, req.message, start=req.start)
        parsed = await _ask(llm, system, messages, explain=req.explain, start=req.start)

        now = utcnow()
        if chat is None:
            chat = ChatSession(
                user_id=user.id,
                title=_title(req),
                source_lang=req.source_lang,
                target_lang=req.target_lang,
                level=req.level,
                scenario=req.scenario,
                created_at=now,
                updated_at=now,
            )
            session.add(chat)
            await session.flush()  # cấp id (UUID) cho phiên mới
        else:
            chat.source_lang, chat.target_lang, chat.level, chat.scenario = req.source_lang, req.target_lang, req.level, req.scenario
            chat.updated_at = now
        if not req.start:
            session.add(
                ChatMessage(
                    session_id=chat.id,
                    role="user",
                    text=req.message.strip(),
                    meta={
                        "input_mode": req.input_mode,
                        "stt_confidence": req.stt_confidence,
                        "expected_text": req.expected_text,
                        "feedback": parsed["feedback"],
                    },
                    created_at=now,
                )
            )
        reply = parsed["reply"]
        session.add(
            ChatMessage(
                session_id=chat.id,
                role="assistant",
                text=reply["text"],
                meta={"reading": reply["reading"], "translation": reply["translation"], "tip": reply["tip"], "suggestions": parsed["suggestions"]},
                created_at=now,
            )
        )
        await session.commit()
    except ProviderError as e:  # gồm BadOutputError
        await session.rollback()
        await usage.refund(reservation)
        log.warning("Trò chuyện AI thất bại: %s", e)
        raise provider_error() from e
    except Exception:
        await session.rollback()
        await usage.refund(reservation)
        raise

    result = {
        "session_id": chat.id,
        "reply": parsed["reply"],
        "feedback": parsed["feedback"],
        "suggestions": parsed["suggestions"],
        "usage": reservation.usage(),
    }
    return result, reservation
