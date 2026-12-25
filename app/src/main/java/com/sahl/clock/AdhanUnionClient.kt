package com.sahl.clock

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Optional SahlAdhan Union reader with graceful standalone fallback.
 * Queries:
 *  - `content://com.sahl.adhan.union/prayer_state` (`com.sahl.permission.UNION_READ`)
 *  - `content://com.sahl.adhan.union/prayers` (today & tomorrow Fajr timestamps)
 */
object AdhanUnionClient {
    const val PKG_SAHL_ADHAN = "com.sahl.adhan"
    const val PRAYER_STATE_URI = "content://com.sahl.adhan.union/prayer_state"
    const val PRAYERS_URI = "content://com.sahl.adhan.union/prayers"

    data class FajrInfo(
        val todayMs: Long,
        val tomorrowMs: Long,
        val fromUnion: Boolean,
        val nextPrayerName: String = "",
        val nextPrayerEpochMs: Long = 0L,
    )

    fun queryFajr(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): FajrInfo {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val tomorrow = today.plusDays(1)
        val fallbackToday = AlarmMath.defaultFajrEpoch(today, zone)
        val fallbackTomorrow = AlarmMath.defaultFajrEpoch(tomorrow, zone)

        var todayMs = 0L
        var tomorrowMs = 0L
        var nextName = ""
        var nextEpoch = 0L
        var connected = false

        // 1. Query /prayer_state
        runCatching {
            context.contentResolver.query(Uri.parse(PRAYER_STATE_URI), null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    connected = true
                    val nIdx = c.getColumnIndex("next_prayer_name")
                    val eIdx = c.getColumnIndex("next_prayer_epoch_ms")
                    if (nIdx >= 0 && !c.isNull(nIdx)) nextName = c.getString(nIdx).orEmpty().uppercase()
                    if (eIdx >= 0 && !c.isNull(eIdx)) nextEpoch = c.getLong(eIdx)
                    if (nextName == "FAJR" && nextEpoch > 0L) {
                        val date = Instant.ofEpochMilli(nextEpoch).atZone(zone).toLocalDate()
                        if (date == today) todayMs = nextEpoch
                        else if (date == tomorrow) tomorrowMs = nextEpoch
                    }
                }
            }
        }

        // 2. Query /prayers for exact today & tomorrow Fajr (index = 0)
        runCatching {
            context.contentResolver.query(Uri.parse(PRAYERS_URI), null, null, null, null)?.use { c ->
                val iIdx = c.getColumnIndex("index")
                val tIdx = c.getColumnIndex("time")
                if (iIdx >= 0 && tIdx >= 0) {
                    while (c.moveToNext()) {
                        if (c.getInt(iIdx) == 0) {
                            val time = c.getLong(tIdx)
                            val date = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
                            if (date == today) {
                                todayMs = time
                                connected = true
                            } else if (date == tomorrow) {
                                tomorrowMs = time
                                connected = true
                            }
                        }
                    }
                }
            }
        }

        val info = FajrInfo(
            todayMs = if (todayMs > 0L) todayMs else fallbackToday,
            tomorrowMs = if (tomorrowMs > 0L) tomorrowMs else fallbackTomorrow,
            fromUnion = connected,
            nextPrayerName = nextName,
            nextPrayerEpochMs = nextEpoch,
        )
        ClockPrefs.saveFajrCache(context, info)
        return info
    }

    fun isInstalled(context: Context): Boolean = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(PKG_SAHL_ADHAN, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(PKG_SAHL_ADHAN, 0)
        }
        true
    } catch (_: Throwable) {
        false
    }

    fun openSahlAdhan(context: Context): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(PKG_SAHL_ADHAN) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
