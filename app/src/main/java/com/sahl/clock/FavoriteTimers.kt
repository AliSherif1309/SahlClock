package com.sahl.clock

/**
 * Pure-JVM helpers for saved favorite timers (e.g., Tea 3m, Coffee 5m, Focus 25m).
 */
object FavoriteTimers {
    fun defaults(isArabic: Boolean): List<FavoriteTimerItem> = listOf(
        FavoriteTimerItem(1001L, if (isArabic) "شاي" else "Tea", 3 * 60_000L),
        FavoriteTimerItem(1002L, if (isArabic) "قهوة" else "Coffee", 5 * 60_000L),
        FavoriteTimerItem(1003L, if (isArabic) "تركيز" else "Focus", 25 * 60_000L),
    )

    fun add(list: List<FavoriteTimerItem>, name: String, durationMs: Long, id: Long): List<FavoriteTimerItem> {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || durationMs < 1_000L) return list
        val item = FavoriteTimerItem(id = id, name = cleanName, durationMs = durationMs)
        return list + item
    }

    fun remove(list: List<FavoriteTimerItem>, id: Long): List<FavoriteTimerItem> =
        list.filterNot { it.id == id }

    fun toTimerItem(fav: FavoriteTimerItem, nowMs: Long): TimerItem =
        TimerEngine.create(
            id = nowMs,
            label = fav.name,
            durationMs = fav.durationMs,
            nowMs = nowMs,
            autoStart = true,
        )
}
