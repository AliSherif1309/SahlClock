package com.sahl.clock

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure-JVM helpers for Bedtime & Wind-Down schedule math.
 */
object BedtimeMath {
    const val MINUTES_PER_DAY = 24 * 60

    enum class SleepQuality { SHORT, OPTIMAL, EXTENDED }

    /** Total sleep duration in minutes between bedtime and wake time (wraps cleanly over midnight). */
    fun durationMinutes(bedHour: Int, bedMinute: Int, wakeHour: Int, wakeMinute: Int): Int {
        val bedTotal = bedHour.coerceIn(0, 23) * 60 + bedMinute.coerceIn(0, 59)
        val wakeTotal = wakeHour.coerceIn(0, 23) * 60 + wakeMinute.coerceIn(0, 59)
        val diff = (wakeTotal - bedTotal + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return if (diff == 0) MINUTES_PER_DAY else diff
    }

    fun durationParts(config: BedtimeConfig): Pair<Int, Int> {
        val total = durationMinutes(config.bedHour, config.bedMinute, config.wakeHour, config.wakeMinute)
        return (total / 60) to (total % 60)
    }

    fun quality(config: BedtimeConfig): SleepQuality {
        val mins = durationMinutes(config.bedHour, config.bedMinute, config.wakeHour, config.wakeMinute)
        return when {
            mins < 6 * 60 + 30 -> SleepQuality.SHORT
            mins <= 9 * 60 -> SleepQuality.OPTIMAL
            else -> SleepQuality.EXTENDED
        }
    }

    /** Returns (hour, minute) for the bedtime wind-down reminder before bedtime. */
    fun reminderTime(bedHour: Int, bedMinute: Int, beforeMinutes: Int): Pair<Int, Int> {
        val bedTotal = bedHour.coerceIn(0, 23) * 60 + bedMinute.coerceIn(0, 59)
        val remTotal = (bedTotal - beforeMinutes.coerceIn(0, 180) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return (remTotal / 60) to (remTotal % 60)
    }

    /** Computes the next exact epoch millis for the calm bedtime reminder, or null if disabled. */
    fun nextReminderEpochMillis(
        config: BedtimeConfig,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (!config.enabled) return null
        val (rh, rm) = reminderTime(config.bedHour, config.bedMinute, config.reminderMinutesBefore)
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val targetTime = LocalTime.of(rh, rm)
        val today = ZonedDateTime.of(now.toLocalDate(), targetTime, zone)
        val chosen = if (today.toInstant().toEpochMilli() > nowMs) today
        else ZonedDateTime.of(now.toLocalDate().plusDays(1), targetTime, zone)
        return chosen.toInstant().toEpochMilli()
    }

    /** Converts (hour, minute) to a 24-hour clock angle in degrees where 00:00 is top (-90°). */
    fun clockAngle24h(hour: Int, minute: Int): Float {
        val total = (hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)).toFloat()
        return (total / MINUTES_PER_DAY.toFloat()) * 360f - 90f
    }

    /** Sweep angle in degrees for the sleep arc on a 24-hour dial. */
    fun sweepAngle24h(config: BedtimeConfig): Float {
        val dur = durationMinutes(config.bedHour, config.bedMinute, config.wakeHour, config.wakeMinute)
        return (dur.toFloat() / MINUTES_PER_DAY.toFloat()) * 360f
    }
}
