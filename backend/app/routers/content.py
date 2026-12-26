from __future__ import annotations

import hashlib
import json
from typing import Any

from fastapi import APIRouter, Depends, Request, Response
from sqlalchemy.ext.asyncio import AsyncSession

from ..config import SUPPORTED_LANGS
from ..content_store import build_bundle, build_manifest
from ..deps import get_session
from ..errors import not_found

router = APIRouter(prefix="/v1")


def _etag_response(request: Request, payload: dict[str, Any]) -> Response:
    """JSON gọn + ETag để ứng dụng di động tải có điều kiện (304 khi chưa đổi)."""
    body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    etag = '"' + hashlib.sha1(body).hexdigest()[:20] + '"'  # noqa: S324 - chỉ làm nhãn phiên bản, không dùng cho bảo mật
    headers = {"ETag": etag, "Cache-Control": "public, max-age=300"}
    if request.headers.get("if-none-match") == etag:
        return Response(status_code=304, headers=headers)
    return Response(content=body, media_type="application/json", headers=headers)


# Khai báo /content/manifest TRƯỚC /content/{lang} để không bị bắt nhầm thành tên ngôn ngữ.
@router.get("/content/manifest")
async def manifest(request: Request, session: AsyncSession = Depends(get_session)) -> Response:
    return _etag_response(request, await build_manifest(session))


@router.get("/content/{lang}")
async def bundle(lang: str, request: Request, session: AsyncSession = Depends(get_session)) -> Response:
    if lang not in SUPPORTED_LANGS:
        raise not_found("Ngôn ngữ không được hỗ trợ.")
    payload = await build_bundle(session, lang)
    if payload is None:
        raise not_found("Chưa có nội dung cho ngôn ngữ này.")
    return _etag_response(request, payload)
