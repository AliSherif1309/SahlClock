package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerStopwatchTest {
    @Test
    fun timerLifecycleAndProgress() {
        val t0 = TimerEngine.create(id = 1, label = "Tea", durationMs = 300_000L, nowMs = 1_000L, autoStart = true)
        assertTrue(t0.running)
        assertEquals(300_000L, TimerEngine.remainingAt(t0, 1_000L))
        assertEquals(1f, TimerEngine.progressAt(t0, 1_000L), 0.001f)

        assertEquals(150_000L, TimerEngine.remainingAt(t0, 151_000L))
        assertEquals(0.5f, TimerEngine.progressAt(t0, 151_000L), 0.001f)

        val paused = TimerEngine.pause(t0, 151_000L)
        assertFalse(paused.running)
        assertEquals(150_000L, TimerEngine.remainingAt(paused, 999_000L))

        val boosted = TimerEngine.addMinute(paused, 999_000L)
        assertEquals(210_000L, TimerEngine.remainingAt(boosted, 999_000L))

        val resumed = TimerEngine.start(boosted, 1_000_000L)
        assertTrue(resumed.running)
        assertTrue(TimerEngine.isFinishedAt(resumed, 1_210_000L))

        val reset = TimerEngine.reset(resumed)
        assertFalse(reset.running)
        assertFalse(reset.finished)
        assertEquals(300_000L, reset.remainingMs)
    }

    @Test
    fun multipleConcurrentTimersAreIndependent() {
        val a = TimerEngine.create(id = 1, label = "A", durationMs = 60_000L, nowMs = 0L)
        val b = TimerEngine.create(id = 2, label = "B", durationMs = 120_000L, nowMs = 0L)
        val bPaused = TimerEngine.pause(b, 30_000L)
        assertEquals(30_000L, TimerEngine.remainingAt(a, 30_000L))
        assertTrue(TimerEngine.isFinishedAt(a, 60_000L))
        assertFalse(TimerEngine.isFinishedAt(bPaused, 60_000L))
        assertEquals(90_000L, TimerEngine.remainingAt(bPaused, 60_000L))
    }

    @Test
    fun stopwatchLapsAndFastestSlowest() {
        var sw = StopwatchEngine.reset()
        assertEquals(0L, StopwatchEngine.elapsedAt(sw, 5_000L))

        sw = StopwatchEngine.start(sw, 1_000L)
        assertEquals(4_000L, StopwatchEngine.elapsedAt(sw, 5_000L))

        // Lap 1: split 5000ms
        sw = StopwatchEngine.lap(sw, 6_000L)
        assertEquals(1, sw.laps.size)
        assertEquals(-1 to -1, StopwatchEngine.fastestAndSlowest(sw.laps))

        // Lap 2: split 2500ms (fastest)
        sw = StopwatchEngine.lap(sw, 8_500L)
        // Lap 3: split 7000ms (slowest)
        sw = StopwatchEngine.lap(sw, 15_500L)

        assertEquals(3, sw.laps.size)
        assertEquals(2 to 3, StopwatchEngine.fastestAndSlowest(sw.laps))
        assertEquals(7_000L, sw.laps.first().splitMs)
        assertEquals(14_500L, sw.laps.first().totalMs)

        sw = StopwatchEngine.pause(sw, 16_000L)
        assertFalse(sw.running)
        assertEquals(15_000L, StopwatchEngine.elapsedAt(sw, 99_000L))

        sw = StopwatchEngine.reset()
        assertEquals(0L, sw.accumulatedMs)
        assertTrue(sw.laps.isEmpty())
    }

    @Test
    fun timerOvertimeTracksElapsedSinceFinished() {
        val t0 = TimerEngine.create(id = 7, label = "Eggs", durationMs = 60_000L, nowMs = 0L)
        assertEquals(0L, TimerEngine.overtimeAt(t0, 65_000L))
        val finished = TimerEngine.markFinished(t0, nowMs = 60_000L)
        assertEquals(60_000L, finished.finishedAtEpochMs)
        assertEquals(14_000L, TimerEngine.overtimeAt(finished, 74_000L))
        assertEquals(0L, TimerEngine.overtimeAt(finished, 50_000L))
    }

    @Test
    fun stopwatchCurrentLapAverageAndShareText() {
        var sw = StopwatchEngine.start(StopwatchEngine.reset(), 0L)
        sw = StopwatchEngine.lap(sw, 4_000L) // lap 1 = 4s
        sw = StopwatchEngine.lap(sw, 10_000L) // lap 2 = 6s
        assertEquals(3_000L, StopwatchEngine.currentLapElapsedAt(sw, 13_000L))
        assertEquals(5_000L, StopwatchEngine.averageSplitMs(sw.laps))

        val en = StopwatchEngine.formatShareText(sw, 13_000L, isArabic = false, arabicNumerals = false)
        assertTrue(en.contains("Sahl Clock"))
        assertTrue(en.contains("#1"))
        assertTrue(en.contains("#2"))
        assertTrue(en.contains("Average"))

        val ar = StopwatchEngine.formatShareText(sw, 13_000L, isArabic = true, arabicNumerals = true)
        assertTrue(ar.contains("ساعة سهل"))
        assertTrue(ar.contains("المتوسط"))
    }
}
