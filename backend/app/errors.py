"""Lỗi API thống nhất: {"error": {"code", "message", "details"?}} – xem docs/API_CONTRACT.md."""
from __future__ import annotations

from typing import Any, Mapping

CAPABILITY_LABELS = {
    "llm": "trò chuyện/biên soạn bằng AI",
    "tts": "giọng đọc (TTS)",
    "stt": "nhận dạng giọng nói (STT)",
    "pronunciation": "chấm phát âm",
}


class ApiError(Exception):
    def __init__(
        self,
        status: int,
        code: str,
        message: str,
        details: Mapping[str, Any] | None = None,
        headers: Mapping[str, str] | None = None,
    ) -> None:
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message
        self.details = dict(details) if details else None
        self.headers = dict(headers) if headers else None

    def body(self) -> dict[str, Any]:
        err: dict[str, Any] = {"code": self.code, "message": self.message}
        if self.details:
            err["details"] = self.details
        return {"error": err}


def bad_request(message: str, code: str = "BAD_REQUEST", details: Mapping[str, Any] | None = None) -> ApiError:
    return ApiError(400, code, message, details)


def unauthorized(message: str = "Cần đăng nhập để thực hiện thao tác này.", code: str = "UNAUTHORIZED") -> ApiError:
    return ApiError(401, code, message, headers={"WWW-Authenticate": "Bearer"})


def forbidden(message: str = "Bạn không có quyền thực hiện thao tác này.", code: str = "FORBIDDEN") -> ApiError:
    return ApiError(403, code, message)


def not_found(message: str = "Không tìm thấy dữ liệu yêu cầu.") -> ApiError:
    return ApiError(404, "NOT_FOUND", message)


def conflict(message: str, code: str) -> ApiError:
    return ApiError(409, code, message)


def too_large(message: str = "Dữ liệu gửi lên quá lớn.") -> ApiError:
    return ApiError(413, "PAYLOAD_TOO_LARGE", message)


def validation_error(fields: list[dict[str, str]]) -> ApiError:
    return ApiError(422, "VALIDATION_ERROR", "Dữ liệu gửi lên không hợp lệ.", {"fields": fields})


def quota_exceeded(kind: str, limit: int, used: int) -> ApiError:
    return ApiError(
        429,
        "QUOTA_EXCEEDED",
        "Bạn đã dùng hết hạn mức hôm nay cho tính năng này. Hạn mức được làm mới lúc 00:00 UTC.",
        {"kind": kind, "limit": limit, "used": used},
    )


def rate_limited(retry_after: int) -> ApiError:
    retry_after = max(1, int(retry_after))
    return ApiError(
        429,
        "RATE_LIMITED",
        "Bạn thao tác quá nhanh. Hãy đợi vài giây rồi thử lại.",
        {"retry_after": retry_after},
        headers={"Retry-After": str(retry_after)},
    )


def provider_error(message: str = "Nhà cung cấp AI đang lỗi hoặc quá tải. Hãy thử lại sau.") -> ApiError:
    return ApiError(502, "AI_PROVIDER_ERROR", message)


def not_configured(capability: str) -> ApiError:
    label = CAPABILITY_LABELS.get(capability, capability)
    return ApiError(
        503,
        "AI_NOT_CONFIGURED",
        f"Máy chủ chưa cấu hình {label}. Quản trị viên cần nhập khoá API trên máy chủ.",
        {"capability": capability},
    )


def fields_from_errors(errors: Any) -> list[dict[str, str]]:
    """Chuyển danh sách lỗi của pydantic/FastAPI thành details.fields (bỏ giá trị đầu vào để không lộ dữ liệu nhạy cảm)."""
    out: list[dict[str, str]] = []
    for e in list(errors)[:20]:
        loc = [str(x) for x in e.get("loc", ()) if x not in ("body", "query", "form", "path", "header")]
        msg = str(e.get("msg", "Giá trị không hợp lệ")).removeprefix("Value error, ")
        out.append({"field": ".".join(loc) or "body", "message": msg})
    return out
