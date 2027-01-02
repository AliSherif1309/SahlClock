package com.sahl.clock

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure-JVM alarm calculation helpers for normal, repeating, snoozed, and all-prayer-linked alarms.
 */
object AlarmMath {
    const val DEFAULT_FAJR_HOUR = 5
    const val DEFAULT_FAJR_MINUTE = 0

    private val DEFAULT_PRAYER_TIMES = mapOf(
        PrayerAnchor.FAJR to (5 to 0),
        PrayerAnchor.SUNRISE to (6 to 20),
        PrayerAnchor.DHUHR to (12 to 15),
        PrayerAnchor.ASR to (15 to 35),
        PrayerAnchor.MAGHRIB to (18 to 10),
        PrayerAnchor.ISHA to (19 to 35),
    )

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
     * - all-prayer-linked alarms (`FAJR:-30`, `SUNRISE:0`, `DHUHR:-10`, `MAGHRIB:+15`, etc.)
     *   with optional SahlAdhan live times and graceful standalone fallback
     * - one-shot and weekday-repeating alarms
     */
    fun nextTriggerMillis(
        alarm: AlarmItem,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        fajrTodayMs: Long = 0L,
        fajrTomorrowMs: Long = 0L,
        prayerTodayMap: Map<String, Long> = emptyMap(),
        prayerTomorrowMap: Map<String, Long> = emptyMap(),
    ): Long? {
        if (!alarm.enabled) return null

        if (alarm.snoozedUntilMs > nowMs) {
            return alarm.snoozedUntilMs
        }

        // Honor "skip next" by advancing the effective reference past skipUntilMs.
        val effectiveNowMs = if (alarm.skipUntilMs > nowMs) alarm.skipUntilMs else nowMs

        val parsed = PrayerAnchor.parse(alarm.prayerAnchor)
        if (parsed != null) {
            val (prayer, offsetMin) = parsed
            val tToday = prayerTodayMap[prayer]?.takeIf { it > 0L }
                ?: if (prayer == PrayerAnchor.FAJR) fajrTodayMs else 0L
            val tTomorrow = prayerTomorrowMap[prayer]?.takeIf { it > 0L }
                ?: if (prayer == PrayerAnchor.FAJR) fajrTomorrowMs else 0L
            return nextPrayerTriggerMillis(
                prayer = prayer,
                offsetMinutes = offsetMin,
                repeatDays = alarm.repeatDays,
                nowMs = effectiveNowMs,
                zone = zone,
                prayerTodayMs = tToday,
                prayerTomorrowMs = tTomorrow,
                refTodayMs = nowMs,
            )
        }

        val now = Instant.ofEpochMilli(effectiveNowMs).atZone(zone)
        val today = now.toLocalDate()
        val alarmTime = LocalTime.of(alarm.hour.coerceIn(0, 23), alarm.minute.coerceIn(0, 59))

        if (alarm.repeatDays == 0) {
            val candidateToday = ZonedDateTime.of(today, alarmTime, zone)
            val chosen = if (candidateToday.toInstant().toEpochMilli() > effectiveNowMs) {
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
            if (epoch > effectiveNowMs) return epoch
        }
        return null
    }

    private fun nextPrayerTriggerMillis(
        prayer: String,
        offsetMinutes: Int,
        repeatDays: Int,
        nowMs: Long,
        zone: ZoneId,
        prayerTodayMs: Long,
        prayerTomorrowMs: Long,
        refTodayMs: Long = nowMs,
    ): Long {
        val offsetMs = offsetMinutes.coerceIn(PrayerAnchor.MIN_OFFSET, PrayerAnchor.MAX_OFFSET) * 60_000L
        val refDate = Instant.ofEpochMilli(refTodayMs).atZone(zone).toLocalDate()

        val todayBase = if (prayerTodayMs > 0L) prayerTodayMs else defaultPrayerEpoch(prayer, refDate, zone)
        val tomorrowBase = if (prayerTomorrowMs > 0L) prayerTomorrowMs else defaultPrayerEpoch(prayer, refDate.plusDays(1), zone)

        val candidates = mutableListOf<Long>()
        val todayTarget = todayBase + offsetMs
        if (todayTarget > nowMs && (repeatDays == 0 || (repeatDays and dayBit(refDate.dayOfWeek)) != 0)) {
            candidates += todayTarget
        }
        val timeOfTomorrow = Instant.ofEpochMilli(tomorrowBase).atZone(zone).toLocalTime()
        if (repeatDays == 0) {
            val tomorrowTarget = tomorrowBase + offsetMs
            if (tomorrowTarget > nowMs) {
                candidates += tomorrowTarget
            } else {
                // Edge case: negative offset crosses midnight (e.g. 00:15 - 30m = 23:45 prev day)
                // and today's 23:45 has already passed -> roll forward by another day.
                for (offsetDays in 2..3) {
                    val base = ZonedDateTime.of(refDate.plusDays(offsetDays.toLong()), timeOfTomorrow, zone)
                        .toInstant().toEpochMilli()
                    val target = base + offsetMs
                    if (target > nowMs) {
                        candidates += target
                        break
                    }
                }
            }
        } else {
            for (offsetDays in 1..8) {
                val d = refDate.plusDays(offsetDays.toLong())
                if ((repeatDays and dayBit(d.dayOfWeek)) == 0) continue
                val base = if (offsetDays == 1) tomorrowBase
                else ZonedDateTime.of(d, timeOfTomorrow, zone).toInstant().toEpochMilli()
                val target = base + offsetMs
                if (target > nowMs) {
                    candidates += target
                    break
                }
            }
        }
        return candidates.minOrNull() ?: (tomorrowBase + offsetMs)
    }

    /** Returns true if the alarm is still allowed to be snoozed based on maxSnoozes & snoozeCount. */
    fun canSnooze(alarm: AlarmItem): Boolean =
        alarm.maxSnoozes == 0 || (alarm.maxSnoozes > 0 && alarm.snoozeCount < alarm.maxSnoozes)

    /** Returns true if the alarm is currently skipping its next scheduled occurrence. */
    fun isSkippingNext(alarm: AlarmItem, nowMs: Long): Boolean = alarm.skipUntilMs > nowMs

    fun defaultPrayerEpoch(prayer: String, date: LocalDate, zone: ZoneId): Long {
        val (h, m) = DEFAULT_PRAYER_TIMES[prayer.uppercase()] ?: (DEFAULT_FAJR_HOUR to DEFAULT_FAJR_MINUTE)
        return ZonedDateTime.of(date, LocalTime.of(h, m), zone).toInstant().toEpochMilli()
    }

    fun defaultFajrEpoch(date: LocalDate, zone: ZoneId): Long =
        defaultPrayerEpoch(PrayerAnchor.FAJR, date, zone)

    /** Computes snooze trigger timestamp from [nowMs] and [snoozeMinutes] (clamped to 1..60m). */
    fun snoozeTriggerMillis(nowMs: Long, snoozeMinutes: Int): Long =
        nowMs + snoozeMinutes.coerceIn(1, 60) * 60_000L

    /** Returns the resolved local hour/minute for display (uses live prayer times if linked). */
    fun displayHourMinute(
        alarm: AlarmItem,
        zone: ZoneId = ZoneId.systemDefault(),
        fajrTodayMs: Long = 0L,
        fajrTomorrowMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
        prayerTodayMap: Map<String, Long> = emptyMap(),
        prayerTomorrowMap: Map<String, Long> = emptyMap(),
    ): Pair<Int, Int> {
        if (!alarm.isPrayerLinked) return alarm.hour to alarm.minute
        val trigger = nextTriggerMillis(
            alarm = alarm.copy(enabled = true, snoozedUntilMs = 0L),
            nowMs = nowMs,
            zone = zone,
            fajrTodayMs = fajrTodayMs,
            fajrTomorrowMs = fajrTomorrowMs,
            prayerTodayMap = prayerTodayMap,
            prayerTomorrowMap = prayerTomorrowMap,
        ) ?: return alarm.hour to alarm.minute
        val zdt = Instant.ofEpochMilli(trigger).atZone(zone)
        return zdt.hour to zdt.minute
    }

    /** Formats signed offset minutes like "-30", "+15", "0". */
    fun formatOffsetSigned(offsetMinutes: Int): String = when {
        offsetMinutes > 0 -> "+$offsetMinutes"
        else -> offsetMinutes.toString()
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
        prayerTodayMap: Map<String, Long> = emptyMap(),
        prayerTomorrowMap: Map<String, Long> = emptyMap(),
    ): Pair<AlarmItem, Long>? {
        var best: Pair<AlarmItem, Long>? = null
        for (alarm in alarms) {
            val trigger = nextTriggerMillis(
                alarm = alarm,
                nowMs = nowMs,
                zone = zone,
                fajrTodayMs = fajrTodayMs,
                fajrTomorrowMs = fajrTomorrowMs,
                prayerTodayMap = prayerTodayMap,
                prayerTomorrowMap = prayerTomorrowMap,
            ) ?: continue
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
