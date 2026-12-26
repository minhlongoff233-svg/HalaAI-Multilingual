"""Tiện ích nhỏ dùng chung."""
from __future__ import annotations

import time
from datetime import datetime, timezone
from typing import Any


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def now_ms() -> int:
    return int(time.time() * 1000)


def iso_z(dt: datetime) -> str:
    """ISO-8601 UTC dạng 2026-12-13T08:00:00Z (datetime ngây thơ từ SQLite được coi là UTC)."""
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def iso_z_opt(dt: datetime | None) -> str | None:
    return None if dt is None else iso_z(dt)


def client_ip(request: Any, trust_proxy_headers: bool) -> str:
    """IP client để giới hạn tần suất đăng nhập.

    Chỉ tin X-Forwarded-For khi chạy sau proxy tin cậy, và chỉ lấy phần tử CUỐI: đó là địa chỉ do proxy gần nhất
    (đáng tin) ghi thêm vào. Các phần tử đứng trước có thể do chính client tự gửi để giả mạo IP và né giới hạn
    (ví dụ nginx với `$proxy_add_x_forwarded_for` chỉ nối thêm, không xoá giá trị client gửi).
    """
    if trust_proxy_headers:
        xff = request.headers.get("x-forwarded-for")
        if xff:
            last = xff.split(",")[-1].strip()[:64]
            if last:
                return last
    client = getattr(request, "client", None)
    return client.host if client else "unknown"
