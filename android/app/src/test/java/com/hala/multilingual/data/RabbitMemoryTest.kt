package com.hala.multilingual.data

import com.hala.multilingual.data.repo.RabbitMemory
import org.junit.Assert.assertEquals
import org.junit.Test

class RabbitMemoryTest {
    @Test fun mergesWithoutDuplicatesAndForgetsOldest() {
        assertEquals(listOf("b", "c"), RabbitMemory.merge(listOf("a", "b"), listOf("B", " c ", ""), 2))
    }

    @Test fun friendshipGrows() {
        assertEquals(listOf(1, 2, 5), listOf(0, 15, 999).map { RabbitMemory.levelFor(it) })
    }
}
