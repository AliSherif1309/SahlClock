package com.sahl.clock

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure domain models for Sahl Clock.
 *
 * Weekday bitmask convention (ISO order):
 * bit 0 = Mon (1), bit 1 = Tue (2), bit 2 = Wed (4), bit 3 = Thu (8),
 * bit 4 = Fri (16), bit 5 = Sat (32), bit 6 = Sun (64).
 */
object PrayerAnchor {
    const val FAJR = "FAJR"
    const val SUNRISE = "SUNRISE"
    const val DHUHR = "DHUHR"
    const val ASR = "ASR"
    const val MAGHRIB = "MAGHRIB"
    const val ISHA = "ISHA"

    const val MIN_OFFSET = -180
    const val MAX_OFFSET = 180

    val ALL_PRAYERS = listOf(FAJR, SUNRISE, DHUHR, ASR, MAGHRIB, ISHA)

    fun indexToPrayer(index: Int): String? = ALL_PRAYERS.getOrNull(index)

    fun parse(anchor: String): Pair<String, Int>? {
        if (anchor.isBlank()) return null
        val prayer = anchor.substringBefore(':').trim().uppercase()
        if (prayer !in ALL_PRAYERS) return null
        val offset = anchor.substringAfter(':', "0").trim().toIntOrNull() ?: 0
        return prayer to offset.coerceIn(MIN_OFFSET, MAX_OFFSET)
    }

    fun format(prayer: String, offsetMinutes: Int): String {
        val clean = prayer.trim().uppercase()
        if (clean !in ALL_PRAYERS) return ""
        val off = offsetMinutes.coerceIn(MIN_OFFSET, MAX_OFFSET)
        return "$clean:$off"
    }
}

data class AlarmItem(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val repeatDays: Int = 0,
    val label: String = "",
    val enabled: Boolean = true,
    val vibrate: Boolean = true,
    val fadeInSeconds: Int = 30,
    val snoozeMinutes: Int = 10,
    /** Empty for normal clock alarm, or "<PRAYER>:<offset>" e.g. "FAJR:-30", "MAGHRIB:+15". */
    val prayerAnchor: String = "",
    /** Non-zero when actively snoozed to a specific epoch millisecond. */
    val snoozedUntilMs: Long = 0L,
    /** Smart dismiss challenge: "none" | "math" | "shake" | "memory". */
    val challengeType: String = CHALLENGE_NONE,
    /** Math challenge difficulty: "easy" | "medium". */
    val challengeLevel: String = LEVEL_EASY,
    /** Number of shakes required for shake challenge (5..15). */
    val shakeTarget: Int = 10,
    /** Optional custom ringtone URI string (empty = system/app default). */
    val ringtoneUri: String = "",
    /** Max snoozes allowed: 0 = unlimited, -1 = no snooze, 1/2/3 = max count. */
    val maxSnoozes: Int = 0,
    /** Number of snoozes used for the current ringing cycle. */
    val snoozeCount: Int = 0,
    /** When > nowMs, skips any scheduled occurrence at or before this timestamp. */
    val skipUntilMs: Long = 0L,
    /** Number of math problems required to dismiss (1..3). */
    val challengeCount: Int = 1,
) {
    val isPrayerLinked: Boolean get() = PrayerAnchor.parse(prayerAnchor) != null

    fun prayerName(): String? = PrayerAnchor.parse(prayerAnchor)?.first

    fun prayerOffsetMinutes(): Int = PrayerAnchor.parse(prayerAnchor)?.second ?: 0

    fun hasChallenge(): Boolean =
        challengeType == CHALLENGE_MATH || challengeType == CHALLENGE_SHAKE || challengeType == CHALLENGE_MEMORY

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("hour", hour)
        put("minute", minute)
        put("repeatDays", repeatDays)
        put("label", label)
        put("enabled", enabled)
        put("vibrate", vibrate)
        put("fadeInSeconds", fadeInSeconds)
        put("snoozeMinutes", snoozeMinutes)
        put("prayerAnchor", prayerAnchor)
        put("snoozedUntilMs", snoozedUntilMs)
        put("challengeType", challengeType)
        put("challengeLevel", challengeLevel)
        put("shakeTarget", shakeTarget)
        put("ringtoneUri", ringtoneUri)
        put("maxSnoozes", maxSnoozes)
        put("snoozeCount", snoozeCount)
        put("skipUntilMs", skipUntilMs)
        put("challengeCount", challengeCount)
    }

    companion object {
        const val MON = 1 shl 0
        const val TUE = 1 shl 1
        const val WED = 1 shl 2
        const val THU = 1 shl 3
        const val FRI = 1 shl 4
        const val SAT = 1 shl 5
        const val SUN = 1 shl 6
        const val ALL_DAYS = MON or TUE or WED or THU or FRI or SAT or SUN
        const val WEEKDAYS_MON_FRI = MON or TUE or WED or THU or FRI
        const val WEEKDAYS_SUN_THU = SUN or MON or TUE or WED or THU

        const val CHALLENGE_NONE = "none"
        const val CHALLENGE_MATH = "math"
        const val CHALLENGE_SHAKE = "shake"
        const val CHALLENGE_MEMORY = "memory"

        const val LEVEL_EASY = "easy"
        const val LEVEL_MEDIUM = "medium"

        fun fromJson(o: JSONObject): AlarmItem = AlarmItem(
            id = o.optLong("id", System.currentTimeMillis()),
            hour = o.optInt("hour", 7).coerceIn(0, 23),
            minute = o.optInt("minute", 0).coerceIn(0, 59),
            repeatDays = o.optInt("repeatDays", 0) and ALL_DAYS,
            label = o.optString("label", ""),
            enabled = o.optBoolean("enabled", true),
            vibrate = o.optBoolean("vibrate", true),
            fadeInSeconds = o.optInt("fadeInSeconds", 30).coerceIn(0, 120),
            snoozeMinutes = o.optInt("snoozeMinutes", 10).takeIf { it in listOf(5, 10, 15) } ?: 10,
            prayerAnchor = o.optString("prayerAnchor", ""),
            snoozedUntilMs = o.optLong("snoozedUntilMs", 0L),
            challengeType = o.optString("challengeType", CHALLENGE_NONE).takeIf {
                it == CHALLENGE_MATH || it == CHALLENGE_SHAKE || it == CHALLENGE_MEMORY
            } ?: CHALLENGE_NONE,
            challengeLevel = o.optString("challengeLevel", LEVEL_EASY).takeIf {
                it == LEVEL_MEDIUM
            } ?: LEVEL_EASY,
            shakeTarget = o.optInt("shakeTarget", 10).coerceIn(5, 15),
            ringtoneUri = o.optString("ringtoneUri", ""),
            maxSnoozes = o.optInt("maxSnoozes", 0).takeIf { it in listOf(-1, 0, 1, 2, 3) } ?: 0,
            snoozeCount = o.optInt("snoozeCount", 0).coerceAtLeast(0),
            skipUntilMs = o.optLong("skipUntilMs", 0L).coerceAtLeast(0L),
            challengeCount = o.optInt("challengeCount", 1).coerceIn(1, 3),
        )
    }
}

