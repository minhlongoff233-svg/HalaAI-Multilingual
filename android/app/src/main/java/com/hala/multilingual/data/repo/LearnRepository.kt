package com.hala.multilingual.data.repo

import androidx.room.withTransaction
import com.hala.multilingual.data.content.ContentRepository
import com.hala.multilingual.data.content.LessonInfo
import com.hala.multilingual.data.local.ActivityEntity
import com.hala.multilingual.data.local.AttemptEntity
import com.hala.multilingual.data.local.ChatMessageEntity
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.local.DayXp
import com.hala.multilingual.data.local.FavoriteEntity
import com.hala.multilingual.data.local.HalaDatabase
import com.hala.multilingual.data.local.ProgressEntity
import com.hala.multilingual.data.local.QuizResultEntity
import com.hala.multilingual.data.prefs.SettingsStore
import com.hala.multilingual.data.remote.ApiClient
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.SyncAttempt
import com.hala.multilingual.data.remote.SyncCourse
import com.hala.multilingual.data.remote.SyncFavorite
import com.hala.multilingual.data.remote.SyncProgress
import com.hala.multilingual.data.remote.SyncPushReq
import com.hala.multilingual.data.remote.SyncPushResp
import com.hala.multilingual.data.remote.SyncQuiz
import com.hala.multilingual.domain.Level
import com.hala.multilingual.domain.Scoring
import com.hala.multilingual.domain.Steps
import com.hala.multilingual.domain.VocabItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

/** Thứ tự của cấp độ (A0 = 0 … C2 = 6). Mã lạ coi như A0. */
fun levelIndex(code: String): Int = Level.entries.indexOfFirst { it.code == code }.coerceAtLeast(0)

data class QuizOutcome(val percent: Int, val stars: Int, val xp: Int, val passed: Boolean)

data class Stats(
    val totalXp: Int,
    val todayXp: Int,
    val streak: Int,
    val lessonsDone: Int,
    val lessonsTotal: Int,
    val avgQuiz: Int?,
    val avgPronunciation: Int?,
    /** 7 ngày gần nhất, cũ → mới. */
    val weekly: List<DayXp>,
    val vocabSaved: Int,
)

data class CourseCard(val course: CourseEntity, val lessonsTotal: Int, val lessonsDone: Int, val xp: Int)

private data class ActivityPart(val total: Int, val today: Int, val streak: Int, val weekly: List<DayXp>)
private data class LearnPart(val done: Int, val total: Int, val quiz: Int?, val pron: Int?, val saved: Int)

/**
 * Toàn bộ logic học tập lưu cục bộ: khoá học, tiến độ, kết quả quiz, luyện phát âm, từ yêu thích, thống kê,
 * và đẩy dữ liệu lên máy chủ (đồng bộ một chiều khi đã đăng nhập).
 */
