package com.sahl.clock

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Ongoing SahlNotif indicator for the stopwatch when running in the background.
 */
class StopwatchService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            val state = ClockPrefs.loadStopwatch(this@StopwatchService)
            if (!state.running) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(SahlNotif.ID_STOPWATCH_LIVE, buildNotification(state))
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SahlNotif.ensureChannels(this)
        val now = System.currentTimeMillis()
        when (intent?.action) {
            ACTION_PAUSE -> {
                val next = StopwatchEngine.pause(ClockPrefs.loadStopwatch(this), now)
                ClockPrefs.saveStopwatch(this, next)
                sendBroadcast(Intent(ACTION_SW_CHANGED).setPackage(packageName))
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_LAP -> {
                val next = StopwatchEngine.lap(ClockPrefs.loadStopwatch(this), now)
                ClockPrefs.saveStopwatch(this, next)
                sendBroadcast(Intent(ACTION_SW_CHANGED).setPackage(packageName))
            }
            ACTION_RESET -> {
                ClockPrefs.saveStopwatch(this, StopwatchEngine.reset())
                sendBroadcast(Intent(ACTION_SW_CHANGED).setPackage(packageName))
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val state = ClockPrefs.loadStopwatch(this)
        if (!state.running) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(SahlNotif.ID_STOPWATCH_LIVE, buildNotification(state))
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, 1000L)
        return START_STICKY
    }

    private fun buildNotification(state: StopwatchState): Notification {
        val c = ClockPrefs.localize(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val elapsed = StopwatchEngine.elapsedAt(state, System.currentTimeMillis())
        val timeText = NumeralFormatter.formatStopwatchMain(elapsed, arabic)

        val openPi = PendingIntent.getActivity(
            this, 300,
            Intent(this, MainActivity::class.java).apply { putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_STOPWATCH) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pausePi = actionPi(301, ACTION_PAUSE)
        val lapPi = actionPi(302, ACTION_LAP)
        val resetPi = actionPi(303, ACTION_RESET)

        val b = Notification.Builder(this, SahlNotif.CH_STOPWATCH)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, c.getString(R.string.sw_pause), pausePi).build())
            .addAction(Notification.Action.Builder(null, c.getString(R.string.sw_lap), lapPi).build())
            .addAction(Notification.Action.Builder(null, c.getString(R.string.sw_reset), resetPi).build())

        return SahlNotif.applyLiveCard(
            c, b,
            kicker = c.getString(R.string.tab_stopwatch),
            title = c.getString(R.string.sw_running_notif),
            timeText = timeText,
        ).build()
    }

    private fun actionPi(rc: Int, action: String): PendingIntent =
        PendingIntent.getService(
            this, rc,
            Intent(this, StopwatchService::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val ACTION_SYNC = "com.sahl.clock.SW_SYNC"
        const val ACTION_PAUSE = "com.sahl.clock.SW_PAUSE"
        const val ACTION_LAP = "com.sahl.clock.SW_LAP"
        const val ACTION_RESET = "com.sahl.clock.SW_RESET"
        const val ACTION_SW_CHANGED = "com.sahl.clock.SW_CHANGED"

        fun sync(ctx: Context) {
            if (ClockPrefs.loadStopwatch(ctx).running) {
                runCatching { ctx.startForegroundService(Intent(ctx, StopwatchService::class.java).apply { action = ACTION_SYNC }) }
            } else {
                runCatching { ctx.stopService(Intent(ctx, StopwatchService::class.java)) }
            }
        }
    }
}