data class BedtimeConfig(
    val bedHour: Int = 23,
    val bedMinute: Int = 0,
    val wakeHour: Int = 6,
    val wakeMinute: Int = 30,
    val enabled: Boolean = false,
    val reminderMinutesBefore: Int = 30,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("bedHour", bedHour)
        put("bedMinute", bedMinute)
        put("wakeHour", wakeHour)
        put("wakeMinute", wakeMinute)
        put("enabled", enabled)
        put("reminderMinutesBefore", reminderMinutesBefore)
    }

    companion object {
        fun fromJson(o: JSONObject): BedtimeConfig = BedtimeConfig(
            bedHour = o.optInt("bedHour", 23).coerceIn(0, 23),
            bedMinute = o.optInt("bedMinute", 0).coerceIn(0, 59),
            wakeHour = o.optInt("wakeHour", 6).coerceIn(0, 23),
            wakeMinute = o.optInt("wakeMinute", 30).coerceIn(0, 59),
            enabled = o.optBoolean("enabled", false),
            reminderMinutesBefore = o.optInt("reminderMinutesBefore", 30).takeIf { it in listOf(15, 30, 60) } ?: 30,
        )
    }
}

data class FavoriteTimerItem(
    val id: Long,
    val name: String,
    val durationMs: Long,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("durationMs", durationMs)
    }

    companion object {
        fun fromJson(o: JSONObject): FavoriteTimerItem = FavoriteTimerItem(
            id = o.optLong("id", 0L),
            name = o.optString("name", ""),
            durationMs = o.optLong("durationMs", 60_000L).coerceAtLeast(1_000L),
        )
    }
}

data class TimerItem(
    val id: Long,
    val label: String,
    val totalMs: Long,
    val remainingMs: Long,
    val endEpochMs: Long = 0L,
    val running: Boolean = false,
    val finished: Boolean = false,
    val createdAtMs: Long = 0L,
    val finishedAtEpochMs: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("totalMs", totalMs)
        put("remainingMs", remainingMs)
        put("endEpochMs", endEpochMs)
        put("running", running)
        put("finished", finished)
        put("createdAtMs", createdAtMs)
        put("finishedAtEpochMs", finishedAtEpochMs)
    }

    companion object {
        fun fromJson(o: JSONObject): TimerItem = TimerItem(
            id = o.optLong("id", 0L),
            label = o.optString("label", ""),
            totalMs = o.optLong("totalMs", 60_000L).coerceAtLeast(1_000L),
            remainingMs = o.optLong("remainingMs", 60_000L).coerceAtLeast(0L),
            endEpochMs = o.optLong("endEpochMs", 0L),
            running = o.optBoolean("running", false),
            finished = o.optBoolean("finished", false),
            createdAtMs = o.optLong("createdAtMs", 0L),
            finishedAtEpochMs = o.optLong("finishedAtEpochMs", 0L).coerceAtLeast(0L),
        )
    }
}

data class LapItem(
    val index: Int,
    val splitMs: Long,
    val totalMs: Long,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("index", index)
        put("splitMs", splitMs)
        put("totalMs", totalMs)
    }

    companion object {
        fun fromJson(o: JSONObject): LapItem = LapItem(
            index = o.optInt("index", 1),
            splitMs = o.optLong("splitMs", 0L),
            totalMs = o.optLong("totalMs", 0L),
        )
    }
}

data class StopwatchState(
    val running: Boolean = false,
    val accumulatedMs: Long = 0L,
    val startEpochMs: Long = 0L,
    val laps: List<LapItem> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("running", running)
        put("accumulatedMs", accumulatedMs)
        put("startEpochMs", startEpochMs)
        put("laps", JSONArray().apply { laps.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject): StopwatchState {
            val lapsArr = o.optJSONArray("laps") ?: JSONArray()
            val laps = buildList {
                for (i in 0 until lapsArr.length()) {
                    lapsArr.optJSONObject(i)?.let { add(LapItem.fromJson(it)) }
                }
            }
            return StopwatchState(
                running = o.optBoolean("running", false),
                accumulatedMs = o.optLong("accumulatedMs", 0L).coerceAtLeast(0L),
                startEpochMs = o.optLong("startEpochMs", 0L),
                laps = laps,
            )
        }
    }
}
