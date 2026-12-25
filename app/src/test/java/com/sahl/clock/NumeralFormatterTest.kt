package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NumeralFormatterTest {
    @Test
    fun arabicAndWesternConversionIsIdempotent() {
        assertEquals("٠١٢٣٤٥٦٧٨٩", NumeralFormatter.formatDigits("0123456789", true))
        assertEquals("0123456789", NumeralFormatter.formatDigits("٠١٢٣٤٥٦٧٨٩", false))
        assertEquals("٠٦:٣٠", NumeralFormatter.formatDigits("06:30", true))
        assertEquals("06:30", NumeralFormatter.toAsciiDigits("٠٦:٣٠"))
    }

    @Test
    fun resolvesSystemPreference() {
        assertTrue(NumeralFormatter.resolveArabicIndic("system", "ar"))
        assertFalse(NumeralFormatter.resolveArabicIndic("system", "en"))
        assertTrue(NumeralFormatter.resolveArabicIndic("ar", "en"))
        assertFalse(NumeralFormatter.resolveArabicIndic("en", "ar"))
    }

    @Test
    fun formatsClockAndDurations() {
        assertEquals("7:05" to "AM", NumeralFormatter.formatClock(7, 5, false, false, "AM", "PM"))
        assertEquals("٠٧:٠٥" to "", NumeralFormatter.formatClock(7, 5, true, true, "ص", "م"))
        assertEquals("12:00" to "AM", NumeralFormatter.formatClock(0, 0, false, false, "AM", "PM"))
        assertEquals("12:30" to "PM", NumeralFormatter.formatClock(12, 30, false, false, "AM", "PM"))
        assertEquals("01:02:03", NumeralFormatter.formatDuration(3723_000L, false))
        assertEquals("٠٥:٠٠", NumeralFormatter.formatDuration(300_000L, true))
        assertEquals("01:12.45", NumeralFormatter.formatStopwatchFull(72_450L, false))
        assertEquals("٠١:١٢.٤٥", NumeralFormatter.formatStopwatchFull(72_450L, true))
    }
}
