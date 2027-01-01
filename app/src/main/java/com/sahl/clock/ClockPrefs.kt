package com.sahl.clock

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Local SharedPreferences store for Sahl Clock settings, alarms, world cities, timers,
 * favorite timers, bedtime schedule, stopwatch, and cached SahlAdhan prayer times.
 */
object ClockPrefs {
    private const val FILE = "sahl_clock"

    private const val KEY_THEME = "theme"                 // "dark" | "light" | "system"
    private const val KEY_LANG = "lang"                   // "system" | "en" | "ar"
    private const val KEY_NUMERALS = "numerals"           // "system" | "ar" | "en"
    private const val KEY_24H = "time_24h"
    private const val KEY_DEFAULT_SNOOZE = "default_snooze"
    private const val KEY_DEFAULT_FADE = "default_fade"
    private const val KEY_DEFAULT_VIBRATE = "default_vibrate"
    private const val KEY_DEFAULT_RINGTONE = "default_ringtone_uri"
    private const val KEY_FLIP_SNOOZE = "flip_to_snooze"
    private const val KEY_VOL_SNOOZE = "volume_to_snooze"
    private const val KEY_NIGHTSTAND_GOLD = "nightstand_gold"
    private const val KEY_NIGHTSTAND_DIM = "nightstand_dim" // 0 = ultra-dim, 1 = dim, 2 = normal
    private const val KEY_NIGHTSTAND_STYLE = "nightstand_style" // "digital" | "analog"
    private const val KEY_NIGHTSTAND_COLOR = "nightstand_color" // "emerald" | "gold" | "amber"
    private const val KEY_POMODORO = "pomodoro_json"
    private const val KEY_SW_KEEP_AWAKE = "sw_keep_awake"
    private const val KEY_AUTO_UPDATE = "auto_update"
    private const val KEY_ALARMS = "alarms_json"
    private const val KEY_CITIES = "world_cities_json"
    private const val KEY_TIMERS = "timers_json"
    private const val KEY_FAV_TIMERS = "fav_timers_json"
    private const val KEY_BEDTIME = "bedtime_json"
    private const val KEY_STOPWATCH = "stopwatch_json"
    private const val KEY_FAJR_TODAY = "fajr_today_ms"
    private const val KEY_FAJR_TOMORROW = "fajr_tomorrow_ms"
    private const val KEY_FAJR_FROM_UNION = "fajr_from_union"
    private const val KEY_PRAYERS_TODAY = "prayers_today_json"
    private const val KEY_PRAYERS_TOMORROW = "prayers_tomorrow_json"
    private const val KEY_NEXT_PRAYER_NAME = "next_prayer_name"
    private const val KEY_NEXT_PRAYER_MS = "next_prayer_ms"

    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun theme(ctx: Context): String = sp(ctx).getString(KEY_THEME, "dark") ?: "dark"
    fun setTheme(ctx: Context, value: String) = sp(ctx).edit().putString(KEY_THEME, value).apply()

    fun lang(ctx: Context): String = sp(ctx).getString(KEY_LANG, "system") ?: "system"
    fun setLang(ctx: Context, value: String) = sp(ctx).edit().putString(KEY_LANG, value).apply()

    fun numerals(ctx: Context): String = sp(ctx).getString(KEY_NUMERALS, NumeralFormatter.STYLE_SYSTEM) ?: NumeralFormatter.STYLE_SYSTEM
    fun setNumerals(ctx: Context, value: String) = sp(ctx).edit().putString(KEY_NUMERALS, value).apply()

    fun is24h(ctx: Context): Boolean {
        val prefs = sp(ctx)
        return if (prefs.contains(KEY_24H)) prefs.getBoolean(KEY_24H, false)
        else android.text.format.DateFormat.is24HourFormat(ctx)
    }

