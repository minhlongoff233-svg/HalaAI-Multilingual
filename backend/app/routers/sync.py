"""Đồng bộ lịch sử học giữa các thiết bị: push (đẩy lên) và pull (kéo về). Chỉ thao tác trên dữ liệu của người dùng đăng nhập."""
from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, Query
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from ..deps import current_user, get_session
from ..errors import conflict
from ..models import Course, Favorite, LessonProgress, PracticeAttempt, QuizResult, User
from ..schemas import SyncPushReq
from ..usage import dialect_insert
from ..utils import now_ms

router = APIRouter(prefix="/v1")

PULL_LIMIT = 2000  # số dòng tối đa mỗi mảng trong một lần pull; nếu còn nữa: has_more = true
PULL_MARGIN_MS = 10_000  # server_time lùi 10 giây để không bỏ sót dòng đang được ghi song song


@router.post("/sync/push")
async def push(
    body: SyncPushReq,
    user: User = Depends(current_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    insert = dialect_insert(session)
    uid = user.id
    stamp = now_ms()
    accepted = {"courses": 0, "progress": 0, "quiz_results": 0, "favorites": 0, "attempts": 0}
    skipped = 0

    # Khoá ngoại tới khoá học: chỉ nhận mục con khi khoá học đã có trên server (hoặc nằm trong chính lần push này).
    known: set[str] = set((await session.scalars(select(Course.uid).where(Course.user_id == uid))).all())

    for c in body.courses:
        stmt = insert(Course).values(
            user_id=uid,
            uid=c.uid,
            source_lang=c.source_lang,
            target_lang=c.target_lang,
            level=c.level,
            created_ms=c.created_at,
            updated_ms=c.updated_at,
            deleted=c.deleted,
            server_updated_ms=stamp,
        )
        stmt = stmt.on_conflict_do_update(
            index_elements=[Course.user_id, Course.uid],
            set_={
                "source_lang": stmt.excluded.source_lang,
                "target_lang": stmt.excluded.target_lang,
                "level": stmt.excluded.level,
                "created_ms": stmt.excluded.created_ms,
                "updated_ms": stmt.excluded.updated_ms,
                "deleted": stmt.excluded.deleted,
                "server_updated_ms": stamp,
            },
            where=Course.updated_ms <= stmt.excluded.updated_ms,  # giữ bản mới hơn
        )
        await session.execute(stmt)
        known.add(c.uid)
        accepted["courses"] += 1

    for p in body.progress:
        if p.course_uid not in known:
            skipped += 1
            continue
        stmt = insert(LessonProgress).values(
            user_id=uid,
            course_uid=p.course_uid,
            lesson_id=p.lesson_id,
            steps_mask=p.steps_mask,
            best_score=p.best_score,
            completed_ms=p.completed_at,
            updated_ms=p.updated_at,
            server_updated_ms=stamp,
        )
        stmt = stmt.on_conflict_do_update(
            index_elements=[LessonProgress.user_id, LessonProgress.course_uid, LessonProgress.lesson_id],
            set_={
                "steps_mask": stmt.excluded.steps_mask,
                "best_score": stmt.excluded.best_score,
                "completed_ms": stmt.excluded.completed_ms,
                "updated_ms": stmt.excluded.updated_ms,
                "server_updated_ms": stamp,
            },
            where=LessonProgress.updated_ms <= stmt.excluded.updated_ms,
        )
        await session.execute(stmt)
        accepted["progress"] += 1

    for q in body.quiz_results:
        if q.course_uid not in known:
            skipped += 1
            continue
        qstmt = (
            insert(QuizResult)
            .values(
                user_id=uid,
                uid=q.uid,
                course_uid=q.course_uid,
                lesson_id=q.lesson_id,
                mode=q.mode,
                score=q.score,
                total=q.total,
                duration_sec=q.duration_sec,
                created_ms=q.created_at,
                server_updated_ms=stamp,
            )
            .on_conflict_do_nothing(index_elements=[QuizResult.user_id, QuizResult.uid])  # bản ghi bất biến
        )
        await session.execute(qstmt)
        accepted["quiz_results"] += 1

    for f in body.favorites:
        if f.course_uid not in known:
            skipped += 1
            continue
        stmt = insert(Favorite).values(
            user_id=uid,
            course_uid=f.course_uid,
            lang=f.lang,
            entry_key=f.entry_key,
            word=f.word,
            created_ms=f.created_at,
            deleted=f.deleted,
            server_updated_ms=stamp,
        )
        stmt = stmt.on_conflict_do_update(
            index_elements=[Favorite.user_id, Favorite.course_uid, Favorite.entry_key],
            set_={
                "lang": stmt.excluded.lang,
                "word": stmt.excluded.word,
                "created_ms": stmt.excluded.created_ms,
                "deleted": stmt.excluded.deleted,
                "server_updated_ms": stamp,
            },
            where=Favorite.created_ms <= stmt.excluded.created_ms,  # thời điểm thao tác mới nhất thắng (yêu thích/bỏ yêu thích)
        )
        await session.execute(stmt)
        accepted["favorites"] += 1

    for a in body.attempts:
        if a.course_uid not in known:
            skipped += 1
            continue
        astmt = (
            insert(PracticeAttempt)
            .values(
                user_id=uid,
                uid=a.uid,
                course_uid=a.course_uid,
                target_text=a.target_text,
                recognized_text=a.recognized_text,
                score=a.score,
                engine=a.engine,
                created_ms=a.created_at,
                server_updated_ms=stamp,
            )
            .on_conflict_do_nothing(index_elements=[PracticeAttempt.user_id, PracticeAttempt.uid])
        )
        await session.execute(astmt)
        accepted["attempts"] += 1

    try:
        await session.commit()
    except IntegrityError:
        await session.rollback()
        raise conflict("Dữ liệu đồng bộ bị xung đột (tài khoản có thể vừa bị xoá). Hãy thử lại.", "SYNC_CONFLICT") from None
    return {"accepted": accepted, "skipped": skipped}


async def _fetch(session: AsyncSession, model: Any, user_id: int, since: int) -> list[Any]:
    stmt = (
        select(model)
        .where(model.user_id == user_id, model.server_updated_ms > since)
        .order_by(model.server_updated_ms, model.id)
        .limit(PULL_LIMIT + 1)
    )
    return list((await session.scalars(stmt)).all())


@router.get("/sync/pull")
async def pull(
    since: int = Query(default=0, ge=0, description="server_time của lần pull trước (epoch mili-giây); 0 = lấy tất cả"),
    user: User = Depends(current_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    uid = user.id
    server_time = max(since, now_ms() - PULL_MARGIN_MS)
    groups = [
        await _fetch(session, model, uid, since) for model in (Course, LessonProgress, QuizResult, Favorite, PracticeAttempt)
    ]
    courses, progress, quizzes, favorites, attempts = groups

    has_more = False
    for rows in groups:
        if len(rows) > PULL_LIMIT:
            del rows[PULL_LIMIT:]
            has_more = True
            cut = int(rows[-1].server_updated_ms)
            # Lùi 1 ms để lần sau lấy lại cả nhóm dòng cùng mốc thời gian (upsert phía client là idempotent).
            server_time = min(server_time, cut - 1 if cut - 1 > since else cut)

    return {
        "courses": [
            {
                "uid": c.uid,
                "source_lang": c.source_lang,
                "target_lang": c.target_lang,
                "level": c.level,
                "created_at": c.created_ms,
                "updated_at": c.updated_ms,
                "deleted": bool(c.deleted),
            }
            for c in courses
        ],
        "progress": [
            {
                "course_uid": p.course_uid,
                "lesson_id": p.lesson_id,
                "steps_mask": p.steps_mask,
                "best_score": p.best_score,
                "completed_at": p.completed_ms,
                "updated_at": p.updated_ms,
            }
            for p in progress
        ],
        "quiz_results": [
            {
                "uid": q.uid,
                "course_uid": q.course_uid,
                "lesson_id": q.lesson_id,
                "mode": q.mode,
                "score": q.score,
                "total": q.total,
                "duration_sec": q.duration_sec,
                "created_at": q.created_ms,
            }
            for q in quizzes
        ],
        "favorites": [
            {
                "course_uid": f.course_uid,
                "lang": f.lang,
                "entry_key": f.entry_key,
                "word": f.word,
                "created_at": f.created_ms,
                "deleted": bool(f.deleted),
            }
            for f in favorites
        ],
        "attempts": [
            {
                "uid": a.uid,
                "course_uid": a.course_uid,
                "target_text": a.target_text,
                "recognized_text": a.recognized_text,
                "score": a.score,
                "engine": a.engine,
                "created_at": a.created_ms,
            }
            for a in attempts
        ],
        "server_time": server_time,
        "has_more": has_more,
    }
