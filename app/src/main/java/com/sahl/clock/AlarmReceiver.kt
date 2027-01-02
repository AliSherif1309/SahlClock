package com.sahl.clock

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles alarm triggers, notification Dismiss/Snooze actions, and timer completion triggers.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        when (action) {
            AlarmScheduler.ACTION_FIRE_ALARM -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                if (alarmId < 0L) return
                val svc = Intent(context, AlarmRingingService::class.java).apply {
                    this.action = AlarmRingingService.ACTION_START
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                }
                context.startForegroundService(svc)
                // Recompute & reschedule all prayer-anchored alarms cleanly when an alarm fires.
                val pending = goAsync()
                val appCtx = context.applicationContext
                Thread {
                    try {
                        AlarmScheduler.rescheduleAllAlarms(appCtx, refreshFajr = true)
                    } finally {
                        pending.finish()
                    }
                }.start()
            }

            AlarmScheduler.ACTION_DISMISS_ALARM -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                context.startService(
                    Intent(context, AlarmRingingService::class.java).apply {
                        this.action = AlarmRingingService.ACTION_DISMISS
                        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                    }
                )
            }

            AlarmScheduler.ACTION_SNOOZE_ALARM -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                val snoozeMin = intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_MIN, ClockPrefs.defaultSnooze(context))
                context.startService(
                    Intent(context, AlarmRingingService::class.java).apply {
                        this.action = AlarmRingingService.ACTION_SNOOZE
                        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                        putExtra(AlarmScheduler.EXTRA_SNOOZE_MIN, snoozeMin)
                    }
                )
            }

            AlarmScheduler.ACTION_FIRE_TIMER -> {
                val timerId = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
                if (timerId < 0L) return
                val svc = Intent(context, TimerService::class.java).apply {
                    this.action = TimerService.ACTION_TIMER_FINISHED
                    putExtra(AlarmScheduler.EXTRA_TIMER_ID, timerId)
                }
                context.startForegroundService(svc)
            }

            AlarmScheduler.ACTION_BEDTIME_REMINDER -> {
                SahlNotif.ensureChannels(context)
                val c = ClockPrefs.localize(context)
                val cfg = ClockPrefs.loadBedtime(context)
                val arabic = ClockPrefs.useArabicNumerals(context)
                val (bt, bap) = NumeralFormatter.formatClock(
                    cfg.bedHour, cfg.bedMinute, ClockPrefs.is24h(context), arabic,
                    c.getString(R.string.am), c.getString(R.string.pm),
                )
                val badge = if (bap.isNotEmpty()) "$bt $bap" else bt
                val openPi = PendingIntent.getActivity(
                    context,
                    401,
                    Intent(context, NightstandActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val (dh, dm) = BedtimeMath.durationParts(cfg)
                val sub = c.getString(
                    R.string.bedtime_notif_body,
                    NumeralFormatter.formatDigits(dh.toString(), arabic),
                    NumeralFormatter.formatDigits(dm.toString(), arabic),
                )
                val b = Notification.Builder(context, SahlNotif.CH_BEDTIME)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setPriority(Notification.PRIORITY_DEFAULT)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setAutoCancel(true)
                    .setContentIntent(openPi)
                    .addAction(Notification.Action.Builder(null, c.getString(R.string.nightstand_open), openPi).build())
                val notif = SahlNotif.applyLiveCard(
                    c, b,
                    c.getString(R.string.bedtime_title),
                    c.getString(R.string.bedtime_notif_title),
                    badge,
                ).setContentText(sub).build()
                runCatching {
                    context.getSystemService(NotificationManager::class.java)
                        ?.notify(SahlNotif.ID_BEDTIME_REMINDER, notif)
                }
                // Schedule next night's reminder.
                AlarmScheduler.scheduleBedtimeReminder(context)
            }

            AlarmScheduler.ACTION_FIRE_POMODORO -> {
                SahlNotif.ensureChannels(context)
                val now = System.currentTimeMillis()
                val cur = ClockPrefs.loadPomodoro(context)
                if (!cur.running || cur.endEpochMs > now + 2_000L) return
                val next = PomodoroEngine.advancePhase(cur, now, autoStart = false, creditFocus = true)
                ClockPrefs.savePomodoro(context, next)
                AlarmScheduler.cancelPomodoro(context)

                val c = ClockPrefs.localize(context)
                val arabic = ClockPrefs.useArabicNumerals(context)
                val phaseLabel = when (next.phase) {
                    PomodoroPhase.FOCUS -> c.getString(R.string.pomo_focus)
                    PomodoroPhase.SHORT_BREAK -> c.getString(R.string.pomo_short_break)
                    PomodoroPhase.LONG_BREAK -> c.getString(R.string.pomo_long_break)
                }
                val openPi = PendingIntent.getActivity(
                    context,
                    501,
                    Intent(context, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TIMER)
                        putExtra(MainActivity.EXTRA_TIMER_FOCUS, true)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val badge = NumeralFormatter.formatDuration(PomodoroEngine.phaseDurationMs(next), arabic)
                val b = Notification.Builder(context, SahlNotif.CH_TIMERS_ALERT)
                    .setCategory(Notification.CATEGORY_ALARM)
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setAutoCancel(true)
                    .setContentIntent(openPi)
                val notif = SahlNotif.applyAlertCard(
                    c, b,
                    kicker = c.getString(R.string.timer_mode_focus),
                    badge = badge,
                    title = c.getString(R.string.pomo_notif_done),
                    subtitle = phaseLabel,
                ).build()
                runCatching {
                    context.getSystemService(NotificationManager::class.java)
                        ?.notify(SahlNotif.ID_POMODORO_ALERT, notif)
                }
                context.sendBroadcast(Intent(TimerService.ACTION_TIMERS_CHANGED).setPackage(context.packageName))
            }
        }
    }
}
