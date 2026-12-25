package com.sahl.clock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Reschedules all enabled alarms and active timers after reboot, time/timezone/date changes,
 * app update, or exact-alarm permission changes. Also refreshes SahlAdhan Fajr times and widget.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                SahlNotif.ensureChannels(context)
                AlarmScheduler.rescheduleAllAlarms(context, refreshFajr = true)
                AlarmScheduler.rescheduleAllTimers(context)
                if (ClockPrefs.loadTimers(context).any { it.running && !it.finished }) {
                    TimerService.sync(context)
                }
                if (ClockPrefs.loadStopwatch(context).running) {
                    StopwatchService.sync(context)
                }
                ClockWidgetProvider.updateAll(context)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
