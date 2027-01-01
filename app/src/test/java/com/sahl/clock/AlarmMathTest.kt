package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmMathTest {
    private val zone: ZoneId = ZoneId.of("UTC")

    private fun ms(date: String, time: String): Long =
        ZonedDateTime.of(LocalDate.parse(date), LocalTime.parse(time), zone).toInstant().toEpochMilli()

    @Test
    fun disabledAlarmReturnsNull() {
        val alarm = AlarmItem(id = 1, hour = 7, minute = 0, enabled = false)
        assertNull(AlarmMath.nextTriggerMillis(alarm, ms("2026-06-01", "06:00"), zone))
    }

    @Test
    fun oneShotAlarmTodayOrTomorrow() {
        val alarm = AlarmItem(id = 1, hour = 7, minute = 30, repeatDays = 0, enabled = true)
        assertEquals(ms("2026-06-01", "07:30"), AlarmMath.nextTriggerMillis(alarm, ms("2026-06-01", "06:00"), zone))
        assertEquals(ms("2026-06-02", "07:30"), AlarmMath.nextTriggerMillis(alarm, ms("2026-06-01", "07:30"), zone))
        assertEquals(ms("2026-06-02", "07:30"), AlarmMath.nextTriggerMillis(alarm, ms("2026-06-01", "09:15"), zone))
    }

    @Test
    fun repeatWeekdaysSkipsWeekend() {
        // 2026-06-05 is Friday
        val alarm = AlarmItem(
            id = 2, hour = 6, minute = 45,
            repeatDays = AlarmItem.WEEKDAYS_MON_FRI,
            enabled = true,
        )
        // Friday after 06:45 -> skips Sat/Sun -> Monday 2026-06-08
        assertEquals(ms("2026-06-08", "06:45"), AlarmMath.nextTriggerMillis(alarm, ms("2026-06-05", "08:00"), zone))
        // Friday before 06:45 -> Friday 2026-06-05
        assertEquals(ms("2026-06-05", "06:45"), AlarmMath.nextTriggerMillis(alarm, ms("2026-06-05", "06:00"), zone))
    }

    @Test
    fun repeatSpecificDays() {
        // 2026-06-01 is Monday
        val alarm = AlarmItem(id = 3, hour = 9, minute = 0, repeatDays = AlarmItem.WED or AlarmItem.FRI, enabled = true)
        assertEquals(ms("2026-06-03", "09:00"), AlarmMath.nextTriggerMillis(alarm, ms("2026-06-01", "10:00"), zone))
        assertEquals(ms("2026-06-05", "09:00"), AlarmMath.nextTriggerMillis(alarm, ms("2026-06-03", "09:01"), zone))
    }

    @Test
    fun snoozeOverridesSchedule() {
        val now = ms("2026-06-01", "07:00")
        val snoozed = AlarmMath.snoozeTriggerMillis(now, 10)
        val alarm = AlarmItem(id = 4, hour = 7, minute = 0, snoozedUntilMs = snoozed, enabled = true)
        assertEquals(ms("2026-06-01", "07:10"), AlarmMath.nextTriggerMillis(alarm, now, zone))
    }

    @Test
    fun fajrLinkedWithLiveUnionTimes() {
        val fajrToday = ms("2026-06-01", "04:42")
        val fajrTomorrow = ms("2026-06-02", "04:41")
        val before30 = AlarmItem(id = 5, hour = 5, minute = 0, prayerAnchor = "FAJR:-30", repeatDays = AlarmItem.ALL_DAYS)
        val before15 = AlarmItem(id = 6, hour = 5, minute = 0, prayerAnchor = "FAJR:-15", repeatDays = AlarmItem.ALL_DAYS)
        val atFajr = AlarmItem(id = 7, hour = 5, minute = 0, prayerAnchor = "FAJR:0", repeatDays = AlarmItem.ALL_DAYS)

        assertEquals(ms("2026-06-01", "04:12"), AlarmMath.nextTriggerMillis(before30, ms("2026-06-01", "03:00"), zone, fajrToday, fajrTomorrow))
        assertEquals(ms("2026-06-01", "04:27"), AlarmMath.nextTriggerMillis(before15, ms("2026-06-01", "03:00"), zone, fajrToday, fajrTomorrow))
        assertEquals(ms("2026-06-01", "04:42"), AlarmMath.nextTriggerMillis(atFajr, ms("2026-06-01", "03:00"), zone, fajrToday, fajrTomorrow))
        // After today's Fajr -> rolls to tomorrow's Fajr - 30m
        assertEquals(ms("2026-06-02", "04:11"), AlarmMath.nextTriggerMillis(before30, ms("2026-06-01", "04:30"), zone, fajrToday, fajrTomorrow))
    }

    @Test
    fun fajrLinkedFallbackUsesDefault0500() {
        val before15 = AlarmItem(id = 8, hour = 5, minute = 0, prayerAnchor = "FAJR:-15")
        val next = AlarmMath.nextTriggerMillis(before15, ms("2026-06-01", "03:00"), zone, 0L, 0L)
        assertNotNull(next)
        assertEquals(LocalDateTime.of(2026, 6, 1, 4, 45), Instant.ofEpochMilli(next!!).atZone(zone).toLocalDateTime())
    }

    @Test
    fun repeatSummariesBilingual() {
        assertEquals("Once", AlarmMath.repeatSummary(0, false))
        assertEquals("مرة واحدة", AlarmMath.repeatSummary(0, true))
        assertEquals("Every day", AlarmMath.repeatSummary(AlarmItem.ALL_DAYS, false))
        assertEquals("يومياً", AlarmMath.repeatSummary(AlarmItem.ALL_DAYS, true))
        assertEquals("Weekends", AlarmMath.repeatSummary(AlarmItem.FRI or AlarmItem.SAT, false))
        assertEquals("عطلة الأسبوع", AlarmMath.repeatSummary(AlarmItem.FRI or AlarmItem.SAT, true))
    }

    @Test
    fun findNextAlarmPicksEarliest() {
        val a1 = AlarmItem(id = 1, hour = 8, minute = 0)
        val a2 = AlarmItem(id = 2, hour = 6, minute = 15)
        val a3 = AlarmItem(id = 3, hour = 5, minute = 0, enabled = false)
        val next = AlarmMath.findNextAlarm(listOf(a1, a2, a3), ms("2026-06-01", "05:30"), zone)
        assertEquals(2L, next?.first?.id)
        assertEquals(ms("2026-06-01", "06:15"), next?.second)
    }

    @Test
    fun countdownPartsRoundsUpPartialMinute() {
        assertEquals(1L to 30L, AlarmMath.countdownParts(90 * 60_000L))
        assertEquals(0L to 1L, AlarmMath.countdownParts(15_000L))
        assertEquals(0L to 0L, AlarmMath.countdownParts(0L))
    }

    @Test
    fun allSixPrayersSupportOffsetsAndClamping() {
        val todayMap = mapOf(
            PrayerAnchor.FAJR to ms("2026-06-01", "04:40"),
            PrayerAnchor.SUNRISE to ms("2026-06-01", "06:05"),
            PrayerAnchor.DHUHR to ms("2026-06-01", "12:15"),
            PrayerAnchor.ASR to ms("2026-06-01", "15:45"),
            PrayerAnchor.MAGHRIB to ms("2026-06-01", "18:20"),
            PrayerAnchor.ISHA to ms("2026-06-01", "19:50"),
        )
        val maghribPlus15 = AlarmItem(id = 20, hour = 0, minute = 0, prayerAnchor = PrayerAnchor.format(PrayerAnchor.MAGHRIB, 15))
        val dhuhrMinus20 = AlarmItem(id = 21, hour = 0, minute = 0, prayerAnchor = PrayerAnchor.format(PrayerAnchor.DHUHR, -20))
        val ishaClamped = AlarmItem(id = 22, hour = 0, minute = 0, prayerAnchor = PrayerAnchor.format(PrayerAnchor.ISHA, 95))

        assertEquals(ms("2026-06-01", "18:35"), AlarmMath.nextTriggerMillis(maghribPlus15, ms("2026-06-01", "12:00"), zone, prayerTodayMap = todayMap))
        assertEquals(ms("2026-06-01", "11:55"), AlarmMath.nextTriggerMillis(dhuhrMinus20, ms("2026-06-01", "09:00"), zone, prayerTodayMap = todayMap))
        assertEquals("ISHA:60", ishaClamped.prayerAnchor)
        assertEquals(ms("2026-06-01", "20:50"), AlarmMath.nextTriggerMillis(ishaClamped, ms("2026-06-01", "12:00"), zone, prayerTodayMap = todayMap))
    }

    @Test
    fun skipUntilAdvancesNormalAndPrayerAlarms() {
        val now = ms("2026-06-01", "06:00") // Monday
        val todayAlarmMs = ms("2026-06-01", "07:00")
        val daily = AlarmItem(id = 30, hour = 7, minute = 0, repeatDays = AlarmItem.ALL_DAYS, skipUntilMs = todayAlarmMs)
        assertEquals(true, AlarmMath.isSkippingNext(daily, now))
        assertEquals(false, AlarmMath.isSkippingNext(daily, todayAlarmMs + 1_000L))
        assertEquals(ms("2026-06-02", "07:00"), AlarmMath.nextTriggerMillis(daily, now, zone))

        val fajrToday = ms("2026-06-01", "04:40")
        val fajrTomorrow = ms("2026-06-02", "04:41")
        val fajrAlarm = AlarmItem(id = 31, hour = 0, minute = 0, prayerAnchor = "FAJR:0", repeatDays = AlarmItem.ALL_DAYS, skipUntilMs = fajrToday)
        assertEquals(
            fajrTomorrow,
            AlarmMath.nextTriggerMillis(fajrAlarm, ms("2026-06-01", "03:00"), zone, fajrTodayMs = fajrToday, fajrTomorrowMs = fajrTomorrow),
        )
    }

    @Test
    fun canSnoozeEnforcesMaxSnoozes() {
        assertEquals(true, AlarmMath.canSnooze(AlarmItem(id = 1, hour = 7, minute = 0, maxSnoozes = 0, snoozeCount = 5)))
        assertEquals(false, AlarmMath.canSnooze(AlarmItem(id = 1, hour = 7, minute = 0, maxSnoozes = -1, snoozeCount = 0)))
        assertEquals(true, AlarmMath.canSnooze(AlarmItem(id = 1, hour = 7, minute = 0, maxSnoozes = 1, snoozeCount = 0)))
        assertEquals(false, AlarmMath.canSnooze(AlarmItem(id = 1, hour = 7, minute = 0, maxSnoozes = 1, snoozeCount = 1)))
        assertEquals(true, AlarmMath.canSnooze(AlarmItem(id = 1, hour = 7, minute = 0, maxSnoozes = 2, snoozeCount = 1)))
        assertEquals(false, AlarmMath.canSnooze(AlarmItem(id = 1, hour = 7, minute = 0, maxSnoozes = 2, snoozeCount = 2)))
    }

    @Test
    fun alarmItemJsonRoundTripIncludesNewFields() {
        val orig = AlarmItem(
            id = 99L,
            hour = 6,
            minute = 15,
            repeatDays = AlarmItem.ALL_DAYS,
            label = "Fajr",
            challengeType = AlarmItem.CHALLENGE_MEMORY,
            challengeLevel = AlarmItem.LEVEL_MEDIUM,
            maxSnoozes = 2,
            snoozeCount = 1,
            skipUntilMs = 1_700_000_000_000L,
            challengeCount = 3,
        )
        val restored = AlarmItem.fromJson(orig.toJson())
        assertEquals(orig.challengeType, restored.challengeType)
        assertEquals(orig.hasChallenge(), true)
        assertEquals(orig.maxSnoozes, restored.maxSnoozes)
        assertEquals(orig.snoozeCount, restored.snoozeCount)
        assertEquals(orig.skipUntilMs, restored.skipUntilMs)
        assertEquals(orig.challengeCount, restored.challengeCount)
    }
}
