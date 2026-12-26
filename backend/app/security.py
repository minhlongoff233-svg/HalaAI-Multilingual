"""Băm mật khẩu (scrypt) và token JWT (HS256)."""
from __future__ import annotations

import base64
import hashlib
import hmac
import os
import re
import time
from typing import Any

import jwt  # PyJWT

SCRYPT_N = 2 ** 14
SCRYPT_R = 8
SCRYPT_P = 1
SCRYPT_DKLEN = 32
_MAXMEM = 128 * 1024 * 1024
MAX_PASSWORD_LEN = 128

EMAIL_RE = re.compile(r"^[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(\.[A-Za-z0-9\-]+)*\.[A-Za-z]{2,}$")


def normalize_email(email: str) -> str:
    return email.strip().lower()


def is_valid_email(email: str) -> bool:
    return len(email) <= 254 and EMAIL_RE.match(email) is not None


def _b64(data: bytes) -> str:
    return base64.b64encode(data).decode("ascii")


def hash_password(password: str, *, n: int = SCRYPT_N, r: int = SCRYPT_R, p: int = SCRYPT_P) -> str:
    """Định dạng: scrypt$n$r$p$salt_b64$hash_b64."""
    salt = os.urandom(16)
    dk = hashlib.scrypt(password.encode("utf-8"), salt=salt, n=n, r=r, p=p, dklen=SCRYPT_DKLEN, maxmem=_MAXMEM)
    return f"scrypt${n}${r}${p}${_b64(salt)}${_b64(dk)}"


def verify_password(password: str, stored: str) -> bool:
    """So sánh thời gian hằng; chuỗi băm hỏng → False (không ném lỗi)."""
    try:
        scheme, n_s, r_s, p_s, salt_b64, hash_b64 = stored.split("$")
        if scheme != "scrypt":
            return False
        n, r, p = int(n_s), int(r_s), int(p_s)
        salt = base64.b64decode(salt_b64)
        expected = base64.b64decode(hash_b64)
        if n < 2 or n > 2 ** 20 or r < 1 or r > 32 or p < 1 or p > 16 or not expected:
            return False
        dk = hashlib.scrypt(password.encode("utf-8"), salt=salt, n=n, r=r, p=p, dklen=len(expected), maxmem=_MAXMEM)
    except (ValueError, TypeError):
        return False
    return hmac.compare_digest(dk, expected)


# Băm giả để thời gian phản hồi khi email không tồn tại gần bằng khi email tồn tại.
DUMMY_HASH = hash_password("dummy-password-for-timing")


class TokenError(Exception):
    """Token không dùng được."""


class TokenExpired(TokenError):
    pass


def create_access_token(secret: str, user_id: int, token_version: int, minutes: int, now: float | None = None) -> tuple[str, int]:
    """Trả (token, expires_in_giây)."""
    issued = int(time.time() if now is None else now)
    expires_in = int(minutes) * 60
    payload = {"sub": str(user_id), "tv": int(token_version), "iat": issued, "exp": issued + expires_in}
    return jwt.encode(payload, secret, algorithm="HS256"), expires_in


def decode_access_token(secret: str, token: str) -> dict[str, Any]:
    try:
        data = jwt.decode(token, secret, algorithms=["HS256"], options={"require": ["exp", "sub"]})
    except jwt.ExpiredSignatureError as e:
        raise TokenExpired("Token đã hết hạn") from e
    except jwt.PyJWTError as e:
        raise TokenError("Token không hợp lệ") from e
    try:
        data["uid"] = int(data["sub"])
        data["tv"] = int(data.get("tv", 0))
    except (ValueError, TypeError) as e:
        raise TokenError("Token không hợp lệ") from e
    return data
