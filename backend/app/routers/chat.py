from __future__ import annotations

import json
import logging
import uuid
from typing import Any

from fastapi import APIRouter, Depends, Request, Response, WebSocket, WebSocketDisconnect
from pydantic import ValidationError
from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..chat_service import run_chat
from ..deps import ai_user, authenticate, check_user_rate, current_user, get_session
from ..errors import ApiError, bad_request, fields_from_errors, not_found, too_large, validation_error
from ..models import ChatMessage, ChatSession, User
from ..schemas import ChatReq
from ..serializers import message_out, session_out

log = logging.getLogger("hala.chat")
router = APIRouter(prefix="/v1")
MAX_WS_FRAME_CHARS = 16_384


@router.post("/chat")
async def chat(
    body: ChatReq,
    request: Request,
    response: Response,
    user: User = Depends(ai_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    result, reservation = await run_chat(
        session=session, settings=request.app.state.settings, providers=request.app.state.providers, user=user, req=body
    )
    response.headers.update(reservation.headers())
    return result


def _session_id(value: str) -> str:
    try:
        return str(uuid.UUID(value))
    except ValueError:
        raise not_found("Không tìm thấy phiên trò chuyện.") from None


@router.get("/chat/sessions")
async def list_sessions(user: User = Depends(current_user), session: AsyncSession = Depends(get_session)) -> list[dict[str, Any]]:
    rows = (
        await session.execute(
            select(ChatSession, func.count(ChatMessage.id))
            .outerjoin(ChatMessage, ChatMessage.session_id == ChatSession.id)
            .where(ChatSession.user_id == user.id)
            .group_by(ChatSession.id)
            .order_by(ChatSession.updated_at.desc())
            .limit(100)
        )
    ).all()
    return [session_out(s, int(n)) for s, n in rows]


async def _owned_session(session: AsyncSession, user: User, session_id: str) -> ChatSession:
    chat = await session.scalar(select(ChatSession).where(ChatSession.id == _session_id(session_id), ChatSession.user_id == user.id))
    if chat is None:
        raise not_found("Không tìm thấy phiên trò chuyện.")
    return chat


@router.get("/chat/sessions/{session_id}")
async def get_session_detail(session_id: str, user: User = Depends(current_user), session: AsyncSession = Depends(get_session)) -> dict[str, Any]:
    chat = await _owned_session(session, user, session_id)
    msgs = (await session.execute(select(ChatMessage).where(ChatMessage.session_id == chat.id).order_by(ChatMessage.id).limit(500))).scalars().all()
    return {"session": session_out(chat, len(msgs)), "messages": [message_out(m) for m in msgs]}


@router.delete("/chat/sessions/{session_id}")
async def delete_session(session_id: str, user: User = Depends(current_user), session: AsyncSession = Depends(get_session)) -> dict[str, bool]:
    chat = await _owned_session(session, user, session_id)
    await session.delete(chat)
    await session.commit()
    return {"ok": True}


# ------------------------------------------------------------------------------------------------ WebSocket
def _error_frame(err: ApiError) -> dict[str, Any]:
    return {"type": "error", **err.body()}


@router.websocket("/ws/chat")
async def ws_chat(websocket: WebSocket, token: str = "") -> None:
    """Trò chuyện liên tục qua WebSocket. Mỗi frame "message" tốn 1 lượt hạn mức `chat` giống POST /v1/chat."""
    app = websocket.app
    settings = app.state.settings
    await websocket.accept()
    try:
        async with app.state.sessionmaker() as session:
            user = await authenticate(settings, session, token)
            user_id = user.id
    except ApiError:
        await websocket.close(code=4401)
        return

    try:
        while True:
            try:
                raw = await websocket.receive_text()
            except KeyError:  # khung nhị phân
                await websocket.send_json(_error_frame(bad_request("Chỉ nhận khung văn bản JSON.")))
                continue
            if len(raw) > MAX_WS_FRAME_CHARS:
                await websocket.send_json(_error_frame(too_large("Khung dữ liệu quá lớn.")))
                continue
            try:
                frame = json.loads(raw)
            except ValueError:  # JSON hỏng
                await websocket.send_json(_error_frame(bad_request("Frame không phải JSON hợp lệ.")))
                continue
            kind = frame.get("type") if isinstance(frame, dict) else None
            if kind == "ping":
                await websocket.send_json({"type": "pong"})
                continue
            if kind != "message":
                await websocket.send_json(_error_frame(bad_request("Loại frame không được hỗ trợ (dùng type = message).")))
                continue
            await websocket.send_json({"type": "thinking"})
            try:
                req = ChatReq.model_validate({k: v for k, v in frame.items() if k != "type"})
                await check_user_rate(app.state.rate_limiter, settings, user_id)
                async with app.state.sessionmaker() as session:
                    current = await session.get(User, user_id)  # nạp lại: gói/khoá tài khoản có thể đã đổi
                    if current is None or not current.is_active:
                        await websocket.close(code=4401)
                        return
                    result, _ = await run_chat(session=session, settings=settings, providers=app.state.providers, user=current, req=req)
                await websocket.send_json({"type": "reply", "data": result})
            except ValidationError as e:
                await websocket.send_json(_error_frame(validation_error(fields_from_errors(e.errors()))))
            except ApiError as e:
                await websocket.send_json(_error_frame(e))
            except WebSocketDisconnect:
                raise
            except Exception:  # noqa: BLE001
                log.exception("Lỗi không mong đợi trong WebSocket chat")
                await websocket.send_json(_error_frame(ApiError(500, "INTERNAL_ERROR", "Máy chủ gặp lỗi. Hãy thử lại sau.")))
    except WebSocketDisconnect:
        return
