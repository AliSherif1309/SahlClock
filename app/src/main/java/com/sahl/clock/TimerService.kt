package com.sahl.clock

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build

/**
 * Foreground service maintaining the ongoing SahlNotif countdown for active timers
 * with Pause/Resume, Reset, and +1m actions, plus completion alert ringing.
 */
class TimerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var ringPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var alertTimerId: Long = -1L

    private val tickRunnable = object : Runnable {
        override fun run() {
            val timers = ClockPrefs.loadTimers(this@TimerService)
            val now = System.currentTimeMillis()
            val running = timers.filter { it.running && !it.finished }
            if (running.isEmpty() && ringPlayer == null) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            val anyJustFinished = running.firstOrNull { TimerEngine.isFinishedAt(it, now) }
            if (anyJustFinished != null) {
                handleFinished(anyJustFinished.id)
                return
            }
            if (running.isNotEmpty()) {
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(SahlNotif.ID_TIMER_LIVE, buildLiveNotification(running, now))
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SahlNotif.ensureChannels(this)
        val now = System.currentTimeMillis()
        when (intent?.action) {
            ACTION_PAUSE -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
                updateTimer(id) { TimerEngine.pause(it, now) }
            }
            ACTION_RESUME -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
                updateTimer(id) { TimerEngine.start(it, now) }
            }
            ACTION_RESET -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
                stopAlertSound()
                updateTimer(id) { TimerEngine.reset(it) }
            }
            ACTION_PLUS_ONE -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
                stopAlertSound()
                updateTimer(id) {
                    val boosted = TimerEngine.addMinute(it, now)
                    if (!it.running && it.finished) TimerEngine.start(boosted, now) else boosted
                }
            }
            ACTION_DISMISS_ALERT -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, alertTimerId)
                stopAlertSound()
                updateTimer(id) { if (it.finished) TimerEngine.reset(it) else it }
                alertTimerId = -1L
            }
            ACTION_TIMER_FINISHED -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
                handleFinished(id)
                return START_STICKY
            }
        }

        val running = ClockPrefs.loadTimers(this).filter { it.running && !it.finished }
        if (running.isNotEmpty()) {
            startForeground(SahlNotif.ID_TIMER_LIVE, buildLiveNotification(running, System.currentTimeMillis()))
            handler.removeCallbacks(tickRunnable)
            handler.postDelayed(tickRunnable, 1000L)
            return START_STICKY
        } else if (ringPlayer == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun updateTimer(id: Long, transform: (TimerItem) -> TimerItem) {
        val list = ClockPrefs.loadTimers(this).map { t ->
            if (t.id == id) {
                val next = transform(t)
                if (next.running && !next.finished) AlarmScheduler.scheduleTimer(this, next)
                else AlarmScheduler.cancelTimer(this, next.id)
                next
            } else t
        }
        ClockPrefs.saveTimers(this, list)
        sendBroadcast(Intent(ACTION_TIMERS_CHANGED).setPackage(packageName))
    }

    private fun handleFinished(timerId: Long) {
        val now = System.currentTimeMillis()
        val list = ClockPrefs.loadTimers(this).map {
            if (it.id == timerId) {
                AlarmScheduler.cancelTimer(this, it.id)
                TimerEngine.markFinished(it, now)
            } else it
        }
        ClockPrefs.saveTimers(this, list)
        val finished = list.firstOrNull { it.id == timerId }
        sendBroadcast(Intent(ACTION_TIMERS_CHANGED).setPackage(packageName))
        if (finished == null) {
            stopSelf()
            return
        }
        alertTimerId = timerId
        startForeground(SahlNotif.ID_TIMER_ALERT, buildFinishedNotification(finished))
        startAlertSound()
    }

    private fun startAlertSound() {
        stopAlertSound()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        runCatching {
            ringPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@TimerService, uri)
                isLooping = true
                prepare()
                start()
            }
        }
        vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 450L, 350L), 0))
    }

    private fun stopAlertSound() {
        runCatching {
            ringPlayer?.stop()
            ringPlayer?.release()
        }
        ringPlayer = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(SahlNotif.ID_TIMER_ALERT)
        }
    }

    private fun buildLiveNotification(running: List<TimerItem>, nowMs: Long): Notification {
        val c = ClockPrefs.localize(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val primary = running.minByOrNull { TimerEngine.remainingAt(it, nowMs) } ?: running.first()
        val rem = TimerEngine.remainingAt(primary, nowMs)
        val timeText = NumeralFormatter.formatDuration(rem, arabic)
        val title = primary.label.ifBlank { c.getString(R.string.timer_default_label) }
        val kicker = if (running.size > 1) {
            c.getString(R.string.timer_active_count, NumeralFormatter.formatDigits(running.size.toString(), arabic))
        } else c.getString(R.string.tab_timer)

        val openPi = PendingIntent.getActivity(
            this, 200,
            Intent(this, MainActivity::class.java).apply { putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TIMER) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pausePi = actionPi(201, ACTION_PAUSE, primary.id)
        val resetPi = actionPi(202, ACTION_RESET, primary.id)
        val plusOnePi = actionPi(203, ACTION_PLUS_ONE, primary.id)

        val b = Notification.Builder(this, SahlNotif.CH_TIMERS_LIVE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, c.getString(R.string.timer_pause), pausePi).build())
            .addAction(Notification.Action.Builder(null, c.getString(R.string.timer_reset), resetPi).build())
            .addAction(Notification.Action.Builder(null, c.getString(R.string.timer_plus_one), plusOnePi).build())

        return SahlNotif.applyLiveCard(c, b, kicker, title, timeText).build()
    }

    private fun buildFinishedNotification(timer: TimerItem): Notification {
        val c = ClockPrefs.localize(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val title = timer.label.ifBlank { c.getString(R.string.timer_default_label) }
        val openPi = PendingIntent.getActivity(
            this, 210,
            Intent(this, MainActivity::class.java).apply { putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TIMER) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissPi = actionPi(211, ACTION_DISMISS_ALERT, timer.id)
        val plusOnePi = actionPi(212, ACTION_PLUS_ONE, timer.id)

        val b = Notification.Builder(this, SahlNotif.CH_TIMERS_ALERT)
            .setCategory(Notification.CATEGORY_ALARM)
            .setPriority(Notification.PRIORITY_MAX)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, c.getString(R.string.timer_plus_one), plusOnePi).build())
            .addAction(Notification.Action.Builder(null, c.getString(R.string.timer_dismiss), dismissPi).build())

        return SahlNotif.applyAlertCard(
            c, b,
            kicker = c.getString(R.string.tab_timer),
            badge = NumeralFormatter.formatDuration(0L, arabic),
            title = title,
            subtitle = c.getString(R.string.timer_finished),
        ).build()
    }

    private fun actionPi(reqCode: Int, action: String, timerId: Long): PendingIntent =
        PendingIntent.getService(
            this, reqCode,
            Intent(this, TimerService::class.java).apply {
                this.action = action
                putExtra(AlarmScheduler.EXTRA_TIMER_ID, timerId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopAlertSound()
        super.onDestroy()
    }

    companion object {
        const val ACTION_SYNC = "com.sahl.clock.TIMER_SYNC"
        const val ACTION_PAUSE = "com.sahl.clock.TIMER_PAUSE"
        const val ACTION_RESUME = "com.sahl.clock.TIMER_RESUME"
        const val ACTION_RESET = "com.sahl.clock.TIMER_RESET"
        const val ACTION_PLUS_ONE = "com.sahl.clock.TIMER_PLUS_ONE"
        const val ACTION_DISMISS_ALERT = "com.sahl.clock.TIMER_DISMISS"
        const val ACTION_TIMER_FINISHED = "com.sahl.clock.TIMER_FINISHED"
        const val ACTION_TIMERS_CHANGED = "com.sahl.clock.TIMERS_CHANGED"

        fun sync(ctx: Context) {
            val running = ClockPrefs.loadTimers(ctx).any { it.running && !it.finished }
            if (running) {
                runCatching { ctx.startForegroundService(Intent(ctx, TimerService::class.java).apply { action = ACTION_SYNC }) }
            } else {
                runCatching { ctx.stopService(Intent(ctx, TimerService::class.java)) }
            }
        }

        fun dismissAlert(ctx: Context, timerId: Long) {
            runCatching {
                ctx.startService(Intent(ctx, TimerService::class.java).apply {
                    action = ACTION_DISMISS_ALERT
                    putExtra(AlarmScheduler.EXTRA_TIMER_ID, timerId)
                })
            }
        }
    }
}
