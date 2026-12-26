"""Cấu hình, bảo mật, hạn mức, bộ đệm TTS."""
import time
from datetime import datetime, timezone

import pytest

from app import security
from app.ai.base import AudioResult
from app.config import DEFAULT_QUOTAS, Settings, normalize_database_url
from app.quota import MemoryRateLimiter, day_key, limits_for
from app.ttscache import TtsCache

pytestmark = pytest.mark.anyio


# ------------------------------------------------------------------------------------------------ config
def test_default_settings_have_unsafe_secret():
    s = Settings.from_env({})
    assert s.problems()
    s.ensure_safe()  # môi trường dev: không chặn


def test_production_refuses_default_secret():
    s = Settings.from_env({"APP_ENV": "production"})
    with pytest.raises(RuntimeError):
        s.ensure_safe()
    ok = Settings.from_env({"APP_ENV": "production", "JWT_SECRET": "x" * 40, "CORS_ORIGINS": "https://a.example"})
    ok.ensure_safe()


def test_database_url_normalization():
    assert normalize_database_url("postgres://u:p@h/db") == "postgresql+asyncpg://u:p@h/db"
    assert normalize_database_url("postgresql://u:p@h/db") == "postgresql+asyncpg://u:p@h/db"
    assert normalize_database_url("sqlite:///x.db") == "sqlite+aiosqlite:///x.db"
    assert normalize_database_url("postgresql+asyncpg://u@h/db") == "postgresql+asyncpg://u@h/db"


def test_quota_env_override_and_bad_values():
    s = Settings.from_env({"QUOTA_FREE_CHAT": "5", "QUOTA_PRO_TTS": "abc", "QUOTA_FREE_STT": "-3"})
    assert s.quotas["free"]["chat"] == 5
    assert s.quotas["pro"]["tts"] == DEFAULT_QUOTAS["pro"]["tts"]  # giá trị sai → mặc định
    assert s.quotas["free"]["stt"] == 0  # không âm


def test_secrets_not_in_repr():
    s = Settings.from_env({"OPENAI_API_KEY": "sk-very-secret", "ANTHROPIC_API_KEY": "ak-very-secret", "AZURE_SPEECH_KEY": "az-secret", "JWT_SECRET": "j" * 40})
    text = repr(s)
    for secret in ("sk-very-secret", "ak-very-secret", "az-secret", "j" * 40):
        assert secret not in text


def test_azure_voice_override_only_known_languages():
    s = Settings.from_env({"AZURE_TTS_VOICES": '{"en": "en-US-AriaNeural", "xx": "foo", "vi": 3}'})
    assert dict(s.azure_tts_voices) == {"en": "en-US-AriaNeural"}


# ------------------------------------------------------------------------------------------------ security
def test_password_hash_roundtrip():
    h = security.hash_password("matkhau-12345")
    assert h.startswith("scrypt$16384$8$1$")
    assert security.verify_password("matkhau-12345", h)
    assert not security.verify_password("sai-mat-khau", h)
    assert security.hash_password("matkhau-12345") != h  # muối ngẫu nhiên


def test_verify_password_malformed_is_false():
    for bad in ("", "garbage", "bcrypt$1$2$3$4$5", "scrypt$x$8$1$AAAA$AAAA", "scrypt$1073741824$8$1$AAAA$AAAA"):
        assert security.verify_password("a", bad) is False


def test_email_validation():
    assert security.is_valid_email("lan.nguyen+hala@example.com")
    for bad in ("", "a@b", "a b@c.com", "@c.com", "a@@c.com"):
        assert not security.is_valid_email(bad)
    assert security.normalize_email("  Lan@Example.COM ") == "lan@example.com"


def test_jwt_roundtrip_and_failures():
    secret = "s" * 40
    token, expires_in = security.create_access_token(secret, 7, 3, 60)
    assert expires_in == 3600
    data = security.decode_access_token(secret, token)
    assert data["uid"] == 7 and data["tv"] == 3
    with pytest.raises(security.TokenError):
        security.decode_access_token("khac" * 10, token)
    with pytest.raises(security.TokenError):
        security.decode_access_token(secret, token + "x")
    old, _ = security.create_access_token(secret, 7, 3, 60, now=time.time() - 7200)
    with pytest.raises(security.TokenExpired):
        security.decode_access_token(secret, old)


# ------------------------------------------------------------------------------------------------ quota
def test_day_key_is_utc():
    assert day_key(datetime(2026, 12, 13, 23, 59, tzinfo=timezone.utc)) == "2026-12-13"
    assert day_key(datetime(2026, 12, 14, 0, 0, tzinfo=timezone.utc)) == "2026-12-14"


def test_limits_for_plans():
    s = Settings.from_env({})
    assert limits_for(s, "free")["chat"] == 40
    assert limits_for(s, "pro")["chat"] == 400
    assert limits_for(s, "khong-co") == limits_for(s, "free")


async def test_memory_rate_limiter_windows():
    rl = MemoryRateLimiter()
    t0 = 1_000_000.0 - (1_000_000.0 % 60)  # đầu một cửa sổ
    results = [await rl.hit("u1", 3, now=t0 + 1) for _ in range(4)]
    assert [r.allowed for r in results] == [True, True, True, False]
    assert 1 <= results[-1].retry_after <= 60
    assert (await rl.hit("u2", 3, now=t0 + 1)).allowed  # khoá khác độc lập
    assert (await rl.hit("u1", 3, now=t0 + 61)).allowed  # cửa sổ mới


# ------------------------------------------------------------------------------------------------ tts cache
def test_tts_cache_lru_and_key():
    k1 = TtsCache.key("azure", "v", "en", 1.0, "Hello")
    assert k1 == TtsCache.key("azure", "v", "en", 1.0, "Hello")
    assert k1 != TtsCache.key("azure", "v", "en", 0.8, "Hello")
    c = TtsCache(max_items=2)
    a = AudioResult(b"a", "audio/mpeg", "v")
    c.put("1", a)
    c.put("2", a)
    assert c.get("1") is a  # 1 mới dùng → 2 bị loại trước
    c.put("3", a)
    assert c.get("2") is None and c.get("1") is a and c.get("3") is a
    assert len(c) == 2
    assert len(TtsCache(max_items=0).__dict__["_items"]) == 0
