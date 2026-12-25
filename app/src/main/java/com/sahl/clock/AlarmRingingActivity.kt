package com.sahl.clock

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Full-screen lockscreen-capable ringing screen in Classic Sahl palette.
 */
class AlarmRingingActivity : Activity() {
    private var alarmId: Long = -1L
    private var pulseAnim: ObjectAnimator? = null
    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            finish()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ClockPrefs.localize(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableLockscreenDisplay()
        ClockUi.edgeToEdge(this)

        alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
        val alarm = ClockPrefs.loadAlarms(this).firstOrNull { it.id == alarmId }
        val p = ClockUi.Palette(dark = true)
        val arabic = ClockPrefs.useArabicNumerals(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(ClockUi.DARK_BG)
            setPadding(ClockUi.dp(this@AlarmRingingActivity, 24), ClockUi.dp(this@AlarmRingingActivity, 32),
                ClockUi.dp(this@AlarmRingingActivity, 24), ClockUi.dp(this@AlarmRingingActivity, 32))
            layoutDirection = if (ClockPrefs.isArabic(this@AlarmRingingActivity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        ClockUi.applyInsets(root)

        // Pulsing Sahl Seal Emblem
        val sealFrame = FrameLayout(this).apply {
            background = ClockUi.oval(ClockUi.DARK_SURFACE_ALT, ClockUi.dp(this@AlarmRingingActivity, 2), ClockUi.GOLD)
        }
        val emblem = ImageView(this).apply {
            setImageResource(R.drawable.ic_sahl_fg)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        sealFrame.addView(emblem, FrameLayout.LayoutParams(ClockUi.dp(this, 112), ClockUi.dp(this, 112), Gravity.CENTER))
        root.addView(sealFrame, LinearLayout.LayoutParams(ClockUi.dp(this, 128), ClockUi.dp(this, 128)).apply {
            topMargin = ClockUi.dp(this@AlarmRingingActivity, 44)
        })

        pulseAnim = ObjectAnimator.ofFloat(sealFrame, View.SCALE_X, 1f, 1.07f).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
        ObjectAnimator.ofFloat(sealFrame, View.SCALE_Y, 1f, 1.07f).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }

        // Kicker
        root.addView(ClockUi.label(this, getString(R.string.alarm_ringing), p, 14f, bold = true, color = p.emerald).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, ClockUi.lp(top = ClockUi.dp(this, 24)))

        // Big Time Display
        val (h, m) = if (alarm != null) {
            AlarmMath.displayHourMinute(
                alarm,
                fajrTodayMs = ClockPrefs.cachedFajrToday(this),
                fajrTomorrowMs = ClockPrefs.cachedFajrTomorrow(this),
            )
        } else {
            val cal = java.util.Calendar.getInstance()
            cal.get(java.util.Calendar.HOUR_OF_DAY) to cal.get(java.util.Calendar.MINUTE)
        }
        val (timeText, amPm) = NumeralFormatter.formatClock(
            h, m, ClockPrefs.is24h(this), arabic, getString(R.string.am), getString(R.string.pm),
        )
        root.addView(TextView(this).apply {
            text = timeText
            textSize = 68f
            setTextColor(p.ink)
            setTypeface(ClockUi.font(this@AlarmRingingActivity), Typeface.BOLD)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, ClockUi.lp(top = ClockUi.dp(this, 8)))

        if (amPm.isNotEmpty()) {
            root.addView(ClockUi.label(this, amPm, p, 20f, bold = true, color = p.emerald).apply {
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
            })
        }

        // Label + optional prayer badge
        val alarmLabel = alarm?.label?.ifBlank { getString(R.string.alarm_default_label) }
            ?: getString(R.string.alarm_default_label)
        root.addView(ClockUi.label(this, alarmLabel, p, 20f, bold = true, color = p.ink).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, ClockUi.lp(top = ClockUi.dp(this, 14)))

        if (alarm?.isPrayerLinked == true) {
            root.addView(ClockUi.chip(this, getString(R.string.prayer_connected), p, selected = true, iconRes = R.drawable.ic_mosque) {},
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = ClockUi.dp(this@AlarmRingingActivity, 10)
                })
        }

        // Spacer
        root.addView(View(this), ClockUi.lp(MATCH_PARENT, 0, 1f))

        // Snooze pills (5m / 10m / 15m)
        val snoozeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(5, 10, 15).forEachIndexed { idx, mins ->
            val lbl = getString(R.string.alarm_snooze_btn, NumeralFormatter.formatDigits(mins.toString(), arabic))
            val btn = ClockUi.pillButton(this, lbl, primary = false, p = p, iconRes = R.drawable.ic_snooze) {
                AlarmRingingService.snooze(this, alarmId, mins)
                finish()
            }
            snoozeRow.addView(btn, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) ClockUi.dp(this, 8) else 0))
        }
        root.addView(snoozeRow, ClockUi.lp(bottom = ClockUi.dp(this, 16)))

        // Primary Dismiss Button
        val dismissBtn = ClockUi.pillButton(this, getString(R.string.alarm_dismiss), primary = true, p = p, iconRes = R.drawable.ic_check) {
            AlarmRingingService.dismiss(this, alarmId)
            finish()
        }.apply {
            minimumHeight = ClockUi.dp(this@AlarmRingingActivity, 58)
        }
        root.addView(dismissBtn, ClockUi.lp(bottom = ClockUi.dp(this, 16)))

        setContentView(root)
        ClockUi.applySystemBarAppearance(this, p)
        ClockUi.applyFont(root)

        val filter = IntentFilter(AlarmRingingService.ACTION_RING_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(closeReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(closeReceiver, filter)
    }

    private fun enableLockscreenDisplay() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDestroy() {
        pulseAnim?.cancel()
        runCatching { unregisterReceiver(closeReceiver) }
        super.onDestroy()
    }
}
