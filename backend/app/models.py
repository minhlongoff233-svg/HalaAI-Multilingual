"""Mô hình dữ liệu (SQLAlchemy 2.0). Phải khớp db/schema.sql – kiểm bằng tools/check_schema_sync.py."""
from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any

from sqlalchemy import (
    JSON,
    BigInteger,
    Boolean,
    DateTime,
    Float,
    ForeignKey,
    ForeignKeyConstraint,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
    Uuid,
    func,
    text,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column

from .utils import utcnow

BigIntPk = BigInteger().with_variant(Integer(), "sqlite")  # SQLite chỉ tự tăng với INTEGER PRIMARY KEY
Json = JSON().with_variant(JSONB(), "postgresql")


class Base(DeclarativeBase):
    pass


def _ts() -> Any:
    return mapped_column(DateTime(timezone=True), default=utcnow, server_default=func.now())


class User(Base):
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(BigIntPk, primary_key=True, autoincrement=True)
    email: Mapped[str] = mapped_column(String(254), unique=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    display_name: Mapped[str] = mapped_column(String(60), default="", server_default="")
    plan: Mapped[str] = mapped_column(String(16), default="free", server_default="free")
    is_admin: Mapped[bool] = mapped_column(Boolean, default=False, server_default=text("false"))
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, server_default=text("true"))
    token_version: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    created_at: Mapped[datetime] = _ts()
    last_login_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)


class Language(Base):
    __tablename__ = "languages"

    code: Mapped[str] = mapped_column(String(3), primary_key=True)
    name_en: Mapped[str] = mapped_column(String(64))
    native_name: Mapped[str] = mapped_column(String(64))
    content_version: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    updated_at: Mapped[datetime] = _ts()


class Lesson(Base):
    __tablename__ = "lessons"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    lang: Mapped[str] = mapped_column(String(3), ForeignKey("languages.code", ondelete="CASCADE"))
    level: Mapped[str] = mapped_column(String(2))
    sort_order: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    topic: Mapped[str] = mapped_column(String(64), default="", server_default="")
    title: Mapped[str] = mapped_column(String(200))
    data: Mapped[dict[str, Any]] = mapped_column(Json)
    content_version: Mapped[int] = mapped_column(Integer, default=1, server_default=text("1"))
    updated_at: Mapped[datetime] = _ts()

    __table_args__ = (Index("ix_lessons_lang_level_order", "lang", "level", "sort_order"),)


class Course(Base):
    """Khoá học của người dùng: (ngôn ngữ nguồn → đích, cấp độ). `uid` do ứng dụng Android sinh."""

    __tablename__ = "courses"

    id: Mapped[int] = mapped_column(BigIntPk, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(BigInteger, ForeignKey("users.id", ondelete="CASCADE"))
    uid: Mapped[str] = mapped_column(String(64))
    source_lang: Mapped[str] = mapped_column(String(3))
    target_lang: Mapped[str] = mapped_column(String(3))
    level: Mapped[str] = mapped_column(String(2))
    created_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))
    updated_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))
    deleted: Mapped[bool] = mapped_column(Boolean, default=False, server_default=text("false"))
    server_updated_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))

    __table_args__ = (
        UniqueConstraint("user_id", "uid", name="uq_courses_user_uid"),
        Index("ix_courses_user_sync", "user_id", "server_updated_ms"),
    )


class LessonProgress(Base):
    __tablename__ = "lesson_progress"

    id: Mapped[int] = mapped_column(BigIntPk, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(BigInteger)
    course_uid: Mapped[str] = mapped_column(String(64))
    lesson_id: Mapped[str] = mapped_column(String(64))
    steps_mask: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    best_score: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    completed_ms: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    updated_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))
    server_updated_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))

    __table_args__ = (
        UniqueConstraint("user_id", "course_uid", "lesson_id", name="uq_progress_key"),
        ForeignKeyConstraint(["user_id", "course_uid"], ["courses.user_id", "courses.uid"], ondelete="CASCADE", name="fk_progress_course"),
        Index("ix_progress_user_sync", "user_id", "server_updated_ms"),
    )


class QuizResult(Base):
    __tablename__ = "quiz_results"

    id: Mapped[int] = mapped_column(BigIntPk, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(BigInteger)
    uid: Mapped[str] = mapped_column(String(64))
    course_uid: Mapped[str] = mapped_column(String(64))
    lesson_id: Mapped[str] = mapped_column(String(64))
    mode: Mapped[str] = mapped_column(String(24), default="", server_default="")
    score: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    total: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    duration_sec: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
    created_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))
    server_updated_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))

    __table_args__ = (
        UniqueConstraint("user_id", "uid", name="uq_quiz_user_uid"),
        ForeignKeyConstraint(["user_id", "course_uid"], ["courses.user_id", "courses.uid"], ondelete="CASCADE", name="fk_quiz_course"),
        Index("ix_quiz_user_sync", "user_id", "server_updated_ms"),
    )


