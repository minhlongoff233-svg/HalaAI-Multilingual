package com.hala.multilingual.data

import com.hala.multilingual.domain.Brain
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.Sentence
import com.hala.multilingual.domain.VocabItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrainTest {
    private fun line(text: String, vi: String = "") = Sentence(text = text, tr = mapOf("vi" to vi))

    private fun lesson(id: String, vararg lines: Sentence) = LessonContent(
        id = id, lang = "en", level = "A1", order = 1, topic = id, titleTarget = id, titleTr = emptyMap(), summary = emptyMap(),
        vocab = listOf(VocabItem(id = "v", word = "water", meaning = mapOf("vi" to "nước"))),
        sentences = emptyList(), dialogue = lines.toList(), grammar = emptyList(),
    )

    private val lessons = listOf(
        lesson("a", line("Hello!", "Xin chào!"), line("Nice to meet you."), line("How are you?"), line("I am fine.")),
        lesson("b", line("How old are you?"), line("I am ten.")),
    )

    @Test fun followsTheDialogueWithoutAi() {
        val start = Brain.opening(lessons, "A1", 0)!!
        assertEquals("Hello!", start.bot.text)
        val step = Brain.follow(lessons, "nice to meet you", start.bot.text, "A1")!!
        assertEquals("How are you?", step.bot.text)
        assertEquals("I am fine.", step.next?.text)
        assertEquals("How old are you?", Brain.follow(lessons, "I am fine", step.bot.text, "A1")?.bot?.text)
    }

    @Test fun asksAiWhenUnsure() {
        assertNull(Brain.follow(lessons, "I want to talk about football", "Hello!", "A1"))
        assertNull(Brain.follow(lessons, "Nice to meet you", null, "A1"))
        assertNull(Brain.translate(lessons, "a sentence nobody wrote", "en", "vi"))
    }

    @Test fun translatesBothWays() {
        assertEquals("Xin chào!", Brain.translate(lessons, "hello", "en", "vi"))
        assertEquals("water", Brain.translate(lessons, "Nước", "vi", "en"))
    }
}
