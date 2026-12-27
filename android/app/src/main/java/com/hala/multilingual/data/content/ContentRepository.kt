package com.hala.multilingual.data.content

import android.content.Context
import androidx.room.withTransaction
import com.hala.multilingual.data.local.DictEntity
import com.hala.multilingual.data.local.HalaDatabase
import com.hala.multilingual.data.local.LessonEntity
import com.hala.multilingual.data.local.LessonRow
import com.hala.multilingual.data.remote.ApiClient
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.VocabItem
import com.hala.multilingual.domain.gloss
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.Normalizer

/** Thông tin tóm tắt của một bài học để hiển thị danh sách. */
data class LessonInfo(
    val id: String,
    val lang: String,
    val level: String,
    val order: Int,
    val topic: String,
    val titleTarget: String,
    val titleTr: Map<String, String>,
    val summary: Map<String, String>,
    val source: String,
) {
    fun title(expl: String): String = titleTr.gloss(expl)
    fun summaryText(expl: String): String = summary.gloss(expl)
}

/** Một mục từ điển đã giải mã. */
data class DictItem(val lang: String, val level: String, val lessonId: String, val vocab: VocabItem)

/** Chuẩn hoá để tìm kiếm: chữ thường, bỏ dấu Latin/Việt, giữ nguyên chữ CJK/Hangul/Kana. */
fun foldForSearch(s: String): String {
    val sb = StringBuilder(s.length)
    for (ch in s.lowercase()) {
        val c = ch.code
        if (c in 0xC0..0x24F || c in 0x1E00..0x1EFF) {
            val d = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
            for (x in d) if (x.code < 0x300 || x.code > 0x36F) sb.append(x)
        } else {
            sb.append(ch)
        }
    }
    return sb.toString().replace('đ', 'd').trim()
}

