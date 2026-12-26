package com.hala.multilingual.domain

/** Một câu (câu mẫu, lượt hội thoại, ví dụ). [tokens] là các "mảnh" từ để xếp câu. */
data class Sentence(
    val text: String,
    val reading: String = "",
    val roman: String = "",
    val tokens: List<String> = emptyList(),
    val tr: Map<String, String> = emptyMap(),
    val speaker: String = "",
)

data class VocabItem(
    val id: String,
    val word: String,
    val reading: String = "",
    val roman: String = "",
    val katakana: String = "",
    val tones: String = "",
    val pos: String = "",
    val meaning: Map<String, String> = emptyMap(),
    val example: Sentence = Sentence(""),
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
)

data class GrammarNote(
    val title: Map<String, String>,
    val body: Map<String, String>,
    val examples: List<Sentence>,
)

data class Cue(val startMs: Long, val endMs: Long, val text: String, val tr: Map<String, String>)

data class LessonContent(
    val id: String,
    val lang: String,
    val level: String,
    val order: Int,
    val topic: String,
    val titleTarget: String,
    val titleTr: Map<String, String>,
    val summary: Map<String, String>,
    val vocab: List<VocabItem>,
    val sentences: List<Sentence>,
    val dialogue: List<Sentence>,
    val grammar: List<GrammarNote>,
    val videoUrl: String? = null,
    val cues: List<Cue> = emptyList(),
)

/** Chọn bản dịch theo ngôn ngữ giải thích; không có thì dùng tiếng Việt, rồi tiếng Anh, rồi bản bất kỳ. */
fun Map<String, String>.gloss(preferred: String): String =
    this[preferred] ?: this["vi"] ?: this["en"] ?: values.firstOrNull().orEmpty()

/** Có bản dịch đúng ngôn ngữ giải thích hay không (để hiển thị cảnh báo khi phải dùng bản thay thế). */
fun Map<String, String>.hasGloss(preferred: String): Boolean = this[preferred]?.isNotBlank() == true

/** Các bước học trong một bài (bit mask lưu trong bảng tiến độ). */
object Steps {
    const val VOCAB = 1
    const val DIALOGUE = 2
    const val GRAMMAR = 4
    const val LISTENING = 8
    const val SPEAKING = 16
    const val VIDEO = 32
    const val QUIZ = 64
    const val ALL = 127

    fun count(mask: Int): Int = Integer.bitCount(mask and ALL)
    fun percent(mask: Int): Int = count(mask) * 100 / 7
}

object Scoring {
    fun percent(score: Int, total: Int): Int = if (total <= 0) 0 else Math.round(score * 100f / total)
    fun stars(percent: Int): Int = when {
        percent >= 90 -> 3
        percent >= 70 -> 2
        percent >= 50 -> 1
        else -> 0
    }

    fun xp(score: Int, total: Int): Int = score * 5 + if (total > 0 && score == total) 10 else 0
}
