package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WorldCitiesTest {
    @Test
    fun expandedCatalogSearchesInEnglishAndArabic() {
        assertTrue(WorldCities.search("jeddah").any { it.id == "jeddah" })
        assertTrue(WorldCities.search("جدة").any { it.id == "jeddah" })
        assertTrue(WorldCities.search("tokyo").any { it.id == "tokyo" })
        assertTrue(WorldCities.search("بوينس").any { it.id == "buenosaires" })
        assertTrue(WorldCities.search("auckland").any { it.id == "auckland" })
        assertTrue(WorldCities.search("zurich").any { it.id == "zurich" })
        assertTrue(WorldCities.all.size >= 68)
    }

    @Test
    fun businessHoursCoversNineThroughSeventeen() {
        val z = ZoneId.of("UTC")
        assertFalse(WorldCities.isBusinessHours(ZonedDateTime.of(LocalDate.of(2026, 6, 1), LocalTime.of(8, 59), z)))
        assertTrue(WorldCities.isBusinessHours(ZonedDateTime.of(LocalDate.of(2026, 6, 1), LocalTime.of(9, 0), z)))
        assertTrue(WorldCities.isBusinessHours(ZonedDateTime.of(LocalDate.of(2026, 6, 1), LocalTime.of(17, 59), z)))
        assertFalse(WorldCities.isBusinessHours(ZonedDateTime.of(LocalDate.of(2026, 6, 1), LocalTime.of(18, 0), z)))
    }

    @Test
    fun dayDeltaDetectsYesterdayTodayTomorrow() {
        val utc = ZoneId.of("UTC")
        val local = ZonedDateTime.of(LocalDate.of(2026, 6, 10), LocalTime.of(22, 0), utc)
        val sameDay = ZonedDateTime.of(LocalDate.of(2026, 6, 10), LocalTime.of(10, 0), utc)
        val prevDay = ZonedDateTime.of(LocalDate.of(2026, 6, 9), LocalTime.of(23, 0), utc)
        val nextDay = ZonedDateTime.of(LocalDate.of(2026, 6, 11), LocalTime.of(1, 0), utc)

        assertEquals(0, WorldCities.dayDeltaLabel(sameDay, local))
        assertEquals(-1, WorldCities.dayDeltaLabel(prevDay, local))
        assertEquals(1, WorldCities.dayDeltaLabel(nextDay, local))
    }
}
