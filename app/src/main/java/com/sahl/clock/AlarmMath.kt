package com.sahl.clock

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure-JVM alarm calculation helpers for normal, repeating, snoozed, and Fajr-linked alarms.
 */
object AlarmMath {
    const val DEFAULT_FAJR_HOUR = 5
    const val DEFAULT_FAJR_MINUTE = 0

    fun dayBit(dayOfWeek: DayOfWeek): Int = when (dayOfWeek) {
        DayOfWeek.MONDAY -> AlarmItem.MON
        DayOfWeek.TUESDAY -> AlarmItem.TUE
        DayOfWeek.WEDNESDAY -> AlarmItem.WED
        DayOfWeek.THURSDAY -> AlarmItem.THU
        DayOfWeek.FRIDAY -> AlarmItem.FRI
        DayOfWeek.SATURDAY -> AlarmItem.SAT
        DayOfWeek.SUNDAY -> AlarmItem.SUN
    }

    /**
     * Computes the next exact epoch millisecond when [alarm] should trigger, or null if disabled.
     * Supports:
     * - active snooze override (`snoozedUntilMs > nowMs`)
     * - Fajr-linked alarms (`FAJR:-30`, `FAJR:-15`, `FAJR:0`) with optional SahlAdhan live times
     *   and graceful standalone fallback (05:00 local time)
     * - one-shot and weekday-repeating alarms
     */
    fun nextTriggerMillis(
        alarm: AlarmItem,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        fajrTodayMs: Long = 0L,
        fajrTomorrowMs: Long = 0L,
    ): Long? {
        if (!alarm.enabled) return null

        if (alarm.snoozedUntilMs > nowMs) {
            return alarm.snoozedUntilMs
        }

        if (alarm.isPrayerLinked) {
            return nextFajrTriggerMillis(alarm, nowMs, zone, fajrTodayMs, fajrTomorrowMs)
        }

        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = now.toLocalDate()
        val alarmTime = LocalTime.of(alarm.hour.coerceIn(0, 23), alarm.minute.coerceIn(0, 59))

        if (alarm.repeatDays == 0) {
            val candidateToday = ZonedDateTime.of(today, alarmTime, zone)
            val chosen = if (candidateToday.toInstant().toEpochMilli() > nowMs) {
                candidateToday
            } else {
                ZonedDateTime.of(today.plusDays(1), alarmTime, zone)
            }
            return chosen.toInstant().toEpochMilli()
        }

        for (dayOffset in 0..7) {
            val date = today.plusDays(dayOffset.toLong())
            val bit = dayBit(date.dayOfWeek)
            if ((alarm.repeatDays and bit) == 0) continue
            val candidate = ZonedDateTime.of(date, alarmTime, zone)
            val epoch = candidate.toInstant().toEpochMilli()
            if (epoch > nowMs) return epoch
        }
        return null
    }

    private fun nextFajrTriggerMillis(
        alarm: AlarmItem,
        nowMs: Long,
        zone: ZoneId,
        fajrTodayMs: Long,
        fajrTomorrowMs: Long,
    ): Long {
        val offsetMs = alarm.prayerOffsetMinutes().coerceIn(-120, 120) * 60_000L
        val nowDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

        val todayBase = if (fajrTodayMs > 0L) fajrTodayMs else defaultFajrEpoch(nowDate, zone)
        val tomorrowBase = if (fajrTomorrowMs > 0L) fajrTomorrowMs else defaultFajrEpoch(nowDate.plusDays(1), zone)

        val repeat = alarm.repeatDays
        val candidates = mutableListOf<Long>()
        val todayTarget = todayBase + offsetMs
        if (todayTarget > nowMs && (repeat == 0 || (repeat and dayBit(nowDate.dayOfWeek)) != 0)) {
            candidates += todayTarget
        }
        if (repeat == 0) {
            val tomorrowTarget = tomorrowBase + offsetMs
            if (tomorrowTarget > nowMs) candidates += tomorrowTarget
        } else {
            val timeOfTomorrow = Instant.ofEpochMilli(tomorrowBase).atZone(zone).toLocalTime()
            for (offsetDays in 1..7) {
                val d = nowDate.plusDays(offsetDays.toLong())
                if ((repeat and dayBit(d.dayOfWeek)) == 0) continue
                val base = if (offsetDays == 1) tomorrowBase else ZonedDateTime.of(d, timeOfTomorrow, zone).toInstant().toEpochMilli()
                val target = base + offsetMs
                if (target > nowMs) {
                    candidates += target
                    break
                }
            }
        }
        return candidates.minOrNull() ?: (tomorrowBase + offsetMs)
    }

