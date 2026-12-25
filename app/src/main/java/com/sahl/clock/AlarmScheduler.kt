package com.sahl.clock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.ZoneId

/**
 * Schedules exact alarms via AlarmManager.setAlarmClock (shows on system status bar & lockscreen)
 * and exact timer completion alarms.
 */
object AlarmScheduler {
    const val ACTION_FIRE_ALARM = "com.sahl.clock.ACTION_FIRE_ALARM"
    const val ACTION_DISMISS_ALARM = "com.sahl.clock.ACTION_DISMISS_ALARM"
    const val ACTION_SNOOZE_ALARM = "com.sahl.clock.ACTION_SNOOZE_ALARM"
    const val ACTION_FIRE_TIMER = "com.sahl.clock.ACTION_FIRE_TIMER"

    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_SNOOZE_MIN = "snooze_min"
    const val EXTRA_TIMER_ID = "timer_id"

    private const val RC_TIMER_BASE = 20_000

    fun alarmRequestCode(alarmId: Long): Int = ((alarmId and 0x3FFF) + 1000).toInt()
    fun timerRequestCode(timerId: Long): Int = RC_TIMER_BASE + (timerId and 0x3FFF).toInt()

    private fun alarmPendingIntent(ctx: Context, alarmId: Long): PendingIntent {
        val intent = Intent(ctx, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE_ALARM
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            alarmRequestCode(alarmId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun showAppPendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            ctx,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun scheduleAlarm(
        ctx: Context,
        alarm: AlarmItem,
        fajrTodayMs: Long = ClockPrefs.cachedFajrToday(ctx),
        fajrTomorrowMs: Long = ClockPrefs.cachedFajrTomorrow(ctx),
    ): Long? {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return null
        val trigger = AlarmMath.nextTriggerMillis(
            alarm = alarm,
            nowMs = System.currentTimeMillis(),
            zone = ZoneId.systemDefault(),
            fajrTodayMs = fajrTodayMs,
            fajrTomorrowMs = fajrTomorrowMs,
        )
        val pi = alarmPendingIntent(ctx, alarm.id)
        if (trigger == null) {
            am.cancel(pi)
            return null
        }
        val info = AlarmManager.AlarmClockInfo(trigger, showAppPendingIntent(ctx))
        runCatching { am.setAlarmClock(info, pi) }
        return trigger
    }

    fun cancelAlarm(ctx: Context, alarmId: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(alarmPendingIntent(ctx, alarmId))
    }

    fun rescheduleAllAlarms(ctx: Context, refreshFajr: Boolean = false) {
        val fajr = if (refreshFajr) {
            AdhanUnionClient.queryFajr(ctx)
        } else {
            AdhanUnionClient.FajrInfo(
                todayMs = ClockPrefs.cachedFajrToday(ctx),
                tomorrowMs = ClockPrefs.cachedFajrTomorrow(ctx),
                fromUnion = ClockPrefs.cachedFajrFromUnion(ctx),
            )
        }
        val alarms = ClockPrefs.loadAlarms(ctx)
        alarms.forEach { alarm ->
            if (alarm.enabled) scheduleAlarm(ctx, alarm, fajr.todayMs, fajr.tomorrowMs)
            else cancelAlarm(ctx, alarm.id)
        }
        ClockWidgetProvider.updateAll(ctx)
    }

    // ------------------------------------------------------------------ Timer exact completion

    private fun timerPendingIntent(ctx: Context, timerId: Long): PendingIntent {
        val intent = Intent(ctx, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE_TIMER
            putExtra(EXTRA_TIMER_ID, timerId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            timerRequestCode(timerId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun scheduleTimer(ctx: Context, timer: TimerItem) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = timerPendingIntent(ctx, timer.id)
        if (!timer.running || timer.finished || timer.endEpochMs <= System.currentTimeMillis()) {
            am.cancel(pi)
            return
        }
        runCatching {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endEpochMs, pi)
        }
    }

    fun cancelTimer(ctx: Context, timerId: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(timerPendingIntent(ctx, timerId))
    }

    fun rescheduleAllTimers(ctx: Context) {
        val now = System.currentTimeMillis()
        ClockPrefs.loadTimers(ctx).forEach { t ->
            if (t.running && t.endEpochMs > now) scheduleTimer(ctx, t)
            else cancelTimer(ctx, t.id)
        }
    }

    fun canScheduleExact(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return true
        return if (android.os.Build.VERSION.SDK_INT >= 31) am.canScheduleExactAlarms() else true
    }
}