class ContentRepository(
    private val context: Context,
    private val db: HalaDatabase,
    private val json: Json,
) {
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** Nạp các gói nội dung (tệp .json trong thư mục assets/content) vào CSDL, chỉ khi phiên bản mới hơn bản đang có. */
    suspend fun importAssets() = withContext(Dispatchers.IO) {
        try {
            val names = context.assets.list("content").orEmpty().filter { it.endsWith(".json") && it != "manifest.json" }
            for (name in names) {
                val text = context.assets.open("content/$name").bufferedReader().use { it.readText() }
                val dto = runCatching { json.decodeFromString<ContentFileDto>(text) }.getOrNull() ?: continue
                if (dto.lang.isBlank() || dto.lessons.isEmpty()) continue
                val have = db.lessons().maxVersion(dto.lang)
                if (have != null && have >= dto.version) continue
                replaceLanguage(dto.lang, dto.version, dto.lessons, "asset")
            }
        } finally {
            _ready.value = true
        }
    }

    /** Thay toàn bộ bài học gốc (asset/server) của một ngôn ngữ; bài do AI sinh được giữ nguyên. */
    suspend fun replaceLanguage(lang: String, version: Int, lessons: List<LessonDto>, source: String) {
        db.withTransaction {
            db.dict().deleteBaseByLang(lang)
            db.lessons().deleteBaseByLang(lang)
            db.lessons().upsertAll(lessons.map { toEntity(it, source, version) })
            db.dict().upsertAll(lessons.flatMap { l -> l.vocab.map { toDict(it, l) } })
        }
    }

    /** Tải nội dung mới hơn từ máy chủ (nếu có). Trả về số ngôn ngữ đã cập nhật. */
    suspend fun updateFromServer(net: ApiClient): ApiResult<Int> {
        val manifest = when (val r = net.call { manifest() }) {
            is ApiResult.Ok -> r.value
            is ApiResult.Err -> return r
        }
        var updated = 0
        for (m in manifest.languages) {
            val local = db.lessons().maxVersion(m.lang) ?: 0
            if (m.version <= local) continue
            when (val r = net.call { content(m.lang) }) {
                is ApiResult.Ok -> {
                    replaceLanguage(m.lang, r.value.version, r.value.lessons, "server")
                    updated++
                }
                is ApiResult.Err -> return r
            }
        }
        return ApiResult.Ok(updated)
    }

    /** Lưu bài học do AI sinh (id dạng ai-...). */
    suspend fun saveGeneratedLesson(lesson: LessonDto) {
        db.withTransaction {
            db.lessons().upsertAll(listOf(toEntity(lesson, "ai", 0)))
            db.dict().upsertAll(lesson.vocab.map { toDict(it, lesson) })
        }
    }

    fun lessonInfos(lang: String): Flow<List<LessonInfo>> = db.lessons().observeRows(lang).map { rows -> rows.map { it.toInfo() } }

    suspend fun lessonInfosOnce(lang: String): List<LessonInfo> = withContext(Dispatchers.IO) { db.lessons().rows(lang).map { it.toInfo() } }

    suspend fun lesson(id: String): LessonContent? = withContext(Dispatchers.IO) {
        val e = db.lessons().get(id) ?: return@withContext null
        runCatching { json.decodeFromString<LessonDto>(e.json).toDomain() }.getOrNull()
    }

    /** Toàn bộ bài học của một ngôn ngữ, cho bộ não trả lời tại chỗ. */
    suspend fun allLessons(lang: String): List<LessonContent> = lessonInfosOnce(lang).mapNotNull { lesson(it.id) }

    suspend fun search(lang: String, query: String, limit: Int = 60): List<DictItem> = withContext(Dispatchers.IO) {
        val q = foldForSearch(query)
        val rows = if (q.isEmpty()) db.dict().browse(lang, limit) else db.dict().search(lang, q, limit)
        rows.mapNotNull { it.toItem() }
    }

    suspend fun entries(ids: List<String>): List<DictItem> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) emptyList() else ids.chunked(500).flatMap { db.dict().byIds(it) }.mapNotNull { it.toItem() }
    }

    /** Từ ngẫu nhiên cùng ngôn ngữ để làm đáp án nhiễu cho bài kiểm tra. */
    suspend fun vocabPool(lang: String, n: Int = 24): List<VocabItem> = withContext(Dispatchers.IO) {
        db.dict().random(lang, n).mapNotNull { it.toItem()?.vocab }
    }

    private fun LessonRow.toInfo(): LessonInfo = LessonInfo(
        id = id, lang = lang, level = level, order = orderNo, topic = topic, titleTarget = titleTarget,
        titleTr = runCatching { json.decodeFromString<Map<String, String>>(titleTrJson) }.getOrDefault(emptyMap()),
        summary = runCatching { json.decodeFromString<Map<String, String>>(summaryJson) }.getOrDefault(emptyMap()),
        source = source,
    )

    private fun DictEntity.toItem(): DictItem? =
        runCatching { DictItem(lang, level, lessonId, this@ContentRepository.json.decodeFromString<VocabDto>(this.json).toDomain()) }.getOrNull()

    private fun toEntity(l: LessonDto, source: String, version: Int) = LessonEntity(
        id = l.id,
        lang = l.lang,
        level = l.level,
        orderNo = l.order,
        topic = l.topic,
        titleTarget = l.title.target,
        titleTrJson = json.encodeToString(l.title.tr),
        summaryJson = json.encodeToString(l.summary),
        json = json.encodeToString(l),
        source = source,
        contentVersion = version,
    )

    private fun toDict(v: VocabDto, l: LessonDto): DictEntity {
        val text = listOf(v.word, v.reading, v.roman, v.katakana, v.synonyms.joinToString(" "), v.meaning.values.joinToString(" "))
            .joinToString(" ")
        return DictEntity(
            id = v.id,
            lang = l.lang,
            word = v.word,
            reading = v.reading,
            roman = v.roman,
            level = l.level,
            lessonId = l.id,
            searchText = foldForSearch(text),
            json = json.encodeToString(v),
        )
    }
}