class Favorite(Base):
    __tablename__ = "favorites"

    id: Mapped[int] = mapped_column(BigIntPk, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(BigInteger)
    course_uid: Mapped[str] = mapped_column(String(64))
    lang: Mapped[str] = mapped_column(String(3))
    entry_key: Mapped[str] = mapped_column(String(96))
    word: Mapped[str] = mapped_column(String(200), default="", server_default="")
    created_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))
    deleted: Mapped[bool] = mapped_column(Boolean, default=False, server_default=text("false"))
    server_updated_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))

    __table_args__ = (
        UniqueConstraint("user_id", "course_uid", "entry_key", name="uq_favorite_key"),
        ForeignKeyConstraint(["user_id", "course_uid"], ["courses.user_id", "courses.uid"], ondelete="CASCADE", name="fk_favorite_course"),
        Index("ix_favorite_user_sync", "user_id", "server_updated_ms"),
    )


class PracticeAttempt(Base):
    __tablename__ = "practice_attempts"

    id: Mapped[int] = mapped_column(BigIntPk, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(BigInteger)
    uid: Mapped[str] = mapped_column(String(64))
    course_uid: Mapped[str] = mapped_column(String(64))
    target_text: Mapped[str] = mapped_column(String(500), default="", server_default="")
    recognized_text: Mapped[str] = mapped_column(String(500), default="", server_default="")
    score: Mapped[float] = mapped_column(Float, default=0.0, server_default=text("0"))
    engine: Mapped[str] = mapped_column(String(24), default="", server_default="")
    created_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))
    server_updated_ms: Mapped[int] = mapped_column(BigInteger, default=0, server_default=text("0"))

    __table_args__ = (
        UniqueConstraint("user_id", "uid", name="uq_attempt_user_uid"),
        ForeignKeyConstraint(["user_id", "course_uid"], ["courses.user_id", "courses.uid"], ondelete="CASCADE", name="fk_attempt_course"),
        Index("ix_attempt_user_sync", "user_id", "server_updated_ms"),
    )


class ChatSession(Base):
    __tablename__ = "chat_sessions"

    id: Mapped[str] = mapped_column(Uuid(as_uuid=False), primary_key=True, default=lambda: str(uuid.uuid4()))
    user_id: Mapped[int] = mapped_column(BigInteger, ForeignKey("users.id", ondelete="CASCADE"))
    title: Mapped[str] = mapped_column(String(80), default="", server_default="")
    source_lang: Mapped[str] = mapped_column(String(3))
    target_lang: Mapped[str] = mapped_column(String(3))
    level: Mapped[str] = mapped_column(String(2))
    scenario: Mapped[str] = mapped_column(String(120), default="free_talk", server_default="free_talk")
    created_at: Mapped[datetime] = _ts()
    updated_at: Mapped[datetime] = _ts()

    __table_args__ = (Index("ix_chat_sessions_user_updated", "user_id", "updated_at"),)


class ChatMessage(Base):
    __tablename__ = "chat_messages"

    id: Mapped[int] = mapped_column(BigIntPk, primary_key=True, autoincrement=True)
    session_id: Mapped[str] = mapped_column(Uuid(as_uuid=False), ForeignKey("chat_sessions.id", ondelete="CASCADE"))
    role: Mapped[str] = mapped_column(String(10))
    text: Mapped[str] = mapped_column(Text)
    meta: Mapped[dict[str, Any] | None] = mapped_column(Json, nullable=True)
    created_at: Mapped[datetime] = _ts()

    __table_args__ = (Index("ix_chat_messages_session", "session_id", "id"),)


class UsageCounter(Base):
    """Bộ đếm hạn mức theo (người dùng, ngày UTC, loại)."""

    __tablename__ = "usage_counters"

    user_id: Mapped[int] = mapped_column(BigInteger, ForeignKey("users.id", ondelete="CASCADE"), primary_key=True, autoincrement=False)
    day: Mapped[str] = mapped_column(String(10), primary_key=True)
    kind: Mapped[str] = mapped_column(String(16), primary_key=True)
    used: Mapped[int] = mapped_column(Integer, default=0, server_default=text("0"))
