package com.sahl.clock

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * Curated offline world city catalog with full EN/AR names and IANA time zones.
 */
data class WorldCity(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val countryEn: String,
    val countryAr: String,
    val zoneId: String,
) {
    fun displayName(isArabic: Boolean): String = if (isArabic) nameAr else nameEn
    fun displayCountry(isArabic: Boolean): String = if (isArabic) countryAr else countryEn
}

object WorldCities {
    val all: List<WorldCity> = listOf(
        WorldCity("doha", "Doha", "الدوحة", "Qatar", "قطر", "Asia/Qatar"),
        WorldCity("makkah", "Makkah", "مكة المكرمة", "Saudi Arabia", "السعودية", "Asia/Riyadh"),
        WorldCity("madinah", "Madinah", "المدينة المنورة", "Saudi Arabia", "السعودية", "Asia/Riyadh"),
        WorldCity("riyadh", "Riyadh", "الرياض", "Saudi Arabia", "السعودية", "Asia/Riyadh"),
        WorldCity("dubai", "Dubai", "دبي", "UAE", "الإمارات", "Asia/Dubai"),
        WorldCity("abudhabi", "Abu Dhabi", "أبوظبي", "UAE", "الإمارات", "Asia/Dubai"),
        WorldCity("kuwait", "Kuwait City", "الكويت", "Kuwait", "الكويت", "Asia/Kuwait"),
        WorldCity("muscat", "Muscat", "مسقط", "Oman", "عُمان", "Asia/Muscat"),
        WorldCity("manama", "Manama", "المنامة", "Bahrain", "البحرين", "Asia/Bahrain"),
        WorldCity("cairo", "Cairo", "القاهرة", "Egypt", "مصر", "Africa/Cairo"),
        WorldCity("alexandria", "Alexandria", "الإسكندرية", "Egypt", "مصر", "Africa/Cairo"),
        WorldCity("amman", "Amman", "عمّان", "Jordan", "الأردن", "Asia/Amman"),
        WorldCity("jerusalem", "Jerusalem", "القدس", "Palestine", "فلسطين", "Asia/Jerusalem"),
        WorldCity("beirut", "Beirut", "بيروت", "Lebanon", "لبنان", "Asia/Beirut"),
        WorldCity("baghdad", "Baghdad", "بغداد", "Iraq", "العراق", "Asia/Baghdad"),
        WorldCity("damascus", "Damascus", "دمشق", "Syria", "سوريا", "Asia/Damascus"),
        WorldCity("khartoum", "Khartoum", "الخرطوم", "Sudan", "السودان", "Africa/Khartoum"),
        WorldCity("tripoli", "Tripoli", "طرابلس", "Libya", "ليبيا", "Africa/Tripoli"),
        WorldCity("tunis", "Tunis", "تونس", "Tunisia", "تونس", "Africa/Tunis"),
        WorldCity("algiers", "Algiers", "الجزائر", "Algeria", "الجزائر", "Africa/Algiers"),
        WorldCity("casablanca", "Casablanca", "الدار البيضاء", "Morocco", "المغرب", "Africa/Casablanca"),
        WorldCity("istanbul", "Istanbul", "إسطنبول", "Turkey", "تركيا", "Europe/Istanbul"),
        WorldCity("london", "London", "لندن", "UK", "المملكة المتحدة", "Europe/London"),
        WorldCity("paris", "Paris", "باريس", "France", "فرنسا", "Europe/Paris"),
        WorldCity("berlin", "Berlin", "برلين", "Germany", "ألمانيا", "Europe/Berlin"),
        WorldCity("madrid", "Madrid", "مدريد", "Spain", "إسبانيا", "Europe/Madrid"),
        WorldCity("rome", "Rome", "روما", "Italy", "إيطاليا", "Europe/Rome"),
        WorldCity("amsterdam", "Amsterdam", "أمستردام", "Netherlands", "هولندا", "Europe/Amsterdam"),
        WorldCity("moscow", "Moscow", "موسكو", "Russia", "روسيا", "Europe/Moscow"),
        WorldCity("newyork", "New York", "نيويورك", "USA", "الولايات المتحدة", "America/New_York"),
        WorldCity("washington", "Washington, D.C.", "واشنطن", "USA", "الولايات المتحدة", "America/New_York"),
        WorldCity("chicago", "Chicago", "شيكاغو", "USA", "الولايات المتحدة", "America/Chicago"),
        WorldCity("losangeles", "Los Angeles", "لوس أنجلوس", "USA", "الولايات المتحدة", "America/Los_Angeles"),
        WorldCity("toronto", "Toronto", "تورونتو", "Canada", "كندا", "America/Toronto"),
        WorldCity("tokyo", "Tokyo", "طوكيو", "Japan", "اليابان", "Asia/Tokyo"),
        WorldCity("seoul", "Seoul", "سيول", "South Korea", "كوريا الجنوبية", "Asia/Seoul"),
        WorldCity("beijing", "Beijing", "بكين", "China", "الصين", "Asia/Shanghai"),
        WorldCity("singapore", "Singapore", "سنغافورة", "Singapore", "سنغافورة", "Asia/Singapore"),
        WorldCity("kualalumpur", "Kuala Lumpur", "كوالالمبور", "Malaysia", "ماليزيا", "Asia/Kuala_Lumpur"),
        WorldCity("jakarta", "Jakarta", "جاكرتا", "Indonesia", "إندونيسيا", "Asia/Jakarta"),
        WorldCity("karachi", "Karachi", "كراتشي", "Pakistan", "باكستان", "Asia/Karachi"),
        WorldCity("mumbai", "Mumbai", "مومباي", "India", "الهند", "Asia/Kolkata"),
        WorldCity("delhi", "New Delhi", "نيودلهي", "India", "الهند", "Asia/Kolkata"),
        WorldCity("dhaka", "Dhaka", "دكا", "Bangladesh", "بنغلاديش", "Asia/Dhaka"),
        WorldCity("sydney", "Sydney", "سيدني", "Australia", "أستراليا", "Australia/Sydney"),
        WorldCity("nairobi", "Nairobi", "نيروبي", "Kenya", "كينيا", "Africa/Nairobi"),
        WorldCity("lagos", "Lagos", "لاغوس", "Nigeria", "نيجيريا", "Africa/Lagos"),
        WorldCity("johannesburg", "Johannesburg", "جوهانسبرغ", "South Africa", "جنوب أفريقيا", "Africa/Johannesburg"),
        WorldCity("jeddah", "Jeddah", "جدة", "Saudi Arabia", "السعودية", "Asia/Riyadh"),
        WorldCity("sharjah", "Sharjah", "الشارقة", "UAE", "الإمارات", "Asia/Dubai"),
        WorldCity("sanaa", "Sanaa", "صنعاء", "Yemen", "اليمن", "Asia/Aden"),
        WorldCity("rabat", "Rabat", "الرباط", "Morocco", "المغرب", "Africa/Casablanca"),
        WorldCity("ankara", "Ankara", "أنقرة", "Turkey", "تركيا", "Europe/Istanbul"),
        WorldCity("baku", "Baku", "باكو", "Azerbaijan", "أذربيجان", "Asia/Baku"),
        WorldCity("tashkent", "Tashkent", "طشقند", "Uzbekistan", "أوزبكستان", "Asia/Tashkent"),
        WorldCity("zurich", "Zurich", "زيورخ", "Switzerland", "سويسرا", "Europe/Zurich"),
        WorldCity("stockholm", "Stockholm", "ستوكهولم", "Sweden", "السويد", "Europe/Stockholm"),
        WorldCity("vienna", "Vienna", "فيينا", "Austria", "النمسا", "Europe/Vienna"),
        WorldCity("athens", "Athens", "أثينا", "Greece", "اليونان", "Europe/Athens"),
        WorldCity("sanfrancisco", "San Francisco", "سان فرانسيسكو", "USA", "الولايات المتحدة", "America/Los_Angeles"),
        WorldCity("austin", "Austin", "أوستن", "USA", "الولايات المتحدة", "America/Chicago"),
        WorldCity("miami", "Miami", "ميامي", "USA", "الولايات المتحدة", "America/New_York"),
        WorldCity("vancouver", "Vancouver", "فانكوفر", "Canada", "كندا", "America/Vancouver"),
        WorldCity("saopaulo", "São Paulo", "ساو باولو", "Brazil", "البرازيل", "America/Sao_Paulo"),
        WorldCity("buenosaires", "Buenos Aires", "بوينس آيرس", "Argentina", "الأرجنتين", "America/Argentina/Buenos_Aires"),
        WorldCity("hongkong", "Hong Kong", "هونغ كونغ", "China", "الصين", "Asia/Hong_Kong"),
        WorldCity("bangkok", "Bangkok", "بانكوك", "Thailand", "تايلاند", "Asia/Bangkok"),
        WorldCity("melbourne", "Melbourne", "ملبورن", "Australia", "أستراليا", "Australia/Melbourne"),
        WorldCity("auckland", "Auckland", "أوكلاند", "New Zealand", "نيوزيلندا", "Pacific/Auckland"),
    )

