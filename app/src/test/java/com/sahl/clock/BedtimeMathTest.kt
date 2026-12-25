package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class BedtimeMathTest {
    private val zone: ZoneId = ZoneId.of("UTC")

    private fun ms(date: String, time: String): Long =
        ZonedDateTime.of(LocalDate.parse(date), LocalTime.parse(time), zone).toInstant().toEpochMilli()

    @Test
    fun durationWrapsOverMidnight() {
        assertEquals(450, BedtimeMath.durationMinutes(23, 0, 6, 30)) // 7h 30m
        assertEquals(480, BedtimeMath.durationMinutes(22, 30, 6, 30)) // 8h 0m
        assertEquals(360, BedtimeMath.durationMinutes(1, 0, 7, 0)) // 6h 0m
        assertEquals(24 * 60, BedtimeMath.durationMinutes(7, 0, 7, 0))
    }

    @Test
    fun qualityClassifiesSleepDuration() {
        assertEquals(BedtimeMath.SleepQuality.SHORT, BedtimeMath.quality(BedtimeConfig(1, 0, 6, 0)))
        assertEquals(BedtimeMath.SleepQuality.OPTIMAL, BedtimeMath.quality(BedtimeConfig(23, 0, 6, 30)))
        assertEquals(BedtimeMath.SleepQuality.EXTENDED, BedtimeMath.quality(BedtimeConfig(21, 0, 7, 30)))
    }

    @Test
    fun reminderTimeWrapsBeforeMidnight() {
        assertEquals(22 to 30, BedtimeMath.reminderTime(23, 0, 30))
        assertEquals(23 to 45, BedtimeMath.reminderTime(0, 15, 30))
        assertEquals(23 to 0, BedtimeMath.reminderTime(0, 0, 60))
    }

    @Test
    fun nextReminderEpochSchedulesTodayOrTomorrow() {
        val disabled = BedtimeConfig(23, 0, 6, 30, enabled = false, reminderMinutesBefore = 30)
        assertNull(BedtimeMath.nextReminderEpochMillis(disabled, ms("2026-06-01", "20:00"), zone))

        val enabled = BedtimeConfig(23, 0, 6, 30, enabled = true, reminderMinutesBefore = 30)
        assertEquals(ms("2026-06-01", "22:30"), BedtimeMath.nextReminderEpochMillis(enabled, ms("2026-06-01", "21:00"), zone))
        assertEquals(ms("2026-06-02", "22:30"), BedtimeMath.nextReminderEpochMillis(enabled, ms("2026-06-01", "22:45"), zone))
    }
}
