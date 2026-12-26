package com.hala.multilingual.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainTest {

    private fun vocab(i: Int, word: String, vi: String, ex: String) = VocabItem(
        id = "t-v$i", word = word, reading = "r$i", meaning = mapOf("vi" to vi),
        example = Sentence(ex, tokens = ex.split(" "), tr = mapOf("vi" to "câu $i")),
    )

    private fun lesson(): LessonContent {
        val v = listOf(
            vocab(1, "hello", "xin chào", "hello my friend"),
            vocab(2, "thanks", "cảm ơn", "thanks a lot"),
            vocab(3, "sorry", "xin lỗi", "I am sorry now"),
            vocab(4, "water", "nước", "I drink water daily"),
            vocab(5, "tea", "trà", "I like green tea"),
            vocab(6, "rice", "cơm", "we eat rice today"),
        )
        val sents = listOf(
            Sentence("how are you today", tokens = listOf("how", "are", "you", "today"), tr = mapOf("vi" to "Hôm nay bạn thế nào")),
            Sentence("nice to meet you", tokens = listOf("nice", "to", "meet", "you"), tr = mapOf("vi" to "Rất vui được gặp bạn")),
        )
        val dlg = listOf(
            Sentence("hello there", speaker = "A", tr = mapOf("vi" to "Xin chào")),
            Sentence("hi how are you", speaker = "B", tr = mapOf("vi" to "Chào, bạn khỏe không")),
            Sentence("I am fine thanks", speaker = "A", tr = mapOf("vi" to "Mình khỏe")),
            Sentence("good to hear that", speaker = "B", tr = mapOf("vi" to "Vui khi nghe vậy")),
        )
        return LessonContent(
            "t-a0-01", "en", "A0", 1, "greetings", "Greetings", mapOf("vi" to "Chào hỏi"), mapOf("vi" to "x"),
            v, sents, dlg, emptyList(),
        )
    }

    @Test
    fun normalizeStripsPunctuationAndCase() {
        assertEquals("hello world", TextMatch.normalize("Hello, World!"))
        assertEquals("你好吗", TextMatch.normalize("你好吗？"))
    }

    @Test
    fun perfectMatchScores100() {
        val r = TextMatch.analyze("how are you", "How are you?", true)
        assertEquals(100, r.score)
        assertTrue(r.words.all { it.status == WordStatus.OK })
    }

    @Test
    fun wrongWordIsFlagged() {
        val r = TextMatch.analyze("hello how are you", "hello hot are you", true)
        assertEquals(WordStatus.CLOSE, r.words[1].status)
        assertTrue(r.score in 60..95)
        assertFalse(r.problemWords.isEmpty())
    }

    @Test
    fun missingWordLowersScore() {
        val r = TextMatch.analyze("I like green tea", "I like tea", true)
        assertTrue(r.words.any { it.status == WordStatus.MISSING && it.expected == "green" })
        assertTrue(r.score < 90)
    }

    @Test
    fun chineseIsComparedPerCharacter() {
        assertEquals(100, TextMatch.analyze("你好吗", "你好吗", false).score)
        val r = TextMatch.analyze("你好吗", "你好", false)
        assertEquals(WordStatus.MISSING, r.words.last().status)
        assertTrue(r.score in 50..80)
    }

    @Test
    fun alternativesUseBestScore() {
        val r = TextMatch.analyze("学生", "がくせい", false, listOf("がくせい"))
        assertEquals(100, r.score)
    }

    @Test
    fun quizQuestionsAreWellFormed() {
        val qs = QuizGenerator.generate(lesson(), emptyList(), "vi", true, true, seed = 42)
        assertTrue(qs.size >= 8)
        for (q in qs) {
            when (q.type) {
                QuizType.MULTIPLE_CHOICE, QuizType.LISTEN_CHOOSE, QuizType.FILL_BLANK, QuizType.SITUATION -> {
                    assertTrue(q.options.size >= 2)
                    assertEquals(q.options.size, q.options.toSet().size)
                    assertTrue(q.answerIndex in q.options.indices)
                }
                QuizType.TRANSLATE_ORDER -> assertEquals(q.answerTokens.sorted(), q.bank.sorted())
                QuizType.MATCH_PAIRS -> assertTrue(q.pairs.size >= 3)
                else -> assertTrue(q.expected.isNotBlank())
            }
        }
        assertEquals(qs.indices.toList(), qs.map { it.id })
    }

    @Test
    fun speechQuestionsAreSkippedWithoutRecognizer() {
        val qs = QuizGenerator.generate(lesson(), emptyList(), "vi", true, false, seed = 7)
        assertTrue(qs.none { it.isSpeech })
    }

    @Test
    fun scoringHelpers() {
        assertEquals(80, Scoring.percent(8, 10))
        assertEquals(3, Scoring.stars(95))
        assertEquals(0, Scoring.stars(20))
        assertEquals(3, Steps.count(Steps.VOCAB or Steps.GRAMMAR or Steps.QUIZ))
        assertEquals("xin chào", mapOf("vi" to "xin chào").gloss("en"))
    }
}
