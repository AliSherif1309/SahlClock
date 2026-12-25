package com.sahl.clock

/**
 * Pure state machine for the stopwatch with lap splits and fastest/slowest highlighting.
 */
object StopwatchEngine {
    fun elapsedAt(state: StopwatchState, nowMs: Long): Long =
        if (state.running) state.accumulatedMs + (nowMs - state.startEpochMs).coerceAtLeast(0L)
        else state.accumulatedMs.coerceAtLeast(0L)

    fun start(state: StopwatchState, nowMs: Long): StopwatchState =
        if (state.running) state
        else state.copy(running = true, startEpochMs = nowMs)

    fun pause(state: StopwatchState, nowMs: Long): StopwatchState =
        if (!state.running) state
        else state.copy(
            running = false,
            accumulatedMs = elapsedAt(state, nowMs),
            startEpochMs = 0L,
        )

    fun reset(): StopwatchState = StopwatchState()

    fun lap(state: StopwatchState, nowMs: Long): StopwatchState {
        if (!state.running) return state
        val total = elapsedAt(state, nowMs)
        val prevTotal = state.laps.firstOrNull()?.totalMs ?: 0L
        val split = (total - prevTotal).coerceAtLeast(0L)
        val nextIndex = state.laps.size + 1
        // Newest lap goes at the top of the list.
        return state.copy(laps = listOf(LapItem(nextIndex, split, total)) + state.laps)
    }

    /**
     * Returns (fastestLapIndex, slowestLapIndex) using LapItem.index.
     * Returns (-1, -1) when fewer than 2 laps exist or all splits are equal.
     */
    fun fastestAndSlowest(laps: List<LapItem>): Pair<Int, Int> {
        if (laps.size < 2) return -1 to -1
        var fastest = laps[0]
        var slowest = laps[0]
        for (i in 1 until laps.size) {
            val l = laps[i]
            if (l.splitMs < fastest.splitMs) fastest = l
            if (l.splitMs > slowest.splitMs) slowest = l
        }
        return if (fastest.splitMs == slowest.splitMs) -1 to -1
        else fastest.index to slowest.index
    }
}
