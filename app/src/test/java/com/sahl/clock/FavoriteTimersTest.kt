package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteTimersTest {
    @Test
    fun defaultsIncludeTeaCoffeeAndFocus() {
        val en = FavoriteTimers.defaults(isArabic = false)
        assertEquals(3, en.size)
        assertEquals(listOf("Tea", "Coffee", "Focus"), en.map { it.name })
        assertEquals(listOf(180_000L, 300_000L, 1_500_000L), en.map { it.durationMs })

        val ar = FavoriteTimers.defaults(isArabic = true)
        assertEquals(listOf("شاي", "قهوة", "تركيز"), ar.map { it.name })
    }

    @Test
    fun addRemoveAndCreateTimer() {
        val base = FavoriteTimers.defaults(isArabic = false)
        val added = FavoriteTimers.add(base, " Stretch ", 10 * 60_000L, id = 2001L)
        assertEquals(4, added.size)
        assertEquals("Stretch", added.last().name)

        // Blank name ignored
        assertEquals(4, FavoriteTimers.add(added, "   ", 60_000L, id = 2002L).size)

        val timer = FavoriteTimers.toTimerItem(added.last(), nowMs = 5_000L)
        assertTrue(timer.running)
        assertEquals(600_000L, timer.totalMs)
        assertEquals(605_000L, timer.endEpochMs)

        val removed = FavoriteTimers.remove(added, 2001L)
        assertEquals(3, removed.size)
    }
}
