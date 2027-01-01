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
        return if (fastest.splitMs == slowest.splitMs) -1 to -1
        else fastest.index to slowest.index
    }

    /** Returns elapsed milliseconds since the previous lap (or 0 if no laps yet and elapsed == 0). */
    fun currentLapElapsedAt(state: StopwatchState, nowMs: Long): Long {
        val total = elapsedAt(state, nowMs)
        val prevTotal = state.laps.firstOrNull()?.totalMs ?: 0L
        return (total - prevTotal).coerceAtLeast(0L)
    }

    /** Returns the arithmetic mean split time across [laps], or 0 if empty. */
    fun averageSplitMs(laps: List<LapItem>): Long {
        if (laps.isEmpty()) return 0L
        return laps.sumOf { it.splitMs } / laps.size
    }

    /** Formats a clean multi-line lap report suitable for sharing via Intent.ACTION_SEND. */
    fun formatShareText(
        state: StopwatchState,
        nowMs: Long,
        isArabic: Boolean,
        arabicNumerals: Boolean,
    ): String {
        val total = elapsedAt(state, nowMs)
        val avg = averageSplitMs(state.laps)
        val sb = StringBuilder()
        sb.appendLine(if (isArabic) "ساعة سهل — تقرير الجولات" else "Sahl Clock — Lap Report")
        sb.appendLine(
            (if (isArabic) "الإجمالي: " else "Total: ") + NumeralFormatter.formatStopwatchFull(total, arabicNumerals)
        )
        if (state.laps.isNotEmpty()) {
            sb.appendLine(
                (if (isArabic) "المتوسط: " else "Average: ") + NumeralFormatter.formatStopwatchFull(avg, arabicNumerals)
            )
            sb.appendLine()
            state.laps.sortedBy { it.index }.forEach { lap ->
                val idx = NumeralFormatter.formatDigits(lap.index.toString(), arabicNumerals)
                val split = NumeralFormatter.formatStopwatchFull(lap.splitMs, arabicNumerals)
                val tot = NumeralFormatter.formatStopwatchFull(lap.totalMs, arabicNumerals)
                if (isArabic) {
                    sb.appendLine("#$idx — الفاصل: $split | الإجمالي: $tot")
                } else {
                    sb.appendLine("#$idx — Split: $split | Total: $tot")
                }
            }
        }
        return sb.toString().trim()
    }
}