    fun set24h(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean(KEY_24H, value).apply()

    fun defaultSnooze(ctx: Context): Int = sp(ctx).getInt(KEY_DEFAULT_SNOOZE, 10).takeIf { it in listOf(5, 10, 15) } ?: 10
    fun setDefaultSnooze(ctx: Context, value: Int) = sp(ctx).edit().putInt(KEY_DEFAULT_SNOOZE, value).apply()

    fun defaultFade(ctx: Context): Int = sp(ctx).getInt(KEY_DEFAULT_FADE, 30).coerceIn(0, 120)
    fun setDefaultFade(ctx: Context, value: Int) = sp(ctx).edit().putInt(KEY_DEFAULT_FADE, value).apply()

    fun defaultVibrate(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_DEFAULT_VIBRATE, true)
    fun setDefaultVibrate(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean(KEY_DEFAULT_VIBRATE, value).apply()

    fun defaultRingtone(ctx: Context): String = sp(ctx).getString(KEY_DEFAULT_RINGTONE, "") ?: ""
    fun setDefaultRingtone(ctx: Context, uri: String) = sp(ctx).edit().putString(KEY_DEFAULT_RINGTONE, uri).apply()

    fun flipToSnooze(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_FLIP_SNOOZE, true)
    fun setFlipToSnooze(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean(KEY_FLIP_SNOOZE, value).apply()

    fun volumeToSnooze(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_VOL_SNOOZE, true)
    fun setVolumeToSnooze(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean(KEY_VOL_SNOOZE, value).apply()

    fun nightstandGold(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_NIGHTSTAND_GOLD, false)
    fun setNightstandGold(ctx: Context, gold: Boolean) {
        sp(ctx).edit()
            .putBoolean(KEY_NIGHTSTAND_GOLD, gold)
            .putString(KEY_NIGHTSTAND_COLOR, if (gold) "gold" else "emerald")
            .apply()
    }

    fun nightstandStyle(ctx: Context): String =
        sp(ctx).getString(KEY_NIGHTSTAND_STYLE, "digital")?.takeIf { it == "analog" || it == "digital" } ?: "digital"
    fun setNightstandStyle(ctx: Context, style: String) =
        sp(ctx).edit().putString(KEY_NIGHTSTAND_STYLE, if (style == "analog") "analog" else "digital").apply()

    fun nightstandColor(ctx: Context): String {
        val raw = sp(ctx).getString(KEY_NIGHTSTAND_COLOR, null)
        if (raw == "emerald" || raw == "gold" || raw == "amber") return raw
        return if (nightstandGold(ctx)) "gold" else "emerald"
    }
    fun setNightstandColor(ctx: Context, color: String) {
        val valid = if (color == "gold" || color == "amber") color else "emerald"
        sp(ctx).edit()
            .putString(KEY_NIGHTSTAND_COLOR, valid)
            .putBoolean(KEY_NIGHTSTAND_GOLD, valid == "gold")
            .apply()
    }

    fun stopwatchKeepAwake(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_SW_KEEP_AWAKE, true)
    fun setStopwatchKeepAwake(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean(KEY_SW_KEEP_AWAKE, value).apply()

    fun nightstandDim(ctx: Context): Int = sp(ctx).getInt(KEY_NIGHTSTAND_DIM, 0).coerceIn(0, 2)
    fun setNightstandDim(ctx: Context, level: Int) = sp(ctx).edit().putInt(KEY_NIGHTSTAND_DIM, level.coerceIn(0, 2)).apply()

    fun autoUpdate(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_AUTO_UPDATE, true)
    fun setAutoUpdate(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean(KEY_AUTO_UPDATE, value).apply()

    fun isArabic(ctx: Context): Boolean {
        val l = lang(ctx)
        return when (l) {
            "ar" -> true
            "en" -> false
            else -> ctx.resources.configuration.locales[0].language == "ar"
        }
    }

    fun useArabicNumerals(ctx: Context): Boolean {
        val effectiveLang = if (isArabic(ctx)) "ar" else "en"
        return NumeralFormatter.resolveArabicIndic(numerals(ctx), effectiveLang)
    }

    fun isDark(ctx: Context): Boolean = when (theme(ctx)) {
        "dark" -> true
        "light" -> false
        else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun localize(base: Context): Context {
        val l = lang(base)
        if (l == "system") return base
        val cfg = Configuration(base.resources.configuration)
        val locale = Locale(l)
        cfg.setLocale(locale)
        cfg.setLayoutDirection(locale)
        return base.createConfigurationContext(cfg)
    }

    // ------------------------------------------------------------------ Prayer times cache

    fun saveFajrCache(ctx: Context, info: AdhanUnionClient.FajrInfo) {
        val todayJson = JSONObject().apply { info.todayByPrayer.forEach { (k, v) -> put(k, v) } }
        val tomorrowJson = JSONObject().apply { info.tomorrowByPrayer.forEach { (k, v) -> put(k, v) } }
        sp(ctx).edit()
            .putLong(KEY_FAJR_TODAY, info.todayMs)
            .putLong(KEY_FAJR_TOMORROW, info.tomorrowMs)
            .putBoolean(KEY_FAJR_FROM_UNION, info.fromUnion)
            .putString(KEY_PRAYERS_TODAY, todayJson.toString())
            .putString(KEY_PRAYERS_TOMORROW, tomorrowJson.toString())
            .putString(KEY_NEXT_PRAYER_NAME, info.nextPrayerName)
            .putLong(KEY_NEXT_PRAYER_MS, info.nextPrayerEpochMs)
            .apply()
    }

    private fun parseLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            buildMap {
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = o.optLong(k, 0L)
                    if (v > 0L) put(k, v)
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun cachedFajrToday(ctx: Context): Long = sp(ctx).getLong(KEY_FAJR_TODAY, 0L)
    fun cachedFajrTomorrow(ctx: Context): Long = sp(ctx).getLong(KEY_FAJR_TOMORROW, 0L)
    fun cachedFajrFromUnion(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_FAJR_FROM_UNION, false)
    fun cachedPrayersToday(ctx: Context): Map<String, Long> = parseLongMap(sp(ctx).getString(KEY_PRAYERS_TODAY, null))
    fun cachedPrayersTomorrow(ctx: Context): Map<String, Long> = parseLongMap(sp(ctx).getString(KEY_PRAYERS_TOMORROW, null))
    fun cachedNextPrayerName(ctx: Context): String = sp(ctx).getString(KEY_NEXT_PRAYER_NAME, "") ?: ""
    fun cachedNextPrayerMs(ctx: Context): Long = sp(ctx).getLong(KEY_NEXT_PRAYER_MS, 0L)

    fun cachedPrayerInfo(ctx: Context): AdhanUnionClient.FajrInfo = AdhanUnionClient.FajrInfo(
        todayMs = cachedFajrToday(ctx),
        tomorrowMs = cachedFajrTomorrow(ctx),
        fromUnion = cachedFajrFromUnion(ctx),
        nextPrayerName = cachedNextPrayerName(ctx),
        nextPrayerEpochMs = cachedNextPrayerMs(ctx),
        todayByPrayer = cachedPrayersToday(ctx),
        tomorrowByPrayer = cachedPrayersTomorrow(ctx),
    )

    // ------------------------------------------------------------------ Alarms

    fun loadAlarms(ctx: Context): List<AlarmItem> {
        val raw = sp(ctx).getString(KEY_ALARMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(AlarmItem.fromJson(it)) }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveAlarms(ctx: Context, alarms: List<AlarmItem>) {
        val arr = JSONArray()
        alarms.forEach { arr.put(it.toJson()) }
        sp(ctx).edit().putString(KEY_ALARMS, arr.toString()).apply()
    }

    // ------------------------------------------------------------------ Bedtime

    fun loadBedtime(ctx: Context): BedtimeConfig {
        val raw = sp(ctx).getString(KEY_BEDTIME, null) ?: return BedtimeConfig()
        return runCatching { BedtimeConfig.fromJson(JSONObject(raw)) }.getOrDefault(BedtimeConfig())
    }

    fun saveBedtime(ctx: Context, cfg: BedtimeConfig) {
        sp(ctx).edit().putString(KEY_BEDTIME, cfg.toJson().toString()).apply()
    }

    // ------------------------------------------------------------------ World cities

    fun loadWorldCityIds(ctx: Context): List<String> {
        val raw = sp(ctx).getString(KEY_CITIES, null) ?: return WorldCities.defaultIds
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i, "")
                    if (id.isNotBlank() && WorldCities.findById(id) != null) add(id)
                }
            }
        }.getOrDefault(WorldCities.defaultIds)
    }

    fun saveWorldCityIds(ctx: Context, ids: List<String>) {
        val arr = JSONArray()
        ids.distinct().forEach { arr.put(it) }
        sp(ctx).edit().putString(KEY_CITIES, arr.toString()).apply()
    }

    // ------------------------------------------------------------------ Timers & Favorites

    fun loadTimers(ctx: Context): List<TimerItem> {
        val raw = sp(ctx).getString(KEY_TIMERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(TimerItem.fromJson(it)) }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveTimers(ctx: Context, timers: List<TimerItem>) {
        val arr = JSONArray()
        timers.forEach { arr.put(it.toJson()) }
        sp(ctx).edit().putString(KEY_TIMERS, arr.toString()).apply()
    }

    fun loadFavoriteTimers(ctx: Context): List<FavoriteTimerItem> {
        val raw = sp(ctx).getString(KEY_FAV_TIMERS, null)
            ?: return FavoriteTimers.defaults(isArabic(ctx))
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(FavoriteTimerItem.fromJson(it)) }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveFavoriteTimers(ctx: Context, favs: List<FavoriteTimerItem>) {
        val arr = JSONArray()
        favs.forEach { arr.put(it.toJson()) }
        sp(ctx).edit().putString(KEY_FAV_TIMERS, arr.toString()).apply()
    }

    // ------------------------------------------------------------------ Stopwatch

    fun loadStopwatch(ctx: Context): StopwatchState {
        val raw = sp(ctx).getString(KEY_STOPWATCH, null) ?: return StopwatchState()
        return runCatching { StopwatchState.fromJson(JSONObject(raw)) }.getOrDefault(StopwatchState())
    }

    fun saveStopwatch(ctx: Context, state: StopwatchState) {
        sp(ctx).edit().putString(KEY_STOPWATCH, state.toJson().toString()).apply()
    }

    // ------------------------------------------------------------------ Pomodoro

    fun loadPomodoro(ctx: Context): PomodoroState {
        val raw = sp(ctx).getString(KEY_POMODORO, null) ?: return PomodoroState()
        return runCatching { PomodoroState.fromJson(JSONObject(raw)) }.getOrDefault(PomodoroState())
    }

    fun savePomodoro(ctx: Context, state: PomodoroState) {
        sp(ctx).edit().putString(KEY_POMODORO, state.toJson().toString()).apply()
    }
}
