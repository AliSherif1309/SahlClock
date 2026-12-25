package com.sahl.clock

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
        }
    }
}
