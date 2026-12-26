"""Hạn mức theo ngày: giữ chỗ nguyên tử (1 câu lệnh SQL) trước khi gọi nhà cung cấp AI, hoàn lại nếu nhà cung cấp lỗi."""
from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Callable

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from .config import KINDS, Settings
from .errors import quota_exceeded
from .models import UsageCounter, User
from .quota import day_key, limits_for


@dataclass(frozen=True)
class Reservation:
    user_id: int
    day: str
    kind: str
    used: int
    limit: int

    def headers(self) -> dict[str, str]:
        return {"X-Quota-Used": str(self.used), "X-Quota-Limit": str(self.limit)}

    def usage(self) -> dict[str, Any]:
        return {"kind": self.kind, "used": self.used, "limit": self.limit}


def dialect_insert(session: AsyncSession) -> Callable[..., Any]:
    """INSERT … ON CONFLICT của đúng phương ngữ (PostgreSQL chạy thật; SQLite cho kiểm thử)."""
    name = session.get_bind().dialect.name
    if name == "postgresql":
        from sqlalchemy.dialects.postgresql import insert as pg_insert

        return pg_insert
    if name == "sqlite":
        from sqlalchemy.dialects.sqlite import insert as sqlite_insert

        return sqlite_insert
    raise RuntimeError(f"CSDL '{name}' chưa được hỗ trợ cho bộ đếm hạn mức")


class UsageService:
    def __init__(self, session: AsyncSession, settings: Settings) -> None:
        self.session = session
        self.settings = settings

    async def reserve(self, user: User, kind: str) -> Reservation:
        """Tăng bộ đếm thêm 1 nếu còn hạn mức, ngược lại ném 429 QUOTA_EXCEEDED. An toàn khi nhiều request song song."""
        limit = limits_for(self.settings, user.plan)[kind]
        day = day_key()
        if limit <= 0:
            raise quota_exceeded(kind, limit, 0)
        insert = dialect_insert(self.session)
        stmt = (
            insert(UsageCounter)
            .values(user_id=user.id, day=day, kind=kind, used=1)
            .on_conflict_do_update(
                index_elements=[UsageCounter.user_id, UsageCounter.day, UsageCounter.kind],
                set_={"used": UsageCounter.used + 1},
                where=UsageCounter.used < limit,
            )
            .returning(UsageCounter.used)
        )
        row = (await self.session.execute(stmt)).first()
        await self.session.commit()
        if row is None:  # điều kiện WHERE không thoả → đã đủ hạn mức
            used = await self.session.scalar(
                select(UsageCounter.used).where(UsageCounter.user_id == user.id, UsageCounter.day == day, UsageCounter.kind == kind)
            )
            raise quota_exceeded(kind, limit, int(used or limit))
        return Reservation(user.id, day, kind, int(row[0]), limit)

    async def refund(self, r: Reservation) -> None:
        """Hoàn lại lượt đã giữ (nhà cung cấp lỗi) để lỗi phía máy chủ không làm mất hạn mức của người dùng."""
        await self.session.execute(
            update(UsageCounter)
            .where(UsageCounter.user_id == r.user_id, UsageCounter.day == r.day, UsageCounter.kind == r.kind, UsageCounter.used > 0)
            .values(used=UsageCounter.used - 1)
        )
        await self.session.commit()

    async def snapshot(self, user: User) -> dict[str, dict[str, int]]:
        day = day_key()
        rows = (
            await self.session.execute(select(UsageCounter.kind, UsageCounter.used).where(UsageCounter.user_id == user.id, UsageCounter.day == day))
        ).all()
        used = {k: int(u) for k, u in rows}
        limits = limits_for(self.settings, user.plan)
        return {k: {"used": used.get(k, 0), "limit": limits[k]} for k in KINDS}
