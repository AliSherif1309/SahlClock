package com.sahl.clock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.widget.RemoteViews

/**
 * Shared emerald/gold notification helper matching SahlAdhan / SahlTasks visual language.
 * Uses pure-white 78x78 seal ic_sahl_notif.xml and RemoteViews cards with Thmanyah font.
 */
object SahlNotif {
    const val EMERALD = 0xFF0B5D4B.toInt()
    const val GOLD = 0xFFE2C25B.toInt()

    const val CH_ALARMS = "sahl_clock_alarms"
    const val CH_TIMERS_LIVE = "sahl_clock_timers_live"
    const val CH_TIMERS_ALERT = "sahl_clock_timers_alert"
    const val CH_STOPWATCH = "sahl_clock_stopwatch"
    const val CH_BEDTIME = "sahl_clock_bedtime"

    const val ID_ALARM_RINGING = 1001
    const val ID_TIMER_LIVE = 2001
    const val ID_TIMER_ALERT = 2002
    const val ID_STOPWATCH_LIVE = 3001
    const val ID_BEDTIME_REMINDER = 4001
    const val ID_POMODORO_ALERT = 5001

    fun ensureChannels(ctx: Context) {
        val c = ClockPrefs.localize(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return

        val alarmChannel = NotificationChannel(
            CH_ALARMS,
            c.getString(R.string.alarm_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = c.getString(R.string.alarm_channel_desc)
            enableVibration(false)
            setSound(null, null as AudioAttributes?) // AlarmRingingService plays sound with fade-in.
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }

        val timerLiveChannel = NotificationChannel(
            CH_TIMERS_LIVE,
            c.getString(R.string.timer_channel_live),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val timerAlertChannel = NotificationChannel(
            CH_TIMERS_ALERT,
            c.getString(R.string.timer_channel_alert),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null) // TimerService handles completion tone.
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val swChannel = NotificationChannel(
            CH_STOPWATCH,
            c.getString(R.string.sw_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val bedtimeChannel = NotificationChannel(
            CH_BEDTIME,
            c.getString(R.string.bedtime_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = c.getString(R.string.bedtime_channel_desc)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannel(alarmChannel)
        nm.createNotificationChannel(timerLiveChannel)
        nm.createNotificationChannel(timerAlertChannel)
        nm.createNotificationChannel(swChannel)
        nm.createNotificationChannel(bedtimeChannel)
    }

    fun applyAlertCard(
        ctx: Context,
        builder: Notification.Builder,
        kicker: String,
        badge: String,
        title: String,
        subtitle: String,
    ): Notification.Builder {
        builder.setSmallIcon(R.drawable.ic_sahl_notif)
            .setColor(GOLD)
            .setContentTitle(title)
            .setContentText(subtitle)
        runCatching {
            val rv = RemoteViews(ctx.packageName, R.layout.sahl_notif_alert).apply {
                setTextViewText(R.id.notif_kicker, kicker)
                setTextViewText(R.id.notif_badge, badge)
                setTextViewText(R.id.notif_title, title)
                setTextViewText(R.id.notif_subtitle, subtitle)
            }
            builder.setStyle(Notification.DecoratedCustomViewStyle())
                .setCustomContentView(rv)
                .setCustomBigContentView(rv)
        }
        return builder
    }

    fun applyLiveCard(
        ctx: Context,
        builder: Notification.Builder,
        kicker: String,
        title: String,
        timeText: String,
    ): Notification.Builder {
        builder.setSmallIcon(R.drawable.ic_sahl_notif)
            .setColor(EMERALD)
            .setContentTitle(title)
            .setContentText(timeText)
        runCatching {
            val rv = RemoteViews(ctx.packageName, R.layout.sahl_notif_live).apply {
                setTextViewText(R.id.live_kicker, kicker)
                setTextViewText(R.id.live_title, title)
                setTextViewText(R.id.live_time, timeText)
            }
            builder.setStyle(Notification.DecoratedCustomViewStyle())
                .setCustomContentView(rv)
                .setCustomBigContentView(rv)
        }
        return builder
    }
}
