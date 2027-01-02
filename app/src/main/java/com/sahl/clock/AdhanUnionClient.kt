package com.sahl.clock

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.time.Instant
import java.time.ZoneId

/**
 * Optional SahlAdhan Union reader with graceful standalone fallback for ALL 6 daily prayers:
 * FAJR, SUNRISE, DHUHR, ASR, MAGHRIB, ISHA.
 */
object AdhanUnionClient {
    const val PKG_SAHL_ADHAN = "com.sahl.adhan"
    const val PRAYER_STATE_URI = "content://com.sahl.adhan.union/prayer_state"
    const val PRAYERS_URI = "content://com.sahl.adhan.union/prayers"
    const val ACTION_PRAYER_STATE_CHANGED = "com.sahl.adhan.action.PRAYER_STATE_CHANGED"
    const val ACTION_PRAYERS_UPDATED = "com.sahl.clock.ACTION_PRAYERS_UPDATED"

    data class FajrInfo(
        val todayMs: Long,
        val tomorrowMs: Long,
        val fromUnion: Boolean,
        val nextPrayerName: String = "",
        val nextPrayerEpochMs: Long = 0L,
        val todayByPrayer: Map<String, Long> = emptyMap(),
        val tomorrowByPrayer: Map<String, Long> = emptyMap(),
    )

    fun queryFajr(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): FajrInfo {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val tomorrow = today.plusDays(1)

        val todayMap = mutableMapOf<String, Long>()
        val tomorrowMap = mutableMapOf<String, Long>()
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
                    if (nextName in PrayerAnchor.ALL_PRAYERS && nextEpoch > 0L) {
                        val date = Instant.ofEpochMilli(nextEpoch).atZone(zone).toLocalDate()
                        if (date == today) todayMap[nextName] = nextEpoch
                        else if (date == tomorrow) tomorrowMap[nextName] = nextEpoch
                    }
                }
            }
        }

        // 2. Query /prayers for exact today & tomorrow times across all 6 prayers
        runCatching {
            context.contentResolver.query(Uri.parse(PRAYERS_URI), null, null, null, null)?.use { c ->
                val iIdx = c.getColumnIndex("index")
                val nIdx = c.getColumnIndex("name")
                val tIdx = c.getColumnIndex("time")
                if (tIdx >= 0) {
                    while (c.moveToNext()) {
                        val prayerName = when {
                            iIdx >= 0 && !c.isNull(iIdx) -> PrayerAnchor.indexToPrayer(c.getInt(iIdx))
                            nIdx >= 0 && !c.isNull(nIdx) -> c.getString(nIdx).orEmpty().uppercase().takeIf { it in PrayerAnchor.ALL_PRAYERS }
                            else -> null
                        } ?: continue
                        val time = c.getLong(tIdx)
                        if (time <= 0L) continue
                        val date = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
                        if (date == today) {
                            todayMap[prayerName] = time
                            connected = true
                        } else if (date == tomorrow) {
                            tomorrowMap[prayerName] = time
                            connected = true
                        }
                    }
                }
            }
        }

        // Fill graceful standalone fallbacks for any missing prayers
        val finalToday = LinkedHashMap<String, Long>()
        val finalTomorrow = LinkedHashMap<String, Long>()
        for (p in PrayerAnchor.ALL_PRAYERS) {
            finalToday[p] = todayMap[p]?.takeIf { it > 0L } ?: AlarmMath.defaultPrayerEpoch(p, today, zone)
            finalTomorrow[p] = tomorrowMap[p]?.takeIf { it > 0L } ?: AlarmMath.defaultPrayerEpoch(p, tomorrow, zone)
        }

        val info = FajrInfo(
            todayMs = finalToday[PrayerAnchor.FAJR] ?: AlarmMath.defaultFajrEpoch(today, zone),
            tomorrowMs = finalTomorrow[PrayerAnchor.FAJR] ?: AlarmMath.defaultFajrEpoch(tomorrow, zone),
            fromUnion = connected,
            nextPrayerName = nextName,
            nextPrayerEpochMs = nextEpoch,
            todayByPrayer = finalToday,
            tomorrowByPrayer = finalTomorrow,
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
