package com.sahl.clock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Listens for SahlAdhan's `com.sahl.adhan.action.PRAYER_STATE_CHANGED` broadcast and
 * recomputes + reschedules all prayer-anchored alarms cleanly.
 */
class PrayerStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AdhanUnionClient.ACTION_PRAYER_STATE_CHANGED) return
        val pending = goAsync()
        Thread {
            try {
                AlarmScheduler.rescheduleAllAlarms(context.applicationContext, refreshFajr = true)
                context.sendBroadcast(
                    Intent(AdhanUnionClient.ACTION_PRAYERS_UPDATED).setPackage(context.packageName)
                )
            } finally {
                pending.finish()
            }
        }.start()
    }
}
