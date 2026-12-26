"""Quản trị: xem danh sách người dùng, đổi gói (free/pro), khoá/mở tài khoản. Chỉ tài khoản is_admin."""
from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, Query
from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..deps import admin_user, get_session
from ..errors import bad_request, not_found
from ..models import User
from ..schemas import AdminPatchReq
from ..serializers import admin_user_out

router = APIRouter(prefix="/v1/admin")


@router.get("/users")
async def list_users(
    limit: int = Query(default=50, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
    _: User = Depends(admin_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    rows = (await session.scalars(select(User).order_by(User.id).limit(limit).offset(offset))).all()
    total = await session.scalar(select(func.count()).select_from(User))
    return {"users": [admin_user_out(u) for u in rows], "total": int(total or 0)}


@router.patch("/users/{user_id}")
async def patch_user(
    user_id: int,
    body: AdminPatchReq,
    admin: User = Depends(admin_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    target = await session.get(User, user_id)
    if target is None:
        raise not_found("Không tìm thấy người dùng.")
    if body.is_active is False and target.id == admin.id:
        raise bad_request("Không thể tự khoá tài khoản của chính mình.")
    if body.plan is not None:
        target.plan = body.plan
    if body.is_active is not None:
        target.is_active = body.is_active
        if not body.is_active:
            target.token_version += 1  # buộc đăng xuất mọi thiết bị của tài khoản bị khoá
    await session.commit()
    return admin_user_out(target)
