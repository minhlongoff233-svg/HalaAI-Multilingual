"""Chuyển đối tượng CSDL thành dict JSON theo docs/API_CONTRACT.md."""
from __future__ import annotations

from typing import Any

from .models import ChatMessage, ChatSession, User
from .utils import iso_z, iso_z_opt


def user_out(u: User) -> dict[str, Any]:
    return {
        "id": u.id,
        "email": u.email,
        "display_name": u.display_name,
        "plan": u.plan,
        "is_admin": bool(u.is_admin),
        "created_at": iso_z(u.created_at),
    }


def admin_user_out(u: User) -> dict[str, Any]:
    out = user_out(u)
    out["is_active"] = bool(u.is_active)
    out["last_login_at"] = iso_z_opt(u.last_login_at)
    return out


def session_out(s: ChatSession, message_count: int) -> dict[str, Any]:
    return {
        "id": s.id,
        "title": s.title,
        "source_lang": s.source_lang,
        "target_lang": s.target_lang,
        "level": s.level,
        "scenario": s.scenario,
        "created_at": iso_z(s.created_at),
        "updated_at": iso_z(s.updated_at),
        "message_count": message_count,
    }


def message_out(m: ChatMessage) -> dict[str, Any]:
    return {"id": m.id, "role": m.role, "text": m.text, "meta": m.meta or {}, "created_at": iso_z(m.created_at)}
