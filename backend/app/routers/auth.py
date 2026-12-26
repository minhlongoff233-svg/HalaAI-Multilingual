from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, Request
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession
from starlette.concurrency import run_in_threadpool

from ..config import Settings
from ..deps import check_auth_rate, current_user, get_session
from ..errors import ApiError, conflict, forbidden, unauthorized, validation_error
from ..models import User
from ..quota import day_key
from ..schemas import LoginReq, RegisterReq, UpdateMeReq
from ..security import DUMMY_HASH, create_access_token, hash_password, is_valid_email, normalize_email, verify_password
from ..serializers import user_out
from ..usage import UsageService
from ..utils import utcnow

router = APIRouter(prefix="/v1")


def auth_response(user: User, settings: Settings) -> dict[str, Any]:
    token, expires_in = create_access_token(settings.jwt_secret, user.id, user.token_version, settings.access_token_minutes)
    return {"access_token": token, "token_type": "bearer", "expires_in": expires_in, "user": user_out(user)}


@router.post("/auth/register", status_code=201)
async def register(body: RegisterReq, request: Request, session: AsyncSession = Depends(get_session)) -> dict[str, Any]:
    await check_auth_rate(request)
    s: Settings = request.app.state.settings
    if not s.registration_open:
        raise ApiError(403, "REGISTRATION_CLOSED", "Máy chủ đang đóng đăng ký tài khoản mới.")
    email = normalize_email(body.email)
    if not is_valid_email(email):
        raise validation_error([{"field": "email", "message": "Email không hợp lệ."}])
    if await session.scalar(select(User.id).where(User.email == email)) is not None:
        raise conflict("Email này đã được đăng ký.", "EMAIL_TAKEN")
    password_hash = await run_in_threadpool(hash_password, body.password)
    user = User(
        email=email,
        password_hash=password_hash,
        display_name=body.display_name.strip(),
        is_admin=email in s.admin_emails,
        created_at=utcnow(),
    )
    session.add(user)
    try:
        await session.commit()
    except IntegrityError:  # hai yêu cầu đăng ký cùng email chạy song song
        await session.rollback()
        raise conflict("Email này đã được đăng ký.", "EMAIL_TAKEN") from None
    return auth_response(user, s)


@router.post("/auth/login")
async def login(body: LoginReq, request: Request, session: AsyncSession = Depends(get_session)) -> dict[str, Any]:
    await check_auth_rate(request)
    s: Settings = request.app.state.settings
    user = await session.scalar(select(User).where(User.email == normalize_email(body.email)))
    # Luôn băm một lần (kể cả khi email không tồn tại) để không lộ email nào đã đăng ký qua thời gian phản hồi.
    ok = await run_in_threadpool(verify_password, body.password, user.password_hash if user else DUMMY_HASH)
    if user is None or not ok:
        raise unauthorized("Email hoặc mật khẩu không đúng.", "INVALID_CREDENTIALS")
    if not user.is_active:
        raise forbidden("Tài khoản đã bị khoá.", "ACCOUNT_DISABLED")
    user.last_login_at = utcnow()
    await session.commit()
    return auth_response(user, s)


@router.post("/auth/refresh")
async def refresh(request: Request, user: User = Depends(current_user)) -> dict[str, Any]:
    return auth_response(user, request.app.state.settings)


@router.post("/auth/logout-all")
async def logout_all(user: User = Depends(current_user), session: AsyncSession = Depends(get_session)) -> dict[str, bool]:
    user.token_version += 1  # mọi token cũ (kể cả token hiện tại) hết hiệu lực
    await session.commit()
    return {"ok": True}


@router.get("/me")
async def me(request: Request, user: User = Depends(current_user), session: AsyncSession = Depends(get_session)) -> dict[str, Any]:
    usage = await UsageService(session, request.app.state.settings).snapshot(user)
    return {"user": user_out(user), "day": day_key(), "usage": usage}


@router.patch("/me")
async def update_me(body: UpdateMeReq, user: User = Depends(current_user), session: AsyncSession = Depends(get_session)) -> dict[str, Any]:
    if body.display_name is not None:
        user.display_name = body.display_name.strip()
        await session.commit()
    return user_out(user)


@router.delete("/me")
async def delete_me(user: User = Depends(current_user), session: AsyncSession = Depends(get_session)) -> dict[str, bool]:
    await session.delete(user)  # khoá ngoại ON DELETE CASCADE xoá toàn bộ dữ liệu liên quan
    await session.commit()
    return {"ok": True}
