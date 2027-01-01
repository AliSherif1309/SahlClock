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

    @Test
    fun sleepCycleOptionsCalculateWithLatencyAndMidnightWrap() {
        val opts = BedtimeMath.sleepCycleOptionsFromBedtime(23, 0)
        assertEquals(3, opts.size)
        // 4 cycles (6h) + 15m latency = 23:00 + 6:15 = 05:15
        assertEquals(4, opts[0].cycles)
        assertEquals(5, opts[0].wakeHour)
        assertEquals(15, opts[0].wakeMinute)
        // 5 cycles (7.5h) + 15m latency = 23:00 + 7:45 = 06:45
        assertEquals(5, opts[1].cycles)
        assertEquals(6, opts[1].wakeHour)
        assertEquals(45, opts[1].wakeMinute)
        // 6 cycles (9h) + 15m latency = 23:00 + 9:15 = 08:15
        assertEquals(6, opts[2].cycles)
        assertEquals(8, opts[2].wakeHour)
        assertEquals(15, opts[2].wakeMinute)
    }

    @Test
    fun cycleCountApproxSubtractsLatency() {
        val fiveCycles = BedtimeConfig(23, 0, 6, 45) // 465m - 15m = 450m = 5.0 cycles
        assertEquals(5.0, BedtimeMath.cycleCountApprox(fiveCycles), 0.01)
    }
}
