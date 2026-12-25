package com.sahl.clock

import java.util.Locale

/**
 * Formats numbers in Eastern Arabic-Indic (٠..٩) or Western (0..9) digits.
 * Never use for storage, JSON keys, or internal calculations.
 */
object NumeralFormatter {
    const val STYLE_SYSTEM = "system"
    const val STYLE_ARABIC = "ar"
    const val STYLE_WESTERN = "en"

    private const val EASTERN_DIGITS = "٠١٢٣٤٥٦٧٨٩"

    fun formatDigits(text: String, useArabicIndic: Boolean): String {
        if (text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(
                when {
                    useArabicIndic && ch in '0'..'9' -> EASTERN_DIGITS[ch - '0']
                    !useArabicIndic && ch in '٠'..'٩' -> ('0' + (ch - '٠'))
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun toAsciiDigits(text: String): String = formatDigits(text, false)

    fun resolveArabicIndic(storedPref: String?, effectiveLang: String): Boolean = when (storedPref) {
        STYLE_ARABIC -> true
        STYLE_WESTERN -> false
        else -> effectiveLang == "ar"
    }

    fun pad2(value: Int): String = if (value < 10) "0$value" else value.toString()

    fun formatClock(
        hour24: Int,
        minute: Int,
        is24h: Boolean,
        useArabicIndic: Boolean,
        amLabel: String,
        pmLabel: String,
    ): Pair<String, String> {
        val h = hour24.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return if (is24h) {
            formatDigits("${pad2(h)}:${pad2(m)}", useArabicIndic) to ""
        } else {
            val h12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            val period = if (h < 12) amLabel else pmLabel
            formatDigits("${h12}:${pad2(m)}", useArabicIndic) to period
        }
    }

    fun formatDuration(millis: Long, useArabicIndic: Boolean, alwaysShowHours: Boolean = false): String {
        val totalSec = (millis.coerceAtLeast(0L) + 999L) / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        val raw = if (h > 0 || alwaysShowHours) {
            String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
        return formatDigits(raw, useArabicIndic)
    }

    fun formatStopwatchMain(millis: Long, useArabicIndic: Boolean): String {
        val clamped = millis.coerceAtLeast(0L)
        val totalSec = clamped / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        val raw = if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
        return formatDigits(raw, useArabicIndic)
    }

    fun formatStopwatchCentis(millis: Long, useArabicIndic: Boolean): String {
        val cs = ((millis.coerceAtLeast(0L) % 1000L) / 10L).toInt()
        return formatDigits(".${pad2(cs)}", useArabicIndic)
    }

    fun formatStopwatchFull(millis: Long, useArabicIndic: Boolean): String =
        formatStopwatchMain(millis, useArabicIndic) + formatStopwatchCentis(millis, useArabicIndic)
}
