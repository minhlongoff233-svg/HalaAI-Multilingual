package com.hala.multilingual.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Một khoá học = (ngôn ngữ giải thích → ngôn ngữ đang học, cấp độ). Mỗi người dùng có nhiều khoá. */
@Entity(tableName = "courses", indices = [Index(value = ["sourceLang", "targetLang"], unique = true)])
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val sourceLang: String,
    val targetLang: String,
    val level: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "lessons", indices = [Index("lang")])
data class LessonEntity(
    @PrimaryKey val id: String,
    val lang: String,
    val level: String,
    val orderNo: Int,
    val topic: String,
    val titleTarget: String,
    val titleTrJson: String,
    val summaryJson: String,
    val json: String,
    /** asset (đóng gói trong APK) | server (tải từ máy chủ) | ai (do AI sinh). */
    val source: String,
    val contentVersion: Int,
)

/** Từ điển đa ngôn ngữ: mỗi từ vựng của mọi bài học là một mục tra cứu. */
@Entity(tableName = "dict", indices = [Index("lang"), Index("lessonId")])
data class DictEntity(
    @PrimaryKey val id: String,
    val lang: String,
    val word: String,
    val reading: String,
    val roman: String,
    val level: String,
    val lessonId: String,
    val searchText: String,
    val json: String,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val vocabId: String,
    val lang: String,
    val word: String,
    val createdAt: Long,
)

@Entity(tableName = "progress", primaryKeys = ["courseId", "lessonId"])
data class ProgressEntity(
    val courseId: Long,
    val lessonId: String,
    val stepsMask: Int,
    val bestScore: Int,
    val completedAt: Long?,
    val updatedAt: Long,
)

@Entity(tableName = "quiz_results", indices = [Index("courseId")])
data class QuizResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val courseId: Long,
    val lessonId: String,
    val score: Int,
    val total: Int,
    val percent: Int,
    val xp: Int,
    val durationSec: Int,
    val createdAt: Long,
)

@Entity(tableName = "attempts", indices = [Index("courseId")])
data class AttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val courseId: Long,
    val lang: String,
    val expected: String,
    val recognized: String,
    val score: Int,
    val engine: String,
    val createdAt: Long,
)

@Entity(tableName = "activity", indices = [Index("courseId"), Index("day")])
data class ActivityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val kind: String,
    val xp: Int,
    val day: Long,
    val createdAt: Long,
)

@Entity(tableName = "chat_messages", indices = [Index("courseId")])
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    /** user | assistant */
    val role: String,
    val text: String,
    val reading: String,
    val translation: String,
    val extraJson: String,
    val createdAt: Long,
)
