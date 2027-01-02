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
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build

/**
 * Foreground service that rings an active alarm with gentle fade-in volume, vibration,
 * wake lock, and a full-screen lockscreen-capable SahlNotif alert.
 */
class AlarmRingingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentAlarmId: Long = -1L
    private var fadeStep = 0
    private var fadeStepsTotal = 30
    private val fadeRunnable = object : Runnable {
        override fun run() {
            fadeStep++
            val vol = (0.1f + 0.9f * (fadeStep.toFloat() / fadeStepsTotal.coerceAtLeast(1))).coerceIn(0.1f, 1.0f)
            runCatching { player?.setVolume(vol, vol) }
            if (fadeStep < fadeStepsTotal) {
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SahlNotif.ensureChannels(this)
        when (intent?.action) {
            ACTION_DISMISS -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, currentAlarmId)
                dismissAlarm(id)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SNOOZE -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, currentAlarmId)
                val snoozeMin = intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_MIN, ClockPrefs.defaultSnooze(this))
                snoozeAlarm(id, snoozeMin)
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                val alarmId = intent?.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L) ?: -1L
                val alarm = ClockPrefs.loadAlarms(this).firstOrNull { it.id == alarmId }
                if (alarm == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startRinging(alarm)
                return START_STICKY
            }
        }
    }

    private fun startRinging(alarm: AlarmItem) {
        stopMediaAndVibration()
        currentAlarmId = alarm.id

        // Clear any prior snooze stamp and prepare repeating reschedule immediately so we never miss next day.
        val alarms = ClockPrefs.loadAlarms(this).map {
            if (it.id == alarm.id) it.copy(snoozedUntilMs = 0L) else it
        }
        ClockPrefs.saveAlarms(this, alarms)

        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SahlClock:AlarmWakeLock")?.apply {
            setReferenceCounted(false)
            acquire(5 * 60_000L)
        }

        val notif = buildRingingNotification(alarm)
        startForeground(SahlNotif.ID_ALARM_RINGING, notif)

        // Start alarm sound with gentle fade-in volume (supports custom per-alarm or default ringtone).
        val customUriStr = alarm.ringtoneUri.ifBlank { ClockPrefs.defaultRingtone(this) }
        val customUri = if (customUriStr.isNotBlank()) runCatching { Uri.parse(customUriStr) }.getOrNull() else null
        val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val uri = customUri ?: fallbackUri
        runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                try {
                    setDataSource(this@AlarmRingingService, uri)
                } catch (_: Throwable) {
                    if (fallbackUri != null && uri != fallbackUri) {
                        setDataSource(this@AlarmRingingService, fallbackUri)
                    } else {
                        throw IllegalStateException("No alarm sound URI available")
                    }
                }
                isLooping = true
                val startVol = if (alarm.fadeInSeconds > 0) 0.1f else 1.0f
                setVolume(startVol, startVol)
                prepare()
                start()
            }
            if (alarm.fadeInSeconds > 0) {
                fadeStep = 0
                fadeStepsTotal = alarm.fadeInSeconds.coerceIn(5, 120)
                handler.postDelayed(fadeRunnable, 1000L)
            }
        }

        // Start vibration if enabled.
        if (alarm.vibrate) {
            vibrator = if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 650L, 450L), 0))
        }

        // Launch full-screen ringing activity directly if allowed.
        runCatching {
            startActivity(
                Intent(this, AlarmRingingActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                }
            )
        }

        // Auto-stop after 10 minutes to protect battery.
        handler.postDelayed({
            dismissAlarm(alarm.id)
            stopSelf()
        }, 10 * 60_000L)
    }

    private fun buildRingingNotification(alarm: AlarmItem): Notification {
        val c = ClockPrefs.localize(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val (h, m) = AlarmMath.displayHourMinute(
            alarm,
            fajrTodayMs = ClockPrefs.cachedFajrToday(this),
            fajrTomorrowMs = ClockPrefs.cachedFajrTomorrow(this),
            prayerTodayMap = ClockPrefs.cachedPrayersToday(this),
            prayerTomorrowMap = ClockPrefs.cachedPrayersTomorrow(this),
        )
        val (timeText, amPm) = NumeralFormatter.formatClock(
            h, m, ClockPrefs.is24h(this), arabic,
            c.getString(R.string.am), c.getString(R.string.pm),
        )
        val badge = if (amPm.isNotEmpty()) "$timeText $amPm" else timeText
        val title = alarm.label.ifBlank { c.getString(R.string.alarm_default_label) }
        val kicker = c.getString(R.string.alarm_ringing)
        val subtitle = if (alarm.isPrayerLinked) c.getString(R.string.prayer_connected)
        else AlarmMath.repeatSummary(alarm.repeatDays, ClockPrefs.isArabic(this))

        val fullScreenIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
        }
        val fullScreenPi = PendingIntent.getActivity(
            this,
            100,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissPi = PendingIntent.getBroadcast(
            this,
            101,
            Intent(this, AlarmReceiver::class.java).apply {
                action = AlarmScheduler.ACTION_DISMISS_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozePi = PendingIntent.getBroadcast(
            this,
            102,
            Intent(this, AlarmReceiver::class.java).apply {
                action = AlarmScheduler.ACTION_SNOOZE_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                putExtra(AlarmScheduler.EXTRA_SNOOZE_MIN, alarm.snoozeMinutes)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeLabel = c.getString(
            R.string.alarm_snooze_btn,
            NumeralFormatter.formatDigits(alarm.snoozeMinutes.toString(), arabic),
        )

        val b = Notification.Builder(this, SahlNotif.CH_ALARMS)
            .setCategory(Notification.CATEGORY_ALARM)
            .setPriority(Notification.PRIORITY_MAX)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)

        if (AlarmMath.canSnooze(alarm)) {
            b.addAction(Notification.Action.Builder(null, snoozeLabel, snoozePi).build())
        }
        // Only allow direct notification dismiss when the alarm has no smart dismiss challenge.
        if (!alarm.hasChallenge()) {
            b.addAction(Notification.Action.Builder(null, c.getString(R.string.alarm_dismiss), dismissPi).build())
        }

        return SahlNotif.applyAlertCard(c, b, kicker, badge, title, subtitle).build()
    }

    private fun dismissAlarm(alarmId: Long) {
        stopMediaAndVibration()
        val now = System.currentTimeMillis()
        val alarms = ClockPrefs.loadAlarms(this).map { a ->
            if (a.id == alarmId) {
                val clearedSkip = if (a.skipUntilMs <= now) 0L else a.skipUntilMs
                if (a.repeatDays == 0) a.copy(enabled = false, snoozedUntilMs = 0L, snoozeCount = 0, skipUntilMs = clearedSkip)
                else a.copy(enabled = true, snoozedUntilMs = 0L, snoozeCount = 0, skipUntilMs = clearedSkip)
            } else a
        }
        ClockPrefs.saveAlarms(this, alarms)
        val updated = alarms.firstOrNull { it.id == alarmId }
        if (updated != null && updated.enabled) AlarmScheduler.scheduleAlarm(this, updated)
        else AlarmScheduler.cancelAlarm(this, alarmId)
        if (updated?.isPrayerLinked == true) {
            val appCtx = applicationContext
            Thread {
                AlarmScheduler.rescheduleAllAlarms(appCtx, refreshFajr = true)
            }.start()
        }
        ClockWidgetProvider.updateAll(this)
        sendBroadcast(Intent(ACTION_RING_STATE_CHANGED).setPackage(packageName))
    }

    private fun snoozeAlarm(alarmId: Long, snoozeMin: Int) {
        val current = ClockPrefs.loadAlarms(this).firstOrNull { it.id == alarmId } ?: return
        if (!AlarmMath.canSnooze(current)) {
            return
        }
        stopMediaAndVibration()
        val target = AlarmMath.snoozeTriggerMillis(System.currentTimeMillis(), snoozeMin)
        val alarms = ClockPrefs.loadAlarms(this).map { a ->
            if (a.id == alarmId) a.copy(enabled = true, snoozedUntilMs = target, snoozeCount = a.snoozeCount + 1) else a
        }
        ClockPrefs.saveAlarms(this, alarms)
        alarms.firstOrNull { it.id == alarmId }?.let { AlarmScheduler.scheduleAlarm(this, it) }
        ClockWidgetProvider.updateAll(this)
        sendBroadcast(Intent(ACTION_RING_STATE_CHANGED).setPackage(packageName))
    }

    private fun stopMediaAndVibration() {
        handler.removeCallbacksAndMessages(null)
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(SahlNotif.ID_ALARM_RINGING)
        }
    }

    override fun onDestroy() {
        stopMediaAndVibration()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.sahl.clock.RING_START"
        const val ACTION_DISMISS = "com.sahl.clock.RING_DISMISS"
        const val ACTION_SNOOZE = "com.sahl.clock.RING_SNOOZE"
        const val ACTION_RING_STATE_CHANGED = "com.sahl.clock.RING_STATE_CHANGED"

        fun dismiss(ctx: Context, alarmId: Long) {
            ctx.startService(Intent(ctx, AlarmRingingService::class.java).apply {
                action = ACTION_DISMISS
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            })
        }

        fun snooze(ctx: Context, alarmId: Long, minutes: Int) {
            ctx.startService(Intent(ctx, AlarmRingingService::class.java).apply {
                action = ACTION_SNOOZE
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                putExtra(AlarmScheduler.EXTRA_SNOOZE_MIN, minutes)
            })
        }
    }
}
