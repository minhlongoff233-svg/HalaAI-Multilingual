"""Hạn mức theo ngày/gói và giới hạn tần suất mỗi phút (phần thuần logic, không phụ thuộc DB)."""
from __future__ import annotations

import logging
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Mapping, Protocol

from .config import KINDS, PLANS, Settings

log = logging.getLogger("hala.quota")


def day_key(now: datetime | None = None) -> str:
    """Ngày UTC dạng YYYY-MM-DD – khoá của bộ đếm hạn mức."""
    n = now or datetime.now(timezone.utc)
    if n.tzinfo is None:
        n = n.replace(tzinfo=timezone.utc)
    return n.astimezone(timezone.utc).strftime("%Y-%m-%d")


def limits_for(settings: Settings, plan: str) -> dict[str, int]:
    plan = plan if plan in PLANS else "free"
    q: Mapping[str, int] = settings.quotas[plan]
    return {k: int(q[k]) for k in KINDS}


@dataclass(frozen=True)
class RateDecision:
    allowed: bool
    retry_after: int
    remaining: int


class RateLimiter(Protocol):
    async def hit(self, key: str, limit: int, window: int = 60, now: float | None = None) -> RateDecision: ...


class MemoryRateLimiter:
    """Cửa sổ cố định theo từng khoá, nằm trong bộ nhớ tiến trình (đủ cho 1 instance/dev)."""

    def __init__(self) -> None:
        self._buckets: dict[str, tuple[int, int]] = {}  # key -> (bucket_id, count)
        self._last_gc = 0.0

    async def hit(self, key: str, limit: int, window: int = 60, now: float | None = None) -> RateDecision:
        ts = time.time() if now is None else now
        bucket = int(ts // window)
        cur_bucket, count = self._buckets.get(key, (bucket, 0))
        if cur_bucket != bucket:
            cur_bucket, count = bucket, 0
        count += 1
        self._buckets[key] = (cur_bucket, count)
        if ts - self._last_gc > window and len(self._buckets) > 5000:
            self._gc(bucket)
            self._last_gc = ts
        retry_after = int(window - (ts % window)) or window
        return RateDecision(count <= limit, retry_after, max(0, limit - count))

    def _gc(self, bucket: int) -> None:
        for k in [k for k, (b, _) in self._buckets.items() if b != bucket]:
            self._buckets.pop(k, None)


class RedisRateLimiter:
    """Cửa sổ cố định dùng Redis (dùng chung giữa nhiều worker/instance)."""

    def __init__(self, url: str) -> None:
        self._url = url
        self._client = None

    def _redis(self):  # type: ignore[no-untyped-def]
        if self._client is None:
            import redis.asyncio as aioredis  # nạp muộn: chỉ cần khi có REDIS_URL

            self._client = aioredis.from_url(self._url, decode_responses=True)
        return self._client

    async def hit(self, key: str, limit: int, window: int = 60, now: float | None = None) -> RateDecision:
        ts = time.time() if now is None else now
        bucket = int(ts // window)
        redis_key = f"hala:rl:{key}:{bucket}"
        r = self._redis()
        count = int(await r.incr(redis_key))
        if count == 1:
            await r.expire(redis_key, window + 1)
        retry_after = int(window - (ts % window)) or window
        return RateDecision(count <= limit, retry_after, max(0, limit - count))

    async def aclose(self) -> None:
        if self._client is not None:
            await self._client.aclose()
            self._client = None


class FallbackRateLimiter:
    """Redis lỗi → dùng bộ nhớ (không chặn người dùng chỉ vì Redis chết) và ghi log."""

    def __init__(self, primary: RateLimiter, fallback: RateLimiter) -> None:
        self._primary = primary
        self._fallback = fallback

    async def hit(self, key: str, limit: int, window: int = 60, now: float | None = None) -> RateDecision:
        try:
            return await self._primary.hit(key, limit, window, now)
        except Exception as e:  # noqa: BLE001 - mọi lỗi Redis đều không được làm hỏng request
            log.warning("Redis rate limiter lỗi (%s), chuyển sang bộ nhớ", type(e).__name__)
            return await self._fallback.hit(key, limit, window, now)

    async def aclose(self) -> None:
        closer = getattr(self._primary, "aclose", None)
        if closer is not None:
            await closer()


def build_rate_limiter(settings: Settings) -> RateLimiter:
    mem = MemoryRateLimiter()
    if settings.redis_url:
        return FallbackRateLimiter(RedisRateLimiter(settings.redis_url), mem)
    return mem
