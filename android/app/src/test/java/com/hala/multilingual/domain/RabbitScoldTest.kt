package com.hala.multilingual.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RabbitScoldTest {
    @Test fun angerGrowsWithMistakes() {
        assertEquals(listOf(1, 1, 2, 3, 3), listOf(0, 1, 2, 3, 9).map(RabbitScold::anger))
    }

    @Test fun doesNotRepeatRecentOpeners() {
        val said = mutableListOf<String>()
        repeat(5) { said.add(RabbitScold.line("vi", "en", listOf("name"), 1, said, Random(1)).text) }
        assertEquals(5, said.map { it.substringBefore('!') }.distinct().size)
    }

    @Test fun tipNamesMissedWords() {
        val tip = RabbitScold.line("vi", "en", listOf("thank", "you"), 2, emptyList()).tip
        assertTrue(tip.contains("thank, you") && tip.contains("lưỡi"))
    }
}
