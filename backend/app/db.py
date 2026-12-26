"""Kết nối CSDL bất đồng bộ (PostgreSQL qua asyncpg; SQLite qua aiosqlite chỉ dùng cho kiểm thử)."""
from __future__ import annotations

from typing import Any

from sqlalchemy import event
from sqlalchemy.ext.asyncio import AsyncEngine, AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import StaticPool

from .config import Settings
from .models import Base


def make_engine(settings: Settings) -> AsyncEngine:
    url = settings.database_url
    kwargs: dict[str, Any] = {}
    if url.startswith("sqlite"):
        if url.endswith("://") or ":memory:" in url:
            # CSDL trong bộ nhớ chỉ tồn tại trong một kết nối → mọi phiên dùng chung một kết nối.
            kwargs["poolclass"] = StaticPool
            kwargs["connect_args"] = {"check_same_thread": False}
    else:
        kwargs["pool_pre_ping"] = True
        kwargs["pool_recycle"] = 1800
    engine = create_async_engine(url, **kwargs)
    if url.startswith("sqlite"):

        @event.listens_for(engine.sync_engine, "connect")
        def _enable_fk(dbapi_connection: Any, _record: Any) -> None:  # SQLite mặc định không ép khoá ngoại
            cur = dbapi_connection.cursor()
            cur.execute("PRAGMA foreign_keys=ON")
            cur.close()

    return engine


def make_sessionmaker(engine: AsyncEngine) -> async_sessionmaker[AsyncSession]:
    # expire_on_commit=False: đối tượng vẫn đọc được sau commit mà không phải nạp lại (không có lazy-load bất đồng bộ).
    return async_sessionmaker(engine, expire_on_commit=False)


async def create_all(engine: AsyncEngine) -> None:
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
