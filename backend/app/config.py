"""Cấu hình máy chủ – đọc hoàn toàn từ biến môi trường (không cần pydantic-settings).

Khoá API (OpenAI, Anthropic, Azure Speech…) CHỈ nằm ở đây, trên máy chủ. Ứng dụng Android không bao giờ nhận khoá.
"""
from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from functools import lru_cache
from pathlib import Path
from typing import Mapping

APP_VERSION = "1.0.0"
DEFAULT_JWT_SECRET = "change-me-in-production"

SUPPORTED_LANGS: tuple[str, ...] = (
    "en", "zh", "ja", "ko", "fr", "de", "es", "it", "ru", "th", "id", "pt", "ar", "hi", "vi",
)
LEVELS: tuple[str, ...] = ("A0", "A1", "A2", "B1", "B2", "C1", "C2")
PLANS: tuple[str, ...] = ("free", "pro")

DEFAULT_QUOTAS: dict[str, dict[str, int]] = {
    "free": {"chat": 40, "tts": 200, "stt": 100, "assess": 60, "lesson_gen": 5, "translate": 100},
    "pro": {"chat": 400, "tts": 2000, "stt": 1000, "assess": 600, "lesson_gen": 50, "translate": 1000},
}
KINDS: tuple[str, ...] = tuple(DEFAULT_QUOTAS["free"].keys())

_TRUE = {"1", "true", "yes", "on", "y"}


def _flag(value: str | None, default: bool) -> bool:
    if value is None or value.strip() == "":
        return default
    return value.strip().lower() in _TRUE


def _int(value: str | None, default: int, lo: int | None = None, hi: int | None = None) -> int:
    try:
        n = int(str(value).strip()) if value is not None and str(value).strip() != "" else default
    except ValueError:
        n = default
    if lo is not None:
        n = max(lo, n)
    if hi is not None:
        n = min(hi, n)
    return n


def _float(value: str | None, default: float, lo: float | None = None, hi: float | None = None) -> float:
    try:
        n = float(str(value).strip()) if value is not None and str(value).strip() != "" else default
    except ValueError:
        n = default
    if lo is not None:
        n = max(lo, n)
    if hi is not None:
        n = min(hi, n)
    return n


def _csv(value: str | None) -> tuple[str, ...]:
    if not value:
        return ()
    return tuple(p.strip() for p in value.split(",") if p.strip())


def normalize_database_url(url: str) -> str:
    """Chấp nhận URL kiểu Heroku/Render (postgres://, postgresql://) và sqlite:/// rồi đổi sang driver async."""
    url = url.strip()
    if url.startswith("postgres://"):
        return "postgresql+asyncpg://" + url[len("postgres://"):]
    if url.startswith("postgresql://"):
        return "postgresql+asyncpg://" + url[len("postgresql://"):]
    if url.startswith("sqlite:///"):
        return "sqlite+aiosqlite:///" + url[len("sqlite:///"):]
    return url


def _voices(value: str | None) -> dict[str, str]:
    """AZURE_TTS_VOICES: JSON {"en": "en-US-AriaNeural", …} để đổi giọng đọc mặc định theo ngôn ngữ."""
    if not value or not value.strip():
        return {}
    try:
        data = json.loads(value)
    except ValueError:
        return {}
    if not isinstance(data, dict):
        return {}
    return {str(k): str(v) for k, v in data.items() if str(k) in SUPPORTED_LANGS and isinstance(v, str) and v.strip()}


def _quotas(env: Mapping[str, str]) -> dict[str, dict[str, int]]:
    out: dict[str, dict[str, int]] = {}
    for plan, base in DEFAULT_QUOTAS.items():
        out[plan] = {}
        for kind, default in base.items():
            out[plan][kind] = _int(env.get(f"QUOTA_{plan.upper()}_{kind.upper()}"), default, lo=0)
    return out


