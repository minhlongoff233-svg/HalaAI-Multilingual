package com.hala.multilingual.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class LessonRow(
    val id: String,
    val lang: String,
    val level: String,
    val orderNo: Int,
    val topic: String,
    val titleTarget: String,
    val titleTrJson: String,
    val summaryJson: String,
    val source: String,
)

data class DayXp(val day: Long, val xp: Int)
data class CourseXp(val courseId: Long, val xp: Int)

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY createdAt, id")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses ORDER BY createdAt, id")
    suspend fun all(): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE id = :id")
    suspend fun get(id: Long): CourseEntity?

    @Query("SELECT * FROM courses WHERE sourceLang = :s AND targetLang = :t LIMIT 1")
    suspend fun find(s: String, t: String): CourseEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(c: CourseEntity): Long

    @Update
    suspend fun update(c: CourseEntity)

    @Query("DELETE FROM courses WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface LessonDao {
    @Query("SELECT id, lang, level, orderNo, topic, titleTarget, titleTrJson, summaryJson, source FROM lessons WHERE lang = :lang ORDER BY level, orderNo")
    fun observeRows(lang: String): Flow<List<LessonRow>>

    @Query("SELECT id, lang, level, orderNo, topic, titleTarget, titleTrJson, summaryJson, source FROM lessons WHERE lang = :lang ORDER BY level, orderNo")
    suspend fun rows(lang: String): List<LessonRow>

    @Query("SELECT * FROM lessons WHERE id = :id")
    suspend fun get(id: String): LessonEntity?

    @Query("SELECT MAX(contentVersion) FROM lessons WHERE lang = :lang AND source IN ('asset','server')")
    suspend fun maxVersion(lang: String): Int?

    @Query("DELETE FROM lessons WHERE lang = :lang AND source IN ('asset','server')")
    suspend fun deleteBaseByLang(lang: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<LessonEntity>)

    @Query("SELECT COUNT(*) FROM lessons")
    suspend fun count(): Int
}

@Dao
interface DictDao {
    @Query(
        "SELECT * FROM dict WHERE (:lang = '' OR lang = :lang) AND searchText LIKE '%' || :q || '%' " +
            "ORDER BY (word = :q) DESC, length(word), level LIMIT :limit",
    )
    suspend fun search(lang: String, q: String, limit: Int): List<DictEntity>

    @Query("SELECT * FROM dict WHERE (:lang = '' OR lang = :lang) ORDER BY lang, level, lessonId, id LIMIT :limit")
    suspend fun browse(lang: String, limit: Int): List<DictEntity>

    @Query("SELECT * FROM dict WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<DictEntity>

    @Query("SELECT * FROM dict WHERE lang = :lang ORDER BY RANDOM() LIMIT :n")
    suspend fun random(lang: String, n: Int): List<DictEntity>

    @Query("DELETE FROM dict WHERE lessonId IN (SELECT id FROM lessons WHERE lang = :lang AND source IN ('asset','server'))")
    suspend fun deleteBaseByLang(lang: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<DictEntity>)
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun all(): List<FavoriteEntity>

    @Query("SELECT COUNT(*) FROM favorites WHERE vocabId = :id")
    suspend fun count(id: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(f: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE vocabId = :id")
    suspend fun remove(id: String)
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM progress WHERE courseId = :courseId")
    fun observe(courseId: Long): Flow<List<ProgressEntity>>

    @Query("SELECT * FROM progress WHERE courseId = :courseId")
    suspend fun forCourse(courseId: Long): List<ProgressEntity>

    @Query("SELECT * FROM progress WHERE courseId = :courseId AND lessonId = :lessonId")
    suspend fun get(courseId: Long, lessonId: String): ProgressEntity?

    @Query("SELECT * FROM progress WHERE courseId = :courseId AND lessonId = :lessonId")
    fun observeOne(courseId: Long, lessonId: String): Flow<ProgressEntity?>

    @Query("SELECT * FROM progress")
    suspend fun all(): List<ProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(p: ProgressEntity)

    @Query("DELETE FROM progress WHERE courseId = :courseId")
    suspend fun deleteForCourse(courseId: Long)
}

@Dao
interface QuizDao {
    @Insert
    suspend fun insert(r: QuizResultEntity)

    @Query("SELECT * FROM quiz_results WHERE courseId = :courseId ORDER BY createdAt DESC LIMIT :n")
    fun observeRecent(courseId: Long, n: Int): Flow<List<QuizResultEntity>>

    @Query("SELECT AVG(percent) FROM quiz_results WHERE courseId = :courseId")
    fun observeAvg(courseId: Long): Flow<Double?>

    @Query("SELECT * FROM quiz_results")
    suspend fun all(): List<QuizResultEntity>

    @Query("DELETE FROM quiz_results WHERE courseId = :courseId")
    suspend fun deleteForCourse(courseId: Long)
}

@Dao
interface AttemptDao {
    @Insert
    suspend fun insert(a: AttemptEntity)

    @Query("SELECT * FROM attempts WHERE courseId = :courseId ORDER BY createdAt DESC LIMIT :n")
    fun observeRecent(courseId: Long, n: Int): Flow<List<AttemptEntity>>

    @Query("SELECT AVG(score) FROM attempts WHERE courseId = :courseId")
    fun observeAvg(courseId: Long): Flow<Double?>

    @Query("SELECT * FROM attempts")
    suspend fun all(): List<AttemptEntity>

    @Query("DELETE FROM attempts WHERE courseId = :courseId")
    suspend fun deleteForCourse(courseId: Long)
}

@Dao
interface ActivityDao {
    @Insert
    suspend fun insert(a: ActivityEntity)

    @Query("SELECT COALESCE(SUM(xp), 0) FROM activity WHERE courseId = :courseId")
    fun observeTotalXp(courseId: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(xp), 0) FROM activity WHERE day = :day")
    fun observeXpOnDay(day: Long): Flow<Int>

    @Query("SELECT day, SUM(xp) AS xp FROM activity WHERE day >= :fromDay GROUP BY day ORDER BY day")
    fun observeDaily(fromDay: Long): Flow<List<DayXp>>

    @Query("SELECT DISTINCT day FROM activity ORDER BY day DESC")
    fun observeDays(): Flow<List<Long>>

    @Query("SELECT courseId, SUM(xp) AS xp FROM activity GROUP BY courseId")
    fun observeXpByCourse(): Flow<List<CourseXp>>

    @Query("DELETE FROM activity WHERE courseId = :courseId")
    suspend fun deleteForCourse(courseId: Long)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages WHERE courseId = :courseId ORDER BY id")
    fun observe(courseId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE courseId = :courseId ORDER BY id DESC LIMIT :n")
    suspend fun recent(courseId: Long, n: Int): List<ChatMessageEntity>

    @Insert
    suspend fun insert(m: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE courseId = :courseId")
    suspend fun clear(courseId: Long)

    @Query("DELETE FROM chat_messages")
    suspend fun clearAll()
}