class LearnRepository(
    private val db: HalaDatabase,
    private val content: ContentRepository,
    private val settings: SettingsStore,
    private val net: ApiClient,
) {
    val courses: Flow<List<CourseEntity>> = db.courses().observeAll()

    val activeCourse: Flow<CourseEntity?> = combine(
        db.courses().observeAll(),
        settings.flow.map { it.activeCourseId }.distinctUntilChanged(),
    ) { list, id -> list.firstOrNull { it.id == id } ?: list.firstOrNull() }

    val favorites: Flow<List<FavoriteEntity>> = db.favorites().observeAll()
    val favoriteIds: Flow<Set<String>> = db.favorites().observeAll().map { l -> l.map { it.vocabId }.toSet() }

    // ───────────────────────── Khoá học ─────────────────────────

    /**
     * Tạo khoá học (ngôn ngữ giải thích [source] → ngôn ngữ đang học [target]). Nếu đã có thì dùng lại.
     * Trả về id khoá học (0 nếu không tạo được).
     */
    suspend fun addCourse(target: String, source: String, level: String = "A0", activate: Boolean = true): Long =
        withContext(Dispatchers.IO) {
            val src = if (source == target) (if (target == "en") "vi" else "en") else source
            val found = db.courses().find(src, target)
            val id = found?.id ?: run {
                val now = System.currentTimeMillis()
                val rowId = db.courses().insert(
                    CourseEntity(
                        uid = UUID.randomUUID().toString(),
                        sourceLang = src,
                        targetLang = target,
                        level = level,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
                if (rowId > 0) rowId else (db.courses().find(src, target)?.id ?: 0L)
            }
            if (activate && id > 0) settings.put(SettingsStore.ACTIVE_COURSE, id)
            id
        }

    suspend fun removeCourse(id: Long) {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                db.progress().deleteForCourse(id)
                db.quiz().deleteForCourse(id)
                db.attempts().deleteForCourse(id)
                db.activity().deleteForCourse(id)
                db.chat().clear(id)
                db.courses().delete(id)
            }
            if (settings.current().activeCourseId == id) settings.put(SettingsStore.ACTIVE_COURSE, 0L)
        }
    }

    suspend fun setActive(id: Long) = settings.put(SettingsStore.ACTIVE_COURSE, id)

    suspend fun setLevel(courseId: Long, level: String) {
        withContext(Dispatchers.IO) {
            val c = db.courses().get(courseId) ?: return@withContext
            db.courses().update(c.copy(level = level, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun course(id: Long): CourseEntity? = withContext(Dispatchers.IO) { db.courses().get(id) }

    /** Thẻ tóm tắt của từng khoá học (số bài, số bài đã xong, XP) cho màn hình quản lý. */
    suspend fun cards(): List<CourseCard> = withContext(Dispatchers.IO) {
        val xpByCourse = db.activity().observeXpByCourse().first().associate { it.courseId to it.xp }
        db.courses().all().map { c ->
            val infos = content.lessonInfosOnce(c.targetLang)
            val ids = infos.map { it.id }.toHashSet()
            val done = db.progress().forCourse(c.id).count { it.lessonId in ids && (it.stepsMask and Steps.QUIZ) != 0 }
            CourseCard(c, infos.size, done, xpByCourse[c.id] ?: 0)
        }
    }

    // ───────────────────────── Tiến độ ─────────────────────────

    fun progress(courseId: Long): Flow<List<ProgressEntity>> = db.progress().observe(courseId)

    fun progressOf(courseId: Long, lessonId: String): Flow<ProgressEntity?> = db.progress().observeOne(courseId, lessonId)

    /** Đánh dấu hoàn thành một phần của bài (cộng XP một lần duy nhất). Trả về true nếu vừa mới đánh dấu. */
    suspend fun markStep(courseId: Long, lessonId: String, step: Int, xp: Int = 5): Boolean = withContext(Dispatchers.IO) {
        if (courseId <= 0) return@withContext false
        db.withTransaction {
            val now = System.currentTimeMillis()
            val cur = db.progress().get(courseId, lessonId)
            val mask = cur?.stepsMask ?: 0
            if ((mask and step) != 0) return@withTransaction false
            db.progress().upsert(ProgressEntity(courseId, lessonId, mask or step, cur?.bestScore ?: 0, cur?.completedAt, now))
            insertActivity(courseId, "step", xp)
            true
        }
    }

    /** Lưu kết quả bài kiểm tra cuối bài. Đạt từ 50% thì bài được tính là hoàn thành. */
    suspend fun recordQuiz(courseId: Long, lessonId: String, score: Int, total: Int, durationSec: Int): QuizOutcome =
        withContext(Dispatchers.IO) {
            val percent = Scoring.percent(score, total)
            val stars = Scoring.stars(percent)
            val xp = Scoring.xp(score, total)
            val passed = percent >= 50
            if (courseId > 0) {
                db.withTransaction {
                    val now = System.currentTimeMillis()
                    db.quiz().insert(
                        QuizResultEntity(
                            uid = UUID.randomUUID().toString(),
                            courseId = courseId,
                            lessonId = lessonId,
                            score = score,
                            total = total,
                            percent = percent,
                            xp = xp,
                            durationSec = durationSec,
                            createdAt = now,
                        ),
                    )
                    val cur = db.progress().get(courseId, lessonId)
                    val mask = (cur?.stepsMask ?: 0) or (if (passed) Steps.QUIZ else 0)
                    val completedAt: Long? = cur?.completedAt ?: (if (passed) now else null)
                    db.progress().upsert(ProgressEntity(courseId, lessonId, mask, maxOf(cur?.bestScore ?: 0, percent), completedAt, now))
                    insertActivity(courseId, "quiz", xp)
                }
            }
            QuizOutcome(percent, stars, xp, passed)
        }

    suspend fun recordAttempt(courseId: Long, lang: String, expected: String, recognized: String, score: Int, engine: String) {
        withContext(Dispatchers.IO) {
            if (courseId <= 0) return@withContext
            db.attempts().insert(
                AttemptEntity(
                    uid = UUID.randomUUID().toString(),
                    courseId = courseId,
                    lang = lang,
                    expected = expected,
                    recognized = recognized,
                    score = score.coerceIn(0, 100),
                    engine = engine,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            insertActivity(courseId, "speak", if (score >= 80) 3 else 1)
        }
    }

    suspend fun logActivity(courseId: Long, kind: String, xp: Int) {
        withContext(Dispatchers.IO) { if (courseId > 0) insertActivity(courseId, kind, xp) }
    }

    private suspend fun insertActivity(courseId: Long, kind: String, xp: Int) {
        db.activity().insert(
            ActivityEntity(
                courseId = courseId,
                kind = kind,
                xp = xp,
                day = LocalDate.now().toEpochDay(),
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    fun recentQuizzes(courseId: Long, n: Int = 8): Flow<List<QuizResultEntity>> = db.quiz().observeRecent(courseId, n)

    fun recentAttempts(courseId: Long, n: Int = 8): Flow<List<AttemptEntity>> = db.attempts().observeRecent(courseId, n)

    // ───────────────────────── Từ yêu thích ─────────────────────────

    /** Bật/tắt lưu từ. Trả về trạng thái mới (true = đã lưu). */
    suspend fun toggleFavorite(vocab: VocabItem, lang: String): Boolean = withContext(Dispatchers.IO) {
        if (db.favorites().count(vocab.id) > 0) {
            db.favorites().remove(vocab.id)
            false
        } else {
            db.favorites().add(FavoriteEntity(vocab.id, lang, vocab.word, System.currentTimeMillis()))
            true
        }
    }

    // ───────────────────────── Trò chuyện ─────────────────────────

    fun chat(courseId: Long): Flow<List<ChatMessageEntity>> = db.chat().observe(courseId)

    suspend fun addChat(
        courseId: Long,
        role: String,
        text: String,
        reading: String = "",
        translation: String = "",
        extraJson: String = "",
    ): Long = withContext(Dispatchers.IO) {
        db.chat().insert(
            ChatMessageEntity(
                courseId = courseId,
                role = role,
                text = text,
                reading = reading,
                translation = translation,
                extraJson = extraJson,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun clearChat(courseId: Long) {
        withContext(Dispatchers.IO) { db.chat().clear(courseId) }
    }

    suspend fun clearAllChat() {
        withContext(Dispatchers.IO) { db.chat().clearAll() }
    }

    suspend fun recentChat(courseId: Long, n: Int): List<ChatMessageEntity> =
        withContext(Dispatchers.IO) { db.chat().recent(courseId, n).reversed() }

    // ───────────────────────── Gợi ý bài học & thống kê ─────────────────────────

    /** Bài nên học tiếp: bài đầu tiên chưa đạt kiểm tra, từ cấp độ của khoá học trở lên; hết thì lấy bài chưa xong bất kỳ. */
    suspend fun recommend(course: CourseEntity): LessonInfo? = withContext(Dispatchers.IO) {
        val infos = content.lessonInfosOnce(course.targetLang)
        if (infos.isEmpty()) return@withContext null
        val prog = db.progress().forCourse(course.id).associateBy { it.lessonId }
        val pending = infos.filter { ((prog[it.id]?.stepsMask ?: 0) and Steps.QUIZ) == 0 }
        val start = levelIndex(course.level)
        pending.firstOrNull { levelIndex(it.level) >= start } ?: pending.firstOrNull()
    }

    fun stats(course: CourseEntity): Flow<Stats> {
        val today = LocalDate.now().toEpochDay()
        val activity = combine(
            db.activity().observeTotalXp(course.id),
            db.activity().observeXpOnDay(today),
            db.activity().observeDays(),
            db.activity().observeDaily(today - 6),
        ) { total, todayXp, days, daily -> ActivityPart(total, todayXp, streakOf(days, today), weeklyOf(daily, today)) }

        val learning = combine(
            db.progress().observe(course.id),
            content.lessonInfos(course.targetLang),
            db.quiz().observeAvg(course.id),
            db.attempts().observeAvg(course.id),
            db.favorites().observeAll(),
        ) { prog, infos, q, p, favs ->
            val ids = infos.map { it.id }.toHashSet()
            LearnPart(
                done = prog.count { it.lessonId in ids && (it.stepsMask and Steps.QUIZ) != 0 },
                total = infos.size,
                quiz = q?.let { Math.round(it).toInt() },
                pron = p?.let { Math.round(it).toInt() },
                saved = favs.count { it.lang == course.targetLang },
            )
        }
        return combine(activity, learning) { a, l ->
            Stats(a.total, a.today, a.streak, l.done, l.total, l.quiz, l.pron, a.weekly, l.saved)
        }
    }

    private fun streakOf(daysDesc: List<Long>, today: Long): Int {
        if (daysDesc.isEmpty()) return 0
        val set = daysDesc.toHashSet()
        var d = when {
            today in set -> today
            (today - 1) in set -> today - 1
            else -> return 0
        }
        var n = 0
        while (d in set) {
            n++
            d--
        }
        return n
    }

    private fun weeklyOf(daily: List<DayXp>, today: Long): List<DayXp> {
        val m = daily.associate { it.day to it.xp }
        return ((today - 6)..today).map { DayXp(it, m[it] ?: 0) }
    }

    // ───────────────────────── Đồng bộ lên máy chủ ─────────────────────────

    /** Đẩy dữ liệu học tập lên máy chủ (cần đăng nhập). Dữ liệu cục bộ luôn là bản gốc, không bị ghi đè. */
    suspend fun pushSync(): ApiResult<SyncPushResp> {
        val req = withContext(Dispatchers.IO) {
            val cs = db.courses().all()
            val uidOf = cs.associate { it.id to it.uid }
            val byTarget = cs.groupBy { it.targetLang }
            SyncPushReq(
                courses = cs.map { SyncCourse(it.uid, it.sourceLang, it.targetLang, it.level, it.createdAt, it.updatedAt) },
                progress = db.progress().all().mapNotNull { p ->
                    uidOf[p.courseId]?.let { SyncProgress(it, p.lessonId, p.stepsMask, p.bestScore, p.completedAt, p.updatedAt) }
                },
                quizResults = db.quiz().all().mapNotNull { q ->
                    uidOf[q.courseId]?.let {
                        SyncQuiz(
                            uid = q.uid,
                            courseUid = it,
                            lessonId = q.lessonId,
                            score = q.score,
                            total = q.total,
                            durationSec = q.durationSec,
                            createdAt = q.createdAt,
                        )
                    }
                },
                favorites = db.favorites().all().mapNotNull { f ->
                    byTarget[f.lang]?.firstOrNull()?.let { SyncFavorite(it.uid, f.lang, f.vocabId, f.word, f.createdAt) }
                },
                attempts = db.attempts().all().mapNotNull { a ->
                    uidOf[a.courseId]?.let {
                        SyncAttempt(a.uid, it, a.expected, a.recognized, a.score / 100.0, a.engine, a.createdAt)
                    }
                },
            )
        }
        return net.call { syncPush(req) }
    }
}