@dataclass(frozen=True)
class Settings:
    app_env: str = "development"
    database_url: str = "postgresql+asyncpg://hala:hala@localhost:5432/hala"
    jwt_secret: str = field(default=DEFAULT_JWT_SECRET, repr=False)
    access_token_minutes: int = 7 * 24 * 60
    registration_open: bool = True
    cors_origins: tuple[str, ...] = ()
    redis_url: str = ""
    rate_limit_per_minute: int = 30
    auth_rate_limit_per_minute: int = 10
    auto_create_tables: bool = True
    admin_emails: tuple[str, ...] = ()
    content_dir: str = ""
    max_audio_bytes: int = 10 * 1024 * 1024
    llm_timeout_s: float = 60.0
    speech_timeout_s: float = 30.0
    tts_cache_items: int = 256
    trust_proxy_headers: bool = False

    # LLM
    llm_provider: str = ""
    openai_api_key: str = field(default="", repr=False)
    openai_base_url: str = "https://api.openai.com/v1"
    openai_model: str = "gpt-4o-mini"
    openai_json_mode: bool = True
    openai_tts_model: str = "gpt-4o-mini-tts"
    openai_tts_voice: str = "nova"
    openai_stt_model: str = "whisper-1"
    anthropic_api_key: str = field(default="", repr=False)
    anthropic_base_url: str = "https://api.anthropic.com"
    anthropic_model: str = "claude-haiku-5-5"

    # Giọng nói
    tts_provider: str = ""
    stt_provider: str = ""
    pronunciation_provider: str = ""
    azure_speech_key: str = field(default="", repr=False)
    azure_speech_region: str = ""
    azure_tts_voices: Mapping[str, str] = field(default_factory=dict)

    quotas: Mapping[str, Mapping[str, int]] = field(default_factory=lambda: {p: dict(q) for p, q in DEFAULT_QUOTAS.items()})

    @property
    def is_production(self) -> bool:
        return self.app_env.strip().lower() in {"production", "prod"}

    def problems(self) -> list[str]:
        """Danh sách cấu hình nguy hiểm/sai. Ở production, ensure_safe() sẽ chặn khởi động nếu còn lỗi."""
        out: list[str] = []
        if self.jwt_secret == DEFAULT_JWT_SECRET or len(self.jwt_secret) < 32:
            out.append("JWT_SECRET phải là chuỗi ngẫu nhiên ≥ 32 ký tự (đang dùng giá trị mặc định/quá ngắn).")
        if self.is_production and "*" in self.cors_origins:
            out.append("CORS_ORIGINS không được là '*' ở production.")
        return out

    def ensure_safe(self) -> None:
        if self.is_production:
            problems = self.problems()
            if problems:
                raise RuntimeError("Cấu hình không an toàn cho production: " + " ".join(problems))

    @classmethod
    def from_env(cls, env: Mapping[str, str] | None = None) -> "Settings":
        e: Mapping[str, str] = os.environ if env is None else env
        content_dir = e.get("CONTENT_DIR", "").strip() or str(Path(__file__).resolve().parent.parent / "content")
        return cls(
            app_env=e.get("APP_ENV", "development").strip() or "development",
            database_url=normalize_database_url(e.get("DATABASE_URL", "") or cls.database_url),
            jwt_secret=e.get("JWT_SECRET", "") or DEFAULT_JWT_SECRET,
            access_token_minutes=_int(e.get("ACCESS_TOKEN_MINUTES"), 7 * 24 * 60, lo=5, hi=60 * 24 * 90),
            registration_open=_flag(e.get("REGISTRATION_OPEN"), True),
            cors_origins=_csv(e.get("CORS_ORIGINS")),
            redis_url=e.get("REDIS_URL", "").strip(),
            rate_limit_per_minute=_int(e.get("RATE_LIMIT_PER_MINUTE"), 30, lo=1),
            auth_rate_limit_per_minute=_int(e.get("AUTH_RATE_LIMIT_PER_MINUTE"), 10, lo=1),
            auto_create_tables=_flag(e.get("AUTO_CREATE_TABLES"), True),
            admin_emails=tuple(x.lower() for x in _csv(e.get("ADMIN_EMAILS"))),
            content_dir=content_dir,
            max_audio_bytes=_int(e.get("MAX_AUDIO_BYTES"), 10 * 1024 * 1024, lo=1024),
            llm_timeout_s=_float(e.get("LLM_TIMEOUT_S"), 60.0, lo=5.0, hi=300.0),
            speech_timeout_s=_float(e.get("SPEECH_TIMEOUT_S"), 30.0, lo=5.0, hi=120.0),
            tts_cache_items=_int(e.get("TTS_CACHE_ITEMS"), 256, lo=0),
            trust_proxy_headers=_flag(e.get("TRUST_PROXY_HEADERS"), False),
            llm_provider=e.get("LLM_PROVIDER", "").strip().lower(),
            openai_api_key=e.get("OPENAI_API_KEY", "").strip(),
            openai_base_url=(e.get("OPENAI_BASE_URL", "").strip() or "https://api.openai.com/v1").rstrip("/"),
            openai_model=e.get("OPENAI_MODEL", "").strip() or "gpt-4o-mini",
            openai_json_mode=_flag(e.get("OPENAI_JSON_MODE"), True),
            openai_tts_model=e.get("OPENAI_TTS_MODEL", "").strip() or "gpt-4o-mini-tts",
            openai_tts_voice=e.get("OPENAI_TTS_VOICE", "").strip() or "nova",
            openai_stt_model=e.get("OPENAI_STT_MODEL", "").strip() or "whisper-1",
            anthropic_api_key=e.get("ANTHROPIC_API_KEY", "").strip(),
            anthropic_base_url=(e.get("ANTHROPIC_BASE_URL", "").strip() or "https://api.anthropic.com").rstrip("/"),
            anthropic_model=e.get("ANTHROPIC_MODEL", "").strip() or "claude-haiku-5-5",
            tts_provider=e.get("TTS_PROVIDER", "").strip().lower(),
            stt_provider=e.get("STT_PROVIDER", "").strip().lower(),
            pronunciation_provider=e.get("PRONUNCIATION_PROVIDER", "").strip().lower(),
            azure_speech_key=e.get("AZURE_SPEECH_KEY", "").strip(),
            azure_speech_region=e.get("AZURE_SPEECH_REGION", "").strip().lower(),
            azure_tts_voices=_voices(e.get("AZURE_TTS_VOICES")),
            quotas=_quotas(e),
        )


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings.from_env()
