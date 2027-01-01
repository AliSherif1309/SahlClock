package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PomodoroEngineTest {
    @Test
    fun fullCycleAdvancesThroughShortAndLongBreaks() {
        var s = PomodoroState(focusMinutes = 25, shortBreakMinutes = 5, longBreakMinutes = 15, roundsPerCycle = 4)
        s = PomodoroEngine.start(s, 0L)
        assertTrue(s.running)
        assertEquals(25 * 60_000L, PomodoroEngine.remainingAt(s, 0L))
        assertTrue(PomodoroEngine.isPhaseFinishedAt(s, 25 * 60_000L))

        // Round 1 Focus -> Short break
        s = PomodoroEngine.advancePhase(s, 25 * 60_000L, autoStart = false, creditFocus = true)
        assertEquals(PomodoroPhase.SHORT_BREAK, s.phase)
        assertEquals(1, s.completedFocusSessions)
        assertEquals(25, s.totalFocusMinutes)
        assertEquals(1, s.currentRound)

        // Short break -> Round 2 Focus
        s = PomodoroEngine.advancePhase(s, 30 * 60_000L)
        assertEquals(PomodoroPhase.FOCUS, s.phase)
        assertEquals(2, s.currentRound)

        // Round 2 -> Short -> Round 3 -> Short -> Round 4 -> Long break
        s = PomodoroEngine.advancePhase(s, 0L) // short 2
        s = PomodoroEngine.advancePhase(s, 0L) // focus 3
        s = PomodoroEngine.advancePhase(s, 0L) // short 3
        s = PomodoroEngine.advancePhase(s, 0L) // focus 4
        s = PomodoroEngine.advancePhase(s, 0L) // long break
        assertEquals(PomodoroPhase.LONG_BREAK, s.phase)
        assertEquals(4, s.completedFocusSessions)
        assertEquals(100, s.totalFocusMinutes)

        // Long break -> Round 1 Focus
        s = PomodoroEngine.advancePhase(s, 0L)
        assertEquals(PomodoroPhase.FOCUS, s.phase)
        assertEquals(1, s.currentRound)
    }

    @Test
    fun pauseResumeResetAndPresetsWork() {
        var s = PomodoroState()
        s = PomodoroEngine.start(s, 1_000L)
        s = PomodoroEngine.pause(s, 61_000L)
        assertFalse(s.running)
        assertEquals(24 * 60_000L, s.remainingMs)

        s = PomodoroEngine.resetPhase(s)
        assertEquals(25 * 60_000L, s.remainingMs)

        s = PomodoroEngine.applyPreset(s, 50, 10, 20)
        assertEquals(50, s.focusMinutes)
        assertEquals(10, s.shortBreakMinutes)
        assertEquals(20, s.longBreakMinutes)
        assertEquals(50 * 60_000L, s.remainingMs)
    }

    @Test
    fun jsonRoundTripPreservesState() {
        val orig = PomodoroState(
            focusMinutes = 50,
            shortBreakMinutes = 10,
            longBreakMinutes = 20,
            roundsPerCycle = 4,
            phase = PomodoroPhase.SHORT_BREAK,
            currentRound = 2,
            completedFocusSessions = 3,
            totalFocusMinutes = 150,
            remainingMs = 300_000L,
            endEpochMs = 999_000L,
            running = true,
        )
        val restored = PomodoroState.fromJson(orig.toJson())
        assertEquals(orig, restored)
    }
}
