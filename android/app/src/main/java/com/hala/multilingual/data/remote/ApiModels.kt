package com.hala.multilingual.data.remote

import com.hala.multilingual.data.content.LessonDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** DTO khớp chính xác docs/API_CONTRACT.md. */

@Serializable
data class ErrorBody(val error: ErrorInfo? = null)

@Serializable
data class ErrorInfo(val code: String = "", val message: String = "", val details: JsonObject? = null)

@Serializable
data class ProviderInfo(val configured: Boolean = false, val provider: String? = null, val model: String? = null)

@Serializable
data class AiStatus(
    val llm: ProviderInfo = ProviderInfo(),
    val tts: ProviderInfo = ProviderInfo(),
    val stt: ProviderInfo = ProviderInfo(),
    val pronunciation: ProviderInfo = ProviderInfo(),
)

@Serializable
data class StatusDto(
    val ok: Boolean = false,
    val version: String = "",
    @SerialName("server_time") val serverTime: String = "",
    val database: String = "",
    @SerialName("registration_open") val registrationOpen: Boolean = true,
    val ai: AiStatus = AiStatus(),
)

@Serializable
data class UserDto(
    val id: Long = 0,
    val email: String = "",
    @SerialName("display_name") val displayName: String? = null,
    val plan: String = "free",
    @SerialName("is_admin") val isAdmin: Boolean = false,
)

@Serializable
data class AuthResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("token_type") val tokenType: String = "bearer",
    @SerialName("expires_in") val expiresIn: Long = 0,
    val user: UserDto = UserDto(),
)

@Serializable
data class RegisterReq(
    val email: String,
    val password: String,
    @SerialName("display_name") val displayName: String? = null,
)

@Serializable
data class LoginReq(val email: String, val password: String)

@Serializable
data class ForgotReq(val email: String)

@Serializable
data class ResetReq(val email: String, val code: String, @SerialName("new_password") val newPassword: String)

@Serializable
data class DeleteReq(val password: String)

@Serializable
data class ReportReq(val text: String, val reason: String = "")

@Serializable
data class OkResp(val ok: Boolean = false)

@Serializable
data class UsageItem(val used: Int = 0, val limit: Int = 0)

@Serializable
data class MeResponse(val user: UserDto = UserDto(), val day: String = "", val usage: Map<String, UsageItem> = emptyMap())

@Serializable
data class ChatReq(
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("target_lang") val targetLang: String,
    val level: String,
    val scenario: String = "free_talk",
    val message: String = "",
    val start: Boolean = false,
    @SerialName("input_mode") val inputMode: String = "text",
    @SerialName("stt_confidence") val sttConfidence: Double? = null,
    @SerialName("expected_text") val expectedText: String? = null,
    val explain: Boolean = true,
    /** Trí nhớ của thỏ (lưu trên máy) để AI trò chuyện đúng người. */
    val memory: List<String>? = null,
    val jokes: List<String>? = null,
    val friendship: Int? = null,
)

@Serializable
data class ChatReply(
    val text: String = "",
    val reading: String = "",
    val translation: String = "",
    val tip: String = "",
    val mood: String = "",
)

@Serializable
data class Correction(val original: String = "", val corrected: String = "", val explanation: String = "")

@Serializable
data class ChatFeedback(
    @SerialName("has_error") val hasError: Boolean = false,
    @SerialName("corrected_text") val correctedText: String = "",
    val corrections: List<Correction> = emptyList(),
    @SerialName("pronunciation_focus") val pronunciationFocus: List<String> = emptyList(),
)

@Serializable
data class Suggestion(val text: String = "", val translation: String = "")

@Serializable
data class ChatResponse(
    @SerialName("session_id") val sessionId: String = "",
    val reply: ChatReply = ChatReply(),
    val feedback: ChatFeedback = ChatFeedback(),
    val suggestions: List<Suggestion> = emptyList(),
    val memory: List<String> = emptyList(),
    val joke: String = "",
)

@Serializable
data class TranslateReq(
    @SerialName("from_lang") val fromLang: String,
    @SerialName("to_lang") val toLang: String,
    val texts: List<String>,
)

@Serializable
data class TranslateResp(val translations: List<String> = emptyList())

@Serializable
data class GenerateReq(
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("target_lang") val targetLang: String,
    val level: String,
    val topic: String,
)

@Serializable
data class GenerateResp(val lesson: LessonDto = LessonDto())

@Serializable
data class PronWord(
    val word: String = "",
    val accuracy: Double = 0.0,
    @SerialName("error_type") val errorType: String = "None",
)

@Serializable
data class PronResp(
    @SerialName("recognized_text") val recognizedText: String = "",
    val overall: Double = 0.0,
    val accuracy: Double = 0.0,
    val fluency: Double = 0.0,
    val completeness: Double = 0.0,
    val words: List<PronWord> = emptyList(),
    val engine: String = "",
    val feedback: String? = null,
)

@Serializable
data class ManifestLang(
    val lang: String = "",
    val version: Int = 1,
    @SerialName("lesson_count") val lessonCount: Int = 0,
)

@Serializable
data class ManifestDto(val schema: Int = 1, val languages: List<ManifestLang> = emptyList())

@Serializable
data class SyncCourse(
    val uid: String,
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("target_lang") val targetLang: String,
    val level: String,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class SyncProgress(
    @SerialName("course_uid") val courseUid: String,
    @SerialName("lesson_id") val lessonId: String,
    @SerialName("steps_mask") val stepsMask: Int,
    @SerialName("best_score") val bestScore: Int,
    @SerialName("completed_at") val completedAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long,
)

@Serializable
data class SyncQuiz(
    val uid: String,
    @SerialName("course_uid") val courseUid: String,
    @SerialName("lesson_id") val lessonId: String,
    val mode: String = "lesson_final",
    val score: Int,
    val total: Int,
    @SerialName("duration_sec") val durationSec: Int = 0,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
data class SyncFavorite(
    @SerialName("course_uid") val courseUid: String,
    val lang: String,
    @SerialName("entry_key") val entryKey: String,
    val word: String,
    @SerialName("created_at") val createdAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class SyncAttempt(
    val uid: String,
    @SerialName("course_uid") val courseUid: String,
    @SerialName("target_text") val targetText: String,
    @SerialName("recognized_text") val recognizedText: String,
    val score: Double,
    val engine: String,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
data class SyncPushReq(
    val courses: List<SyncCourse> = emptyList(),
    val progress: List<SyncProgress> = emptyList(),
    @SerialName("quiz_results") val quizResults: List<SyncQuiz> = emptyList(),
    val favorites: List<SyncFavorite> = emptyList(),
    val attempts: List<SyncAttempt> = emptyList(),
)

@Serializable
data class SyncPushResp(val accepted: Map<String, Int> = emptyMap(), val skipped: Int = 0)

/** Thỏ phản ứng khi đọc sai trong đối thoại theo bài. */
@Serializable
data class CoachReq(
    @SerialName("explain_lang") val explainLang: String,
    @SerialName("target_lang") val targetLang: String,
    val level: String,
    val sentence: String,
    val heard: String,
    val missed: List<String>,
    val anger: Int,
    val previous: List<String>,
)

@Serializable
data class CoachRes(val text: String = "", val tip: String = "")

/** Video YouTube theo bài học. */
@Serializable
data class VideoReq(
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("target_lang") val targetLang: String,
    val level: String,
    val topic: String,
    val kind: String,
)

@Serializable
data class VideoItem(val id: String, val title: String = "", val channel: String = "")

@Serializable
data class VideoRes(val items: List<VideoItem> = emptyList())