    private val byId = all.associateBy { it.id }

    fun findById(id: String): WorldCity? = byId[id]

    val defaultIds: List<String> = listOf("doha", "makkah", "cairo", "london", "newyork", "tokyo")

    fun isDaytime(zoned: ZonedDateTime): Boolean = zoned.hour in 6..18

    fun isBusinessHours(zoned: ZonedDateTime): Boolean = zoned.hour in 9..17

    /** Returns -1 for yesterday, 0 for today, +1 for tomorrow relative to [localZoned]. */
    fun dayDeltaLabel(cityZoned: ZonedDateTime, localZoned: ZonedDateTime): Int =
        cityZoned.toLocalDate().compareTo(localZoned.toLocalDate()).coerceIn(-1, 1)

    /** Returns offset delta in minutes relative to [localZone] (positive = ahead, negative = behind). */
    fun offsetDeltaMinutes(cityZoneId: String, localZone: ZoneId, nowMs: Long): Int {
        val instant = Instant.ofEpochMilli(nowMs)
        val cityOffset = runCatching { ZoneId.of(cityZoneId).rules.getOffset(instant).totalSeconds }.getOrDefault(0)
        val localOffset = localZone.rules.getOffset(instant).totalSeconds
        return (cityOffset - localOffset) / 60
    }

    fun formatOffsetNumber(deltaMinutes: Int): String {
        val absMin = abs(deltaMinutes)
        val hours = absMin / 60
        val mins = absMin % 60
        return if (mins == 0) hours.toString() else "$hours:${NumeralFormatter.pad2(mins)}"
    }

    fun search(query: String): List<WorldCity> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter {
            it.nameEn.lowercase().contains(q) ||
                it.nameAr.contains(q) ||
                it.countryEn.lowercase().contains(q) ||
                it.countryAr.contains(q) ||
                it.zoneId.lowercase().contains(q)
        }
    }
}
