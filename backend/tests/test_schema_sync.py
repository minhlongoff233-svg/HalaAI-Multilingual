"""models.py ⇄ db/schema.sql phải khớp nhau; kiểm tra cả việc công cụ thật sự phát hiện được chỗ lệch."""
from __future__ import annotations

import importlib.util
import sys
from pathlib import Path
from types import ModuleType

import pytest

ROOT = Path(__file__).resolve().parent.parent


def _load_checker() -> ModuleType:
    spec = importlib.util.spec_from_file_location("check_schema_sync", ROOT / "tools" / "check_schema_sync.py")
    assert spec and spec.loader
    mod = importlib.util.module_from_spec(spec)
    sys.modules["check_schema_sync"] = mod  # dataclass cần module đã đăng ký
    spec.loader.exec_module(mod)
    return mod


checker = _load_checker()
MODELS_SRC = (ROOT / "app" / "models.py").read_text(encoding="utf-8")
SCHEMA_SQL = (ROOT / "db" / "schema.sql").read_text(encoding="utf-8")


def _problems(schema_sql: str) -> list[str]:
    return checker.compare(checker.parse_models(MODELS_SRC), checker.parse_schema(schema_sql))


def test_models_and_schema_match() -> None:
    assert _problems(SCHEMA_SQL) == []


def test_expected_tables_exist() -> None:
    tables = set(checker.parse_models(MODELS_SRC))
    assert tables == {
        "users", "languages", "lessons", "courses", "lesson_progress", "quiz_results",
        "favorites", "practice_attempts", "chat_sessions", "chat_messages", "usage_counters",
    }


@pytest.mark.parametrize(
    ("old", "new", "expect"),
    [
        ("    token_version INTEGER NOT NULL DEFAULT 0,\n", "", "token_version"),
        ("display_name  VARCHAR(60) NOT NULL", "display_name  VARCHAR(61) NOT NULL", "display_name"),
        ("last_login_at TIMESTAMPTZ\n", "last_login_at TIMESTAMPTZ NOT NULL\n", "last_login_at"),
        ("plan          VARCHAR(16) NOT NULL DEFAULT 'free'", "plan          VARCHAR(16) NOT NULL DEFAULT 'pro'", "plan"),
        ("REFERENCES courses (user_id, uid) ON DELETE CASCADE\n);\nCREATE INDEX IF NOT EXISTS ix_progress", "REFERENCES courses (user_id, uid)\n);\nCREATE INDEX IF NOT EXISTS ix_progress", "khoá ngoại"),
        ("CREATE INDEX IF NOT EXISTS ix_courses_user_sync ON courses (user_id, server_updated_ms);\n", "", "chỉ mục"),
        ("CONSTRAINT uq_courses_user_uid UNIQUE (user_id, uid)", "CONSTRAINT uq_courses_user_uid UNIQUE (uid)", "UNIQUE"),
        ("PRIMARY KEY (user_id, day, kind)", "PRIMARY KEY (user_id, day)", "khoá chính"),
    ],
)
def test_detects_drift(old: str, new: str, expect: str) -> None:
    assert old in SCHEMA_SQL, f"mẫu thay thế không còn trong schema.sql: {old!r}"
    problems = _problems(SCHEMA_SQL.replace(old, new, 1))
    assert problems, "công cụ không phát hiện được chỗ lệch"
    assert any(expect in p for p in problems), problems


def test_detects_missing_table() -> None:
    cut = SCHEMA_SQL.index("CREATE TABLE IF NOT EXISTS usage_counters")
    problems = _problems(SCHEMA_SQL[:cut])
    assert any("usage_counters" in p for p in problems)
