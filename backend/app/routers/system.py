from __future__ import annotations

import logging
from typing import Any

from fastapi import APIRouter, Depends, Request
from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession

from ..config import APP_VERSION, PLANS
from ..deps import get_session
from ..quota import limits_for
from ..utils import iso_z, utcnow

log = logging.getLogger("hala.system")
router = APIRouter()


@router.get("/healthz")
async def healthz() -> dict[str, bool]:
    """Kiểm tra sống (dùng cho Docker/Kubernetes) – không chạm CSDL."""
    return {"ok": True}


@router.get("/v1/status")
async def status(request: Request, session: AsyncSession = Depends(get_session)) -> dict[str, Any]:
    """Trạng thái máy chủ cho ứng dụng: CSDL, và từng khả năng AI đã cấu hình hay chưa (không bao giờ lộ khoá)."""
    s = request.app.state.settings
    providers = request.app.state.providers
    db_state = "ok"
    try:
        await session.execute(text("SELECT 1"))
    except Exception:  # noqa: BLE001 - chỉ báo trạng thái, chi tiết nằm trong log
        log.exception("Kiểm tra CSDL thất bại")
        db_state = "error"
    return {
        "ok": db_state == "ok",
        "version": APP_VERSION,
        "server_time": iso_z(utcnow()),
        "database": db_state,
        "registration_open": s.registration_open,
        "ai": providers.info(),
        "limits": {plan: limits_for(s, plan) for plan in PLANS},
    }
