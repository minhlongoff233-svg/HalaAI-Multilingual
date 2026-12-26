"""Mô hình dữ liệu vào của API (pydantic v2). Dữ liệu ra là dict thuần theo docs/API_CONTRACT.md."""
from __future__ import annotations

import uuid
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

Lang = Literal["en", "zh", "ja", "ko", "fr", "de", "es", "it", "ru", "th", "id", "pt", "ar", "hi", "vi"]
Level = Literal["A0", "A1", "A2", "B1", "B2", "C1", "C2"]
Plan = Literal["free", "pro"]

MAX_SYNC_ITEMS = 500


class _In(BaseModel):
    model_config = ConfigDict(extra="ignore")


# --------------------------------------------------------------------------------------------- tài khoản
class RegisterReq(_In):
    email: str = Field(min_length=3, max_length=254)
    password: str = Field(min_length=8, max_length=128)
    display_name: str = Field(default="", max_length=60)

    @field_validator("display_name", mode="before")
    @classmethod
    def _name_none(cls, v: object) -> object:
        return "" if v is None else v


class LoginReq(_In):
    email: str = Field(min_length=1, max_length=254)
    password: str = Field(min_length=1, max_length=128)


class UpdateMeReq(_In):
    display_name: str | None = Field(default=None, max_length=60)


# --------------------------------------------------------------------------------------------- hội thoại
class ChatReq(_In):
    session_id: str | None = None
    source_lang: Lang
    target_lang: Lang
    level: Level = "A1"
    scenario: str = Field(default="free_talk", max_length=120)
    message: str = Field(default="", max_length=1000)
    start: bool = False
    input_mode: Literal["text", "speech"] = "text"
    stt_confidence: float | None = Field(default=None, ge=0.0, le=1.0)
    expected_text: str | None = Field(default=None, max_length=500)
    explain: bool = True

    @field_validator("message", mode="before")
    @classmethod
    def _message_none(cls, v: object) -> object:
        return "" if v is None else v

    @field_validator("scenario", mode="before")
    @classmethod
    def _scenario_none(cls, v: object) -> object:
        return "free_talk" if v is None or (isinstance(v, str) and not v.strip()) else v

    @field_validator("session_id")
    @classmethod
    def _session_uuid(cls, v: str | None) -> str | None:
        if v is None or v == "":
            return None
        try:
            return str(uuid.UUID(v))
        except ValueError as e:
            raise ValueError("session_id phải là UUID") from e

    @model_validator(mode="after")
    def _need_message(self) -> "ChatReq":
        if not self.start and not self.message.strip():
            raise ValueError("message không được để trống")
        return self


class TranslateReq(_In):
    from_lang: Lang
    to_lang: Lang
    texts: list[Annotated[str, Field(min_length=1, max_length=400)]] = Field(min_length=1, max_length=20)


class LessonGenReq(_In):
    source_lang: Lang
    target_lang: Lang
    level: Level
    topic: str = Field(min_length=2, max_length=120)


class TtsReq(_In):
    text: str = Field(min_length=1, max_length=500)
    lang: Lang
    speed: float = Field(default=1.0, ge=0.5, le=1.5)
    voice: str | None = Field(default=None, max_length=64)


# --------------------------------------------------------------------------------------------- đồng bộ
_Uid = Annotated[str, Field(min_length=1, max_length=64)]


class SyncCourse(_In):
    uid: _Uid
    source_lang: Lang
    target_lang: Lang
    level: Level
    created_at: int = Field(default=0, ge=0)
    updated_at: int = Field(default=0, ge=0)
    deleted: bool = False


class SyncProgress(_In):
    course_uid: _Uid
    lesson_id: _Uid
    steps_mask: int = Field(default=0, ge=0, le=65535)
    best_score: int = Field(default=0, ge=0, le=100)
    completed_at: int | None = Field(default=None, ge=0)
    updated_at: int = Field(default=0, ge=0)


class SyncQuiz(_In):
    uid: _Uid
    course_uid: _Uid
    lesson_id: _Uid
    mode: str = Field(default="", max_length=24)
    score: int = Field(default=0, ge=0, le=100000)
    total: int = Field(default=0, ge=0, le=100000)
    duration_sec: int = Field(default=0, ge=0, le=86400)
    created_at: int = Field(default=0, ge=0)


class SyncFavorite(_In):
    course_uid: _Uid
    lang: str = Field(max_length=3)
    entry_key: str = Field(min_length=1, max_length=96)
    word: str = Field(default="", max_length=200)
    created_at: int = Field(default=0, ge=0)
    deleted: bool = False


class SyncAttempt(_In):
    uid: _Uid
    course_uid: _Uid
    target_text: str = Field(default="", max_length=500)
    recognized_text: str = Field(default="", max_length=500)
    score: float = Field(default=0.0, ge=0.0, le=1.0)
    engine: str = Field(default="", max_length=24)
    created_at: int = Field(default=0, ge=0)


class SyncPushReq(_In):
    courses: list[SyncCourse] = Field(default_factory=list, max_length=MAX_SYNC_ITEMS)
    progress: list[SyncProgress] = Field(default_factory=list, max_length=MAX_SYNC_ITEMS)
    quiz_results: list[SyncQuiz] = Field(default_factory=list, max_length=MAX_SYNC_ITEMS)
    favorites: list[SyncFavorite] = Field(default_factory=list, max_length=MAX_SYNC_ITEMS)
    attempts: list[SyncAttempt] = Field(default_factory=list, max_length=MAX_SYNC_ITEMS)


# --------------------------------------------------------------------------------------------- quản trị
class AdminPatchReq(_In):
    plan: Plan | None = None
    is_active: bool | None = None