    fun defaultFajrEpoch(date: LocalDate, zone: ZoneId): Long =
        ZonedDateTime.of(date, LocalTime.of(DEFAULT_FAJR_HOUR, DEFAULT_FAJR_MINUTE), zone)
            .toInstant()
            .toEpochMilli()

    /** Computes snooze trigger timestamp from [nowMs] and [snoozeMinutes] (clamped to 1..60m). */
    fun snoozeTriggerMillis(nowMs: Long, snoozeMinutes: Int): Long =
        nowMs + snoozeMinutes.coerceIn(1, 60) * 60_000L

    /** Returns the resolved local hour/minute for display (uses live Fajr if prayer-linked). */
    fun displayHourMinute(
        alarm: AlarmItem,
        zone: ZoneId = ZoneId.systemDefault(),
        fajrTodayMs: Long = 0L,
        fajrTomorrowMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Int, Int> {
        if (!alarm.isPrayerLinked) return alarm.hour to alarm.minute
        val trigger = nextFajrTriggerMillis(alarm.copy(enabled = true, snoozedUntilMs = 0L), nowMs, zone, fajrTodayMs, fajrTomorrowMs)
        val zdt = Instant.ofEpochMilli(trigger).atZone(zone)
        return zdt.hour to zdt.minute
    }

    /** Returns a human-readable repeat summary in EN or AR. */
    fun repeatSummary(daysMask: Int, isArabic: Boolean): String {
        val masked = daysMask and AlarmItem.ALL_DAYS
        if (masked == 0) return if (isArabic) "مرة واحدة" else "Once"
        if (masked == AlarmItem.ALL_DAYS) return if (isArabic) "يومياً" else "Every day"
        if (masked == AlarmItem.WEEKDAYS_MON_FRI) {
            return if (isArabic) "الإثنين – الجمعة" else "Mon–Fri"
        }
        if (masked == AlarmItem.WEEKDAYS_SUN_THU) {
            return if (isArabic) "الأحد – الخميس" else "Sun–Thu"
        }
        val weekendFriSat = AlarmItem.FRI or AlarmItem.SAT
        val weekendSatSun = AlarmItem.SAT or AlarmItem.SUN
        if (masked == weekendFriSat || masked == weekendSatSun) {
            return if (isArabic) "عطلة الأسبوع" else "Weekends"
        }
        val namesEn = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val namesAr = arrayOf("ن", "ث", "ر", "خ", "ج", "س", "ح")
        val names = if (isArabic) namesAr else namesEn
        return buildList {
            for (i in 0..6) {
                if ((masked and (1 shl i)) != 0) add(names[i])
            }
        }.joinToString(if (isArabic) "، " else ", ")
    }

    /** Finds the earliest enabled alarm and its trigger epoch millis. */
    fun findNextAlarm(
        alarms: List<AlarmItem>,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        fajrTodayMs: Long = 0L,
        fajrTomorrowMs: Long = 0L,
    ): Pair<AlarmItem, Long>? {
        var best: Pair<AlarmItem, Long>? = null
        for (alarm in alarms) {
            val trigger = nextTriggerMillis(alarm, nowMs, zone, fajrTodayMs, fajrTomorrowMs) ?: continue
            if (best == null || trigger < best.second) {
                best = alarm to trigger
            }
        }
        return best
    }

    /** Formats remaining time delta into hours & minutes breakdown (rounded up to nearest minute). */
    fun countdownParts(deltaMs: Long): Pair<Long, Long> {
        if (deltaMs <= 0L) return 0L to 0L
        val totalMinutes = (deltaMs + 59_999L) / 60_000L
        return (totalMinutes / 60L) to (totalMinutes % 60L)
    }
}
