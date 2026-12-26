"""Phụ thuộc dùng chung cho router: phiên DB, người dùng hiện tại, giới hạn tần suất."""
from __future__ import annotations

from typing import AsyncIterator

from fastapi import Depends, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.ext.asyncio import AsyncSession

from .ai.registry import Providers
from .config import Settings
from .errors import forbidden, rate_limited, unauthorized
from .models import User
from .quota import RateLimiter
from .security import TokenError, TokenExpired, decode_access_token
from .utils import client_ip

_bearer = HTTPBearer(auto_error=False)


def get_settings_dep(request: Request) -> Settings:
    return request.app.state.settings  # type: ignore[no-any-return]


def get_providers(request: Request) -> Providers:
    return request.app.state.providers  # type: ignore[no-any-return]


async def get_session(request: Request) -> AsyncIterator[AsyncSession]:
    async with request.app.state.sessionmaker() as session:
        yield session


async def authenticate(settings: Settings, session: AsyncSession, token: str) -> User:
    """Giải mã JWT và nạp người dùng; dùng chung cho REST và WebSocket."""
    try:
        data = decode_access_token(settings.jwt_secret, token)
    except TokenExpired:
        raise unauthorized("Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.", "TOKEN_EXPIRED") from None
    except TokenError:
        raise unauthorized() from None
    user = await session.get(User, data["uid"])
    if user is None or user.token_version != data["tv"]:
        raise unauthorized("Phiên đăng nhập không còn hiệu lực. Hãy đăng nhập lại.")
    if not user.is_active:
        raise forbidden("Tài khoản đã bị khoá.", "ACCOUNT_DISABLED")
    return user


async def current_user(
    request: Request,
    session: AsyncSession = Depends(get_session),
    creds: HTTPAuthorizationCredentials | None = Depends(_bearer),
) -> User:
    if creds is None or creds.scheme.lower() != "bearer" or not creds.credentials:
        raise unauthorized()
    return await authenticate(request.app.state.settings, session, creds.credentials)


async def admin_user(user: User = Depends(current_user)) -> User:
    if not user.is_admin:
        raise forbidden()
    return user


async def check_user_rate(limiter: RateLimiter, settings: Settings, user_id: int) -> None:
    decision = await limiter.hit(f"user:{user_id}", settings.rate_limit_per_minute)
    if not decision.allowed:
        raise rate_limited(decision.retry_after)


async def ai_user(request: Request, user: User = Depends(current_user)) -> User:
    """Người dùng đã đăng nhập + còn trong giới hạn tần suất/phút (áp dụng cho mọi endpoint AI)."""
    await check_user_rate(request.app.state.rate_limiter, request.app.state.settings, user.id)
    return user


async def check_auth_rate(request: Request) -> None:
    """Chống dò mật khẩu/spam đăng ký: giới hạn theo IP."""
    s: Settings = request.app.state.settings
    ip = client_ip(request, s.trust_proxy_headers)
    decision = await request.app.state.rate_limiter.hit(f"auth:{ip}", s.auth_rate_limit_per_minute)
    if not decision.allowed:
        raise rate_limited(decision.retry_after)
