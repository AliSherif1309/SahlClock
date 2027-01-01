package com.sahl.clock

import org.json.JSONObject

enum class PomodoroPhase {
    FOCUS,
    SHORT_BREAK,
    LONG_BREAK;

    companion object {
        fun fromName(name: String): PomodoroPhase =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: FOCUS
    }
}

data class PomodoroState(
    val focusMinutes: Int = 25,
    val shortBreakMinutes: Int = 5,
    val longBreakMinutes: Int = 15,
    val roundsPerCycle: Int = 4,
    val phase: PomodoroPhase = PomodoroPhase.FOCUS,
    val currentRound: Int = 1,
    val completedFocusSessions: Int = 0,
    val totalFocusMinutes: Int = 0,
    val remainingMs: Long = 25 * 60_000L,
    val endEpochMs: Long = 0L,
    val running: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("focusMinutes", focusMinutes)
        put("shortBreakMinutes", shortBreakMinutes)
        put("longBreakMinutes", longBreakMinutes)
        put("roundsPerCycle", roundsPerCycle)
        put("phase", phase.name)
        put("currentRound", currentRound)
        put("completedFocusSessions", completedFocusSessions)
        put("totalFocusMinutes", totalFocusMinutes)
        put("remainingMs", remainingMs)
        put("endEpochMs", endEpochMs)
        put("running", running)
    }

    companion object {
        fun fromJson(o: JSONObject): PomodoroState {
            val focusMin = o.optInt("focusMinutes", 25).coerceIn(1, 120)
            val shortMin = o.optInt("shortBreakMinutes", 5).coerceIn(1, 60)
            val longMin = o.optInt("longBreakMinutes", 15).coerceIn(1, 90)
            val rounds = o.optInt("roundsPerCycle", 4).coerceIn(2, 8)
            val phase = PomodoroPhase.fromName(o.optString("phase", PomodoroPhase.FOCUS.name))
            return PomodoroState(
                focusMinutes = focusMin,
                shortBreakMinutes = shortMin,
                longBreakMinutes = longMin,
                roundsPerCycle = rounds,
                phase = phase,
                currentRound = o.optInt("currentRound", 1).coerceIn(1, rounds),
                completedFocusSessions = o.optInt("completedFocusSessions", 0).coerceAtLeast(0),
                totalFocusMinutes = o.optInt("totalFocusMinutes", 0).coerceAtLeast(0),
                remainingMs = o.optLong("remainingMs", focusMin * 60_000L).coerceAtLeast(0L),
                endEpochMs = o.optLong("endEpochMs", 0L),
                running = o.optBoolean("running", false),
            )
        }
    }
}

/**
 * Pure-JVM Pomodoro focus state machine.
 */
object PomodoroEngine {
    fun phaseDurationMs(state: PomodoroState, phase: PomodoroPhase = state.phase): Long = when (phase) {
        PomodoroPhase.FOCUS -> state.focusMinutes.coerceIn(1, 120) * 60_000L
        PomodoroPhase.SHORT_BREAK -> state.shortBreakMinutes.coerceIn(1, 60) * 60_000L
        PomodoroPhase.LONG_BREAK -> state.longBreakMinutes.coerceIn(1, 90) * 60_000L
    }

    fun remainingAt(state: PomodoroState, nowMs: Long): Long =
        if (state.running) (state.endEpochMs - nowMs).coerceAtLeast(0L)
        else state.remainingMs.coerceAtLeast(0L)

    fun progressAt(state: PomodoroState, nowMs: Long): Float {
        val total = phaseDurationMs(state).coerceAtLeast(1_000L)
        return (remainingAt(state, nowMs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    fun isPhaseFinishedAt(state: PomodoroState, nowMs: Long): Boolean =
        state.running && nowMs >= state.endEpochMs

    fun start(state: PomodoroState, nowMs: Long): PomodoroState {
        if (state.running) return state
        val rem = if (state.remainingMs <= 0L) phaseDurationMs(state) else state.remainingMs
        return state.copy(
            remainingMs = rem,
            endEpochMs = nowMs + rem,
            running = true,
        )
    }

    fun pause(state: PomodoroState, nowMs: Long): PomodoroState {
        if (!state.running) return state
        return state.copy(
            remainingMs = remainingAt(state, nowMs),
            endEpochMs = 0L,
            running = false,
        )
    }

    fun resetPhase(state: PomodoroState): PomodoroState = state.copy(
        remainingMs = phaseDurationMs(state),
        endEpochMs = 0L,
        running = false,
    )

    fun resetAll(state: PomodoroState): PomodoroState = state.copy(
        phase = PomodoroPhase.FOCUS,
        currentRound = 1,
        remainingMs = state.focusMinutes.coerceIn(1, 120) * 60_000L,
        endEpochMs = 0L,
        running = false,
    )

    /**
     * Advances to the next Pomodoro phase.
     * - Completing FOCUS increments completedFocusSessions & totalFocusMinutes (when [creditFocus] is true)
     *   and moves to LONG_BREAK after `roundsPerCycle` focus rounds, else SHORT_BREAK.
     * - Completing SHORT_BREAK advances currentRound and moves to FOCUS.
     * - Completing LONG_BREAK resets currentRound to 1 and moves to FOCUS.
     */
    fun advancePhase(
        state: PomodoroState,
        nowMs: Long,
        autoStart: Boolean = false,
        creditFocus: Boolean = true,
    ): PomodoroState {
        val nextPhase: PomodoroPhase
        val nextRound: Int
        var completed = state.completedFocusSessions
        var focusMins = state.totalFocusMinutes

        when (state.phase) {
            PomodoroPhase.FOCUS -> {
                if (creditFocus) {
                    completed += 1
                    focusMins += state.focusMinutes
                }
                if (state.currentRound >= state.roundsPerCycle) {
                    nextPhase = PomodoroPhase.LONG_BREAK
                    nextRound = state.roundsPerCycle
                } else {
                    nextPhase = PomodoroPhase.SHORT_BREAK
                    nextRound = state.currentRound
                }
            }

            PomodoroPhase.SHORT_BREAK -> {
                nextPhase = PomodoroPhase.FOCUS
                nextRound = (state.currentRound + 1).coerceAtMost(state.roundsPerCycle)
            }

            PomodoroPhase.LONG_BREAK -> {
                nextPhase = PomodoroPhase.FOCUS
                nextRound = 1
            }
        }

        val dur = phaseDurationMs(state, nextPhase)
        return state.copy(
            phase = nextPhase,
            currentRound = nextRound,
            completedFocusSessions = completed,
            totalFocusMinutes = focusMins,
            remainingMs = dur,
            endEpochMs = if (autoStart) nowMs + dur else 0L,
            running = autoStart,
        )
    }

    fun applyPreset(state: PomodoroState, focusMin: Int, shortMin: Int, longMin: Int): PomodoroState {
        val f = focusMin.coerceIn(1, 120)
        val s = shortMin.coerceIn(1, 60)
        val l = longMin.coerceIn(1, 90)
        return state.copy(
            focusMinutes = f,
            shortBreakMinutes = s,
            longBreakMinutes = l,
            phase = PomodoroPhase.FOCUS,
            currentRound = 1,
            remainingMs = f * 60_000L,
            endEpochMs = 0L,
            running = false,
        )
    }
}
