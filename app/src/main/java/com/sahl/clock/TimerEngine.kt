package com.sahl.clock

/**
 * Pure state machine for multiple concurrent countdown timers.
 */
object TimerEngine {
    val PRESET_MINUTES = listOf(1, 5, 10, 15, 30)

    fun create(id: Long, label: String, durationMs: Long, nowMs: Long, autoStart: Boolean = true): TimerItem {
        val clamped = durationMs.coerceAtLeast(1_000L)
        return TimerItem(
            id = id,
            label = label.trim(),
            totalMs = clamped,
            remainingMs = clamped,
            endEpochMs = if (autoStart) nowMs + clamped else 0L,
            running = autoStart,
            finished = false,
            createdAtMs = nowMs,
        )
    }

    fun remainingAt(timer: TimerItem, nowMs: Long): Long = when {
        timer.finished -> 0L
        timer.running -> (timer.endEpochMs - nowMs).coerceAtLeast(0L)
        else -> timer.remainingMs.coerceAtLeast(0L)
    }

    fun isFinishedAt(timer: TimerItem, nowMs: Long): Boolean =
        timer.finished || (timer.running && nowMs >= timer.endEpochMs)

    fun progressAt(timer: TimerItem, nowMs: Long): Float {
        if (timer.totalMs <= 0L) return 1f
        val rem = remainingAt(timer, nowMs)
        return (rem.toFloat() / timer.totalMs.toFloat()).coerceIn(0f, 1f)
    }

    fun start(timer: TimerItem, nowMs: Long): TimerItem {
        val rem = if (timer.finished || timer.remainingMs <= 0L) timer.totalMs else timer.remainingMs
        return timer.copy(
            remainingMs = rem,
            endEpochMs = nowMs + rem,
            running = true,
            finished = false,
        )
    }

    fun pause(timer: TimerItem, nowMs: Long): TimerItem {
        if (!timer.running) return timer
        val rem = remainingAt(timer, nowMs)
        return timer.copy(
            remainingMs = rem,
            endEpochMs = 0L,
            running = false,
            finished = rem == 0L,
        )
    }

    fun reset(timer: TimerItem): TimerItem = timer.copy(
        remainingMs = timer.totalMs,
        endEpochMs = 0L,
        running = false,
        finished = false,
    )

    fun addMinute(timer: TimerItem, nowMs: Long): TimerItem {
        val addMs = 60_000L
        return if (timer.running) {
            val baseEnd = maxOf(timer.endEpochMs, nowMs)
            val newRem = baseEnd + addMs - nowMs
            timer.copy(
                totalMs = maxOf(timer.totalMs + addMs, newRem),
                remainingMs = newRem,
                endEpochMs = baseEnd + addMs,
                finished = false,
            )
        } else {
            val baseRem = if (timer.finished) 0L else timer.remainingMs
            val newRem = baseRem + addMs
            timer.copy(
                totalMs = maxOf(timer.totalMs, newRem),
                remainingMs = newRem,
                endEpochMs = 0L,
                finished = false,
            )
        }
    }

    fun markFinished(timer: TimerItem, nowMs: Long = 0L): TimerItem = timer.copy(
        remainingMs = 0L,
        endEpochMs = 0L,
        running = false,
        finished = true,
        finishedAtEpochMs = nowMs,
    )

    fun overtimeAt(timer: TimerItem, nowMs: Long): Long =
        if (timer.finished && timer.finishedAtEpochMs > 0L) (nowMs - timer.finishedAtEpochMs).coerceAtLeast(0L)
        else 0L
}
