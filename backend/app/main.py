"""Ứng dụng FastAPI của HALA AI: nối cấu hình, CSDL, nhà cung cấp AI, middleware, bộ xử lý lỗi và các router."""
from __future__ import annotations

import logging
from contextlib import asynccontextmanager
from typing import Any, AsyncIterator

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException
from starlette.middleware.cors import CORSMiddleware

from .ai.registry import Providers, build_providers
from .config import APP_VERSION, Settings, get_settings
from .content_store import seed_content
from .db import create_all, make_engine, make_sessionmaker
from .errors import ApiError, fields_from_errors, validation_error
from .middleware import BodyLimitMiddleware, SecurityHeadersMiddleware
from .quota import build_rate_limiter
from .routers import admin, ai_tools, auth, chat, content, sync, system
from .ttscache import TtsCache

log = logging.getLogger("hala.app")

DEFAULT_BODY_LIMIT = 2 * 1024 * 1024
SYNC_BODY_LIMIT = 8 * 1024 * 1024

_HTTP_ERRORS: dict[int, tuple[str, str]] = {
    400: ("BAD_REQUEST", "Yêu cầu không hợp lệ."),
    401: ("UNAUTHORIZED", "Cần đăng nhập để thực hiện thao tác này."),
    403: ("FORBIDDEN", "Bạn không có quyền thực hiện thao tác này."),
    404: ("NOT_FOUND", "Không tìm thấy dữ liệu yêu cầu."),
    405: ("METHOD_NOT_ALLOWED", "Phương thức HTTP không được hỗ trợ cho đường dẫn này."),
    413: ("PAYLOAD_TOO_LARGE", "Dữ liệu gửi lên quá lớn."),
}


def _error_response(status: int, code: str, message: str, headers: dict[str, str] | None = None) -> JSONResponse:
    return JSONResponse({"error": {"code": code, "message": message}}, status_code=status, headers=headers)


async def _api_error_handler(_: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, ApiError)
    return JSONResponse(exc.body(), status_code=exc.status, headers=exc.headers)


async def _validation_handler(_: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, RequestValidationError)
    err = validation_error(fields_from_errors(exc.errors()))
    return JSONResponse(err.body(), status_code=err.status)


async def _http_handler(_: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, StarletteHTTPException)
    code, message = _HTTP_ERRORS.get(exc.status_code, ("HTTP_ERROR", "Yêu cầu không thực hiện được."))
    return _error_response(exc.status_code, code, message, dict(exc.headers) if exc.headers else None)


async def _unhandled_handler(request: Request, exc: Exception) -> JSONResponse:
    log.error("Lỗi không xử lý ở %s %s", request.method, request.url.path, exc_info=exc)
    return _error_response(500, "INTERNAL_ERROR", "Máy chủ gặp lỗi. Hãy thử lại sau.")


async def startup(app: FastAPI) -> None:
    """Chuẩn bị CSDL và nạp nội dung bài học. Tách riêng khỏi lifespan để kiểm thử gọi trực tiếp."""
    s: Settings = app.state.settings
    if s.auto_create_tables:
        await create_all(app.state.engine)
    seeded = await seed_content(app.state.sessionmaker, s.content_dir)
    if seeded:
        log.info("Đã nạp nội dung: %s", ", ".join(f"{lang}={n}" for lang, n in sorted(seeded.items())))
    for capability, info in app.state.providers.info().items():
        if info["configured"]:
            log.info("AI %s: đã cấu hình (%s)", capability, info["provider"])
        else:
            log.warning("AI %s: CHƯA cấu hình – endpoint liên quan sẽ trả 503 AI_NOT_CONFIGURED", capability)


async def shutdown(app: FastAPI) -> None:
    await app.state.providers.aclose()
    closer = getattr(app.state.rate_limiter, "aclose", None)
    if closer is not None:
        await closer()
    await app.state.engine.dispose()


def create_app(settings: Settings | None = None, providers: Providers | None = None) -> FastAPI:
    s = settings if settings is not None else get_settings()
    s.ensure_safe()  # production mà cấu hình nguy hiểm (JWT_SECRET mặc định, CORS '*') → dừng ngay, không phục vụ
    if not s.is_production:
        for problem in s.problems():
            log.warning("Cấu hình: %s", problem)

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        await startup(app)
        try:
            yield
        finally:
            await shutdown(app)

    prod = s.is_production
    app = FastAPI(
        title="HALA AI API",
        version=APP_VERSION,
        description="Máy chủ cho ứng dụng học ngoại ngữ HALA AI: tài khoản, hội thoại AI, TTS/STT, chấm phát âm, nội dung bài học, đồng bộ.",
        lifespan=lifespan,
        docs_url=None if prod else "/docs",
        redoc_url=None,
        openapi_url=None if prod else "/openapi.json",
    )
    app.state.settings = s
    app.state.providers = providers if providers is not None else build_providers(s)
    app.state.engine = make_engine(s)
    app.state.sessionmaker = make_sessionmaker(app.state.engine)
    app.state.rate_limiter = build_rate_limiter(s)
    app.state.tts_cache = TtsCache(s.tts_cache_items)

    # Thứ tự: add_middleware sau cùng nằm ngoài cùng → SecurityHeaders ⊃ CORS ⊃ BodyLimit ⊃ ứng dụng.
    audio_limit = s.max_audio_bytes + 64 * 1024
    app.add_middleware(
        BodyLimitMiddleware,
        default_limit=DEFAULT_BODY_LIMIT,
        per_path={"/v1/stt": audio_limit, "/v1/pronunciation": audio_limit, "/v1/sync/push": SYNC_BODY_LIMIT},
    )
    if s.cors_origins:
        app.add_middleware(
            CORSMiddleware,
            allow_origins=list(s.cors_origins),
            allow_methods=["GET", "POST", "PATCH", "DELETE", "OPTIONS"],
            allow_headers=["Authorization", "Content-Type", "If-None-Match"],
            expose_headers=["X-Quota-Used", "X-Quota-Limit", "X-Voice", "X-Provider", "ETag", "Retry-After"],
            max_age=600,
        )
    app.add_middleware(SecurityHeadersMiddleware)

    app.add_exception_handler(ApiError, _api_error_handler)
    app.add_exception_handler(RequestValidationError, _validation_handler)
    app.add_exception_handler(StarletteHTTPException, _http_handler)
    app.add_exception_handler(Exception, _unhandled_handler)

    for module in (system, auth, chat, ai_tools, content, sync, admin):
        app.include_router(module.router)
    return app


def describe(app: FastAPI) -> dict[str, Any]:
    """Tóm tắt nhanh để chẩn đoán (không chứa bí mật)."""
    s: Settings = app.state.settings
    return {"env": s.app_env, "version": APP_VERSION, "ai": app.state.providers.info(), "registration_open": s.registration_open}
