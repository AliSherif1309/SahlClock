package com.sahl.clock

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.time.Instant
import java.time.ZoneId

/**
 * Dark emerald + Sahl gold analog & digital clock home screen widget.
 */
class ClockWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> updateWidget(context, manager, id) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED -> updateAll(context)
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, ClockWidgetProvider::class.java))
            ids.forEach { updateWidget(context, manager, it) }
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val c = ClockPrefs.localize(context)
            val rv = RemoteViews(context.packageName, R.layout.widget_clock)

            val arabic = ClockPrefs.useArabicNumerals(context)
            val next = AlarmMath.findNextAlarm(
                alarms = ClockPrefs.loadAlarms(context),
                nowMs = System.currentTimeMillis(),
                zone = ZoneId.systemDefault(),
                fajrTodayMs = ClockPrefs.cachedFajrToday(context),
                fajrTomorrowMs = ClockPrefs.cachedFajrTomorrow(context),
            )
            val nextText = if (next != null) {
                val zdt = Instant.ofEpochMilli(next.second).atZone(ZoneId.systemDefault())
                val (t, ap) = NumeralFormatter.formatClock(
                    zdt.hour, zdt.minute, ClockPrefs.is24h(context), arabic,
                    c.getString(R.string.am), c.getString(R.string.pm),
                )
                val formatted = if (ap.isNotEmpty()) "$t $ap" else t
                "${c.getString(R.string.alarm_next_prefix)}: $formatted"
            } else {
                c.getString(R.string.widget_no_alarm)
            }
            rv.setTextViewText(R.id.widget_next_alarm, nextText)

            val openPi = PendingIntent.getActivity(
                context,
                400,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            rv.setOnClickPendingIntent(R.id.widget_root, openPi)

            manager.updateAppWidget(widgetId, rv)
        }
    }
}
