package com.hala.multilingual.data.content

import com.hala.multilingual.domain.Cue
import com.hala.multilingual.domain.GrammarNote
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.Sentence
import com.hala.multilingual.domain.VocabItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Định dạng JSON của gói nội dung (docs/CONTENT_FORMAT.md). Cũng là định dạng bài học do AI sinh. */
@Serializable
data class ContentFileDto(
    val schema: Int = 1,
    val lang: String = "",
    val version: Int = 1,
    val lessons: List<LessonDto> = emptyList(),
)

@Serializable
data class TitleDto(val target: String = "", val tr: Map<String, String> = emptyMap())

@Serializable
data class SentenceDto(
    val speaker: String = "",
    val text: String = "",
    val reading: String = "",
    val roman: String = "",
    val tokens: List<String> = emptyList(),
    val tr: Map<String, String> = emptyMap(),
)

@Serializable
data class VocabDto(
    val id: String = "",
    val word: String = "",
    val reading: String = "",
    val roman: String = "",
    val katakana: String = "",
    val tones: String = "",
    val pos: String = "",
    val meaning: Map<String, String> = emptyMap(),
    val example: SentenceDto = SentenceDto(),
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
)

@Serializable
data class GrammarDto(
    val title: Map<String, String> = emptyMap(),
    val body: Map<String, String> = emptyMap(),
    val examples: List<SentenceDto> = emptyList(),
)

@Serializable
data class CueDto(
    @SerialName("start_ms") val startMs: Long = 0,
    @SerialName("end_ms") val endMs: Long = 0,
    val text: String = "",
    val tr: Map<String, String> = emptyMap(),
)

@Serializable
data class VideoDto(val url: String? = null, val cues: List<CueDto> = emptyList())

@Serializable
data class LessonDto(
    val id: String = "",
    val lang: String = "",
    val level: String = "A0",
    val order: Int = 0,
    val topic: String = "",
    val title: TitleDto = TitleDto(),
    val summary: Map<String, String> = emptyMap(),
    val vocab: List<VocabDto> = emptyList(),
    val sentences: List<SentenceDto> = emptyList(),
    val dialogue: List<SentenceDto> = emptyList(),
    val grammar: List<GrammarDto> = emptyList(),
    val video: VideoDto = VideoDto(),
)

fun SentenceDto.toDomain() = Sentence(text, reading, roman, tokens, tr, speaker)

fun VocabDto.toDomain() = VocabItem(
    id, word, reading, roman, katakana, tones, pos, meaning, example.toDomain(), synonyms, antonyms,
)

fun GrammarDto.toDomain() = GrammarNote(title, body, examples.map { it.toDomain() })

fun LessonDto.toDomain() = LessonContent(
    id = id,
    lang = lang,
    level = level,
    order = order,
    topic = topic,
    titleTarget = title.target,
    titleTr = title.tr,
    summary = summary,
    vocab = vocab.map { it.toDomain() },
    sentences = sentences.map { it.toDomain() },
    dialogue = dialogue.map { it.toDomain() },
    grammar = grammar.map { it.toDomain() },
    videoUrl = video.url?.takeIf { it.isNotBlank() },
    cues = video.cues.map { Cue(it.startMs, it.endMs, it.text, it.tr) },
)
