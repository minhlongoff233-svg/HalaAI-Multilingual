"""Nội dung bài học: nạp backend/content/*.json vào CSDL khi khởi động (chỉ khi phiên bản mới hơn) và phục vụ qua API."""
from __future__ import annotations

import json
import logging
import re
from pathlib import Path
from typing import Any

from sqlalchemy import delete, func, select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from .config import LEVELS, SUPPORTED_LANGS
from .langs import LANG_NAMES, NATIVE_NAMES
from .lesson_schema import check_lesson_structure
from .models import Language, Lesson
from .utils import utcnow

log = logging.getLogger("hala.content")
_FILE_RE = re.compile(r"^[a-z]{2,3}\.json$")


def load_bundles(content_dir: str) -> dict[str, dict[str, Any]]:
    """Đọc các gói nội dung hợp lệ từ thư mục; gói sai cấu trúc bị bỏ qua và ghi log (không làm sập máy chủ)."""
    out: dict[str, dict[str, Any]] = {}
    root = Path(content_dir)
    if not root.is_dir():
        log.warning("Không thấy thư mục nội dung: %s", root)
        return out
    for path in sorted(root.iterdir()):
        if not _FILE_RE.match(path.name):
            continue
        lang = path.stem
        try:
            bundle = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError) as e:
            log.error("Không đọc được %s: %s", path.name, e)
            continue
        if lang not in SUPPORTED_LANGS or not isinstance(bundle, dict) or bundle.get("lang") != lang or not isinstance(bundle.get("lessons"), list):
            log.error("Gói nội dung %s không đúng định dạng (lang/lessons)", path.name)
            continue
        problems = [f"{les.get('id')}: {p}" for les in bundle["lessons"] for p in check_lesson_structure(les)[:2]]
        if problems:
            log.error("Gói %s có bài học sai cấu trúc, bỏ qua: %s", path.name, "; ".join(problems[:3]))
            continue
        out[lang] = bundle
    return out


async def seed_content(sessionmaker: async_sessionmaker[AsyncSession], content_dir: str) -> dict[str, int]:
    """Đưa nội dung vào bảng languages/lessons. Trả {lang: số bài} cho các ngôn ngữ vừa được cập nhật."""
    seeded: dict[str, int] = {}
    for lang, bundle in load_bundles(content_dir).items():
        version = int(bundle.get("version") or 1)
        async with sessionmaker() as session:
            row = await session.get(Language, lang)
            if row is not None and row.content_version >= version:
                continue
            if row is None:
                session.add(Language(code=lang, name_en=LANG_NAMES[lang], native_name=NATIVE_NAMES[lang], content_version=version))
            else:
                row.content_version = version
                row.updated_at = utcnow()
            await session.execute(delete(Lesson).where(Lesson.lang == lang))
            for les in bundle["lessons"]:
                session.add(
                    Lesson(
                        id=str(les["id"]),
                        lang=lang,
                        level=str(les["level"]),
                        sort_order=int(les.get("order", 0)),
                        topic=str(les.get("topic", ""))[:64],
                        title=str(les["title"]["target"])[:200],
                        data=les,
                        content_version=version,
                    )
                )
            await session.commit()
            seeded[lang] = len(bundle["lessons"])
            log.info("Đã nạp nội dung %s v%s (%d bài)", lang, version, len(bundle["lessons"]))
    return seeded


async def build_manifest(session: AsyncSession) -> dict[str, Any]:
    langs = (await session.execute(select(Language).order_by(Language.code))).scalars().all()
    rows = (await session.execute(select(Lesson.lang, Lesson.level, func.count()).group_by(Lesson.lang, Lesson.level))).all()
    counts: dict[str, int] = {}
    levels: dict[str, set[str]] = {}
    for lang, level, n in rows:
        counts[lang] = counts.get(lang, 0) + int(n)
        levels.setdefault(lang, set()).add(level)
    return {
        "schema": 1,
        "languages": [
            {
                "lang": lg.code,
                "version": lg.content_version,
                "lesson_count": counts.get(lg.code, 0),
                "levels": [lv for lv in LEVELS if lv in levels.get(lg.code, set())],
            }
            for lg in langs
            if counts.get(lg.code, 0) > 0
        ],
    }


async def build_bundle(session: AsyncSession, lang: str) -> dict[str, Any] | None:
    language = await session.get(Language, lang)
    if language is None:
        return None
    lessons = (await session.execute(select(Lesson.data).where(Lesson.lang == lang).order_by(Lesson.level, Lesson.sort_order, Lesson.id))).scalars().all()
    if not lessons:
        return None
    return {"schema": 1, "lang": lang, "version": language.content_version, "lessons": list(lessons)}
