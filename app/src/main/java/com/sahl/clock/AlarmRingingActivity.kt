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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.KeyEvent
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
 * Supports:
 * - Smart Dismiss Challenges: Math Problem (Easy/Medium with custom dark keypad) & Shake Phone (5..15 shakes)
 * - Optional Flip-to-Snooze & Volume-Down-to-Snooze
 * - Live prayer badge for all 6 SahlAdhan prayers
 */
class AlarmRingingActivity : Activity(), SensorEventListener {
    private var alarmId: Long = -1L
    private var alarm: AlarmItem? = null
    private var pulseAnimX: ObjectAnimator? = null
    private var pulseAnimY: ObjectAnimator? = null

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null

    // Challenge state
    private var mathProblem: DismissChallenge.MathProblem? = null
    private var mathInput = StringBuilder()
    private var mathAnswerTv: TextView? = null
    private var mathPromptTv: TextView? = null
    private var mathFeedbackTv: TextView? = null

    private var shakeCount = 0
    private var shakeTarget = 10
    private var lastShakeMs = 0L
    private var shakeRing: ClockUi.RingProgressView? = null
    private var shakeCountTv: TextView? = null

    // Flip-to-snooze state (requires starting upright then staying face-down briefly)
    private var sawUpright = false
    private var faceDownSinceMs = 0L
    private var snoozeTriggered = false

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
        alarm = ClockPrefs.loadAlarms(this).firstOrNull { it.id == alarmId }
        val currentAlarm = alarm
        val p = ClockUi.Palette(dark = true)
        val arabic = ClockPrefs.useArabicNumerals(this)

        sensorManager = getSystemService(SensorManager::class.java)
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(ClockUi.DARK_BG)
            setPadding(ClockUi.dp(this@AlarmRingingActivity, 22), ClockUi.dp(this@AlarmRingingActivity, 20),
                ClockUi.dp(this@AlarmRingingActivity, 22), ClockUi.dp(this@AlarmRingingActivity, 20))
            layoutDirection = if (ClockPrefs.isArabic(this@AlarmRingingActivity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        ClockUi.applyInsets(root)

        val hasChallenge = currentAlarm?.hasChallenge() == true

        // Pulsing Sahl Seal Emblem (smaller when a challenge panel is active)
        val sealSize = if (hasChallenge) 74 else 124
        val fgSize = if (hasChallenge) 64 else 108
        val sealFrame = FrameLayout(this).apply {
            background = ClockUi.oval(ClockUi.DARK_SURFACE_ALT, ClockUi.dp(this@AlarmRingingActivity, 2), ClockUi.GOLD)
        }
        val emblem = ImageView(this).apply {
            setImageResource(R.drawable.ic_sahl_fg)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        sealFrame.addView(emblem, FrameLayout.LayoutParams(ClockUi.dp(this, fgSize), ClockUi.dp(this, fgSize), Gravity.CENTER))
        root.addView(sealFrame, LinearLayout.LayoutParams(ClockUi.dp(this, sealSize), ClockUi.dp(this, sealSize)).apply {
            topMargin = ClockUi.dp(this@AlarmRingingActivity, if (hasChallenge) 12 else 36)
        })

        pulseAnimX = ObjectAnimator.ofFloat(sealFrame, View.SCALE_X, 1f, 1.07f).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
        pulseAnimY = ObjectAnimator.ofFloat(sealFrame, View.SCALE_Y, 1f, 1.07f).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }

        // Kicker
        root.addView(ClockUi.label(this, getString(R.string.alarm_ringing), p, 13f, bold = true, color = p.emerald).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, ClockUi.lp(top = ClockUi.dp(this, if (hasChallenge) 10 else 22)))

        // Big Time Display
        val prayerInfo = ClockPrefs.cachedPrayerInfo(this)
        val (h, m) = if (currentAlarm != null) {
            AlarmMath.displayHourMinute(
                currentAlarm,
                fajrTodayMs = prayerInfo.todayMs,
                fajrTomorrowMs = prayerInfo.tomorrowMs,
                prayerTodayMap = prayerInfo.todayByPrayer,
                prayerTomorrowMap = prayerInfo.tomorrowByPrayer,
            )
        } else {
            val cal = java.util.Calendar.getInstance()
            cal.get(java.util.Calendar.HOUR_OF_DAY) to cal.get(java.util.Calendar.MINUTE)
        }
        val (timeText, amPm) = NumeralFormatter.formatClock(
            h, m, ClockPrefs.is24h(this), arabic, getString(R.string.am), getString(R.string.pm),
        )
        root.addView(TextView(this).apply {
            text = if (amPm.isNotEmpty()) "$timeText $amPm" else timeText
            textSize = if (hasChallenge) 42f else 62f
            setTextColor(p.ink)
            setTypeface(ClockUi.font(this@AlarmRingingActivity), Typeface.BOLD)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, ClockUi.lp(top = ClockUi.dp(this, 4)))

        // Label + optional prayer badge
        val alarmLabel = currentAlarm?.label?.ifBlank { getString(R.string.alarm_default_label) }
            ?: getString(R.string.alarm_default_label)
        root.addView(ClockUi.label(this, alarmLabel, p, if (hasChallenge) 16f else 20f, bold = true, color = p.ink).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, ClockUi.lp(top = ClockUi.dp(this, 6)))

        if (currentAlarm?.isPrayerLinked == true) {
            val pName = prayerDisplayName(currentAlarm.prayerName())
            root.addView(ClockUi.chip(this, pName, p, selected = true, iconRes = R.drawable.ic_mosque) {},
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = ClockUi.dp(this@AlarmRingingActivity, 8)
                })
        }

        // Challenge Panel OR Spacer
        when (currentAlarm?.challengeType) {
            AlarmItem.CHALLENGE_MATH -> {
                root.addView(buildMathChallengeCard(p, arabic, currentAlarm.challengeLevel),
                    ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = ClockUi.dp(this, 14)))
                root.addView(View(this), ClockUi.lp(MATCH_PARENT, 0, 1f))
            }

            AlarmItem.CHALLENGE_SHAKE -> {
                shakeTarget = DismissChallenge.clampShakeTarget(currentAlarm.shakeTarget)
                root.addView(buildShakeChallengeCard(p, arabic),
                    ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = ClockUi.dp(this, 16)))
                root.addView(View(this), ClockUi.lp(MATCH_PARENT, 0, 1f))
            }

            else -> {
                root.addView(View(this), ClockUi.lp(MATCH_PARENT, 0, 1f))
            }
        }

        // Snooze hint (flip / volume down)
        if (ClockPrefs.flipToSnooze(this) || ClockPrefs.volumeToSnooze(this)) {
            root.addView(ClockUi.label(this, getString(R.string.snooze_gesture_hint), p, 11.5f, color = p.muted).apply {
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
            }, ClockUi.lp(bottom = ClockUi.dp(this, 8)))
        }

        // Snooze pills (5m / 10m / 15m)
        val snoozeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(5, 10, 15).forEachIndexed { idx, mins ->
            val lbl = getString(R.string.alarm_snooze_btn, NumeralFormatter.formatDigits(mins.toString(), arabic))
            val btn = ClockUi.pillButton(this, lbl, primary = false, p = p, iconRes = R.drawable.ic_snooze) {
                triggerSnooze(mins)
            }
            snoozeRow.addView(btn, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) ClockUi.dp(this, 8) else 0))
        }
        root.addView(snoozeRow, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        // Primary Dismiss Button (hidden while math/shake challenge is unsolved)
        if (!hasChallenge) {
            val dismissBtn = ClockUi.pillButton(this, getString(R.string.alarm_dismiss), primary = true, p = p, iconRes = R.drawable.ic_check) {
                AlarmRingingService.dismiss(this, alarmId)
                finish()
            }.apply {
                minimumHeight = ClockUi.dp(this@AlarmRingingActivity, 56)
            }
            root.addView(dismissBtn, ClockUi.lp(bottom = ClockUi.dp(this, 8)))
        }

        setContentView(root)
        ClockUi.applySystemBarAppearance(this, p)
        ClockUi.applyFont(root)

        val filter = IntentFilter(AlarmRingingService.ACTION_RING_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(closeReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(closeReceiver, filter)
    }

    private fun buildMathChallengeCard(p: ClockUi.Palette, arabic: Boolean, level: String): View {
        val card = ClockUi.card(this, p, padDp = 16, goldBorder = true).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        mathProblem = DismissChallenge.generateMath(level)

        card.addView(ClockUi.label(this, getString(R.string.challenge_math_solve), p, 12.5f, bold = true, color = p.gold).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        })

        val promptTv = TextView(this).apply {
            text = DismissChallenge.formatPrompt(mathProblem!!, arabic)
            textSize = 30f
            setTextColor(p.ink)
            setTypeface(ClockUi.font(this@AlarmRingingActivity), Typeface.BOLD)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        mathPromptTv = promptTv
        card.addView(promptTv, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = ClockUi.dp(this, 6)))

        val ansTv = TextView(this).apply {
            text = "—"
            textSize = 26f
            setTextColor(p.emerald)
            setTypeface(ClockUi.font(this@AlarmRingingActivity), Typeface.BOLD)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            background = ClockUi.shape(p.surfaceAlt, ClockUi.dp(this@AlarmRingingActivity, 14), ClockUi.dp(this@AlarmRingingActivity, 1), p.ring)
            setPadding(ClockUi.dp(this@AlarmRingingActivity, 12), ClockUi.dp(this@AlarmRingingActivity, 8),
                ClockUi.dp(this@AlarmRingingActivity, 12), ClockUi.dp(this@AlarmRingingActivity, 8))
        }
        mathAnswerTv = ansTv
        card.addView(ansTv, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = ClockUi.dp(this, 8)))

        val fbTv = ClockUi.label(this, "", p, 12f, bold = true, color = p.red).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            visibility = View.INVISIBLE
        }
        mathFeedbackTv = fbTv
        card.addView(fbTv, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = ClockUi.dp(this, 4), bottom = ClockUi.dp(this, 4)))

        // Built-in dark-friendly keypad (no fighting the soft keyboard at Fajr!)
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("⌫", "0", "✓"),
        )
        rows.forEachIndexed { rIdx, keys ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            keys.forEachIndexed { cIdx, key ->
                val isSubmit = key == "✓"
                val display = if (key == "⌫" || key == "✓") key else NumeralFormatter.formatDigits(key, arabic)
                val btn = TextView(this).apply {
                    text = display
                    textSize = 20f
                    setTypeface(ClockUi.font(this@AlarmRingingActivity), Typeface.BOLD)
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    setTextColor(if (isSubmit) p.accentOn else p.ink)
                    val bgFill = if (isSubmit) p.emerald else p.surfaceAlt
                    background = ClockUi.ripple(
                        ClockUi.shape(bgFill, ClockUi.dp(this@AlarmRingingActivity, 14), ClockUi.dp(this@AlarmRingingActivity, 1), if (isSubmit) p.emerald else p.ring),
                        if (isSubmit) p.accentOn else p.emerald,
                        ClockUi.dp(this@AlarmRingingActivity, 14),
                    )
                    minimumHeight = ClockUi.dp(this@AlarmRingingActivity, 46)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        when (key) {
                            "⌫" -> {
                                if (mathInput.isNotEmpty()) mathInput.deleteCharAt(mathInput.length - 1)
                                updateMathAnswer(arabic)
                            }
                            "✓" -> {
                                val prob = mathProblem ?: return@setOnClickListener
                                if (DismissChallenge.validateMath(prob, mathInput.toString())) {
                                    AlarmRingingService.dismiss(this@AlarmRingingActivity, alarmId)
                                    finish()
                                } else {
                                    fbTv.text = getString(R.string.challenge_wrong_answer)
                                    fbTv.visibility = View.VISIBLE
                                    mathInput.clear()
                                    updateMathAnswer(arabic)
                                    ansTv.animate().cancel()
                                    val shift = ClockUi.dpF(this@AlarmRingingActivity, 10f)
                                    ObjectAnimator.ofFloat(ansTv, View.TRANSLATION_X, 0f, -shift, shift, -shift / 2f, shift / 2f, 0f).apply {
                                        duration = 280L
                                        start()
                                    }
                                    vibrateTick(90L)
                                }
                            }
                            else -> {
                                if (mathInput.length < 4) mathInput.append(key)
                                fbTv.visibility = View.INVISIBLE
                                updateMathAnswer(arabic)
                            }
                        }
                    }
                }
                row.addView(btn, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (cIdx > 0) ClockUi.dp(this, 6) else 0))
            }
            card.addView(row, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = if (rIdx > 0) ClockUi.dp(this, 6) else 0))
        }
        return card
    }

    private fun updateMathAnswer(arabic: Boolean) {
        mathAnswerTv?.text = if (mathInput.isEmpty()) "—" else NumeralFormatter.formatDigits(mathInput.toString(), arabic)
    }

    private fun buildShakeChallengeCard(p: ClockUi.Palette, arabic: Boolean): View {
        val card = ClockUi.card(this, p, padDp = 18, goldBorder = true).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        card.addView(ClockUi.label(this, getString(R.string.challenge_shake_prompt), p, 14f, bold = true, color = p.gold).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        })

        val ringBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@AlarmRingingActivity, 148), ClockUi.dp(this@AlarmRingingActivity, 148)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = ClockUi.dp(this@AlarmRingingActivity, 12)
                bottomMargin = ClockUi.dp(this@AlarmRingingActivity, 10)
            }
        }
        val ring = ClockUi.RingProgressView(this, p).apply {
            strokeDp = 8f
            activeColor = p.gold
            fraction = 0f
        }
        shakeRing = ring
        ringBox.addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val countTv = TextView(this).apply {
            text = "${NumeralFormatter.formatDigits("0", arabic)} / ${NumeralFormatter.formatDigits(shakeTarget.toString(), arabic)}"
            textSize = 26f
            setTextColor(p.ink)
            setTypeface(ClockUi.font(this@AlarmRingingActivity), Typeface.BOLD)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        shakeCountTv = countTv
        ringBox.addView(countTv, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        card.addView(ringBox)

        // Fallback tap button if device lacks accelerometer
        if (accelerometer == null) {
            card.addView(ClockUi.pillButton(this, getString(R.string.challenge_shake_tap_fallback), primary = true, p = p) {
                registerShakeHit()
            })
        }
        return card
    }

    private fun registerShakeHit() {
        shakeCount++
        val arabic = ClockPrefs.useArabicNumerals(this)
        shakeRing?.fraction = (shakeCount.toFloat() / shakeTarget.coerceAtLeast(1)).coerceIn(0f, 1f)
        shakeCountTv?.text = "${NumeralFormatter.formatDigits(shakeCount.toString(), arabic)} / ${NumeralFormatter.formatDigits(shakeTarget.toString(), arabic)}"
        vibrateTick(45L)
        if (shakeCount >= shakeTarget) {
            AlarmRingingService.dismiss(this, alarmId)
            finish()
        }
    }

    private fun vibrateTick(ms: Long) {
        val vib = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        runCatching {
            vib?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun triggerSnooze(minutes: Int) {
        if (snoozeTriggered) return
        snoozeTriggered = true
        AlarmRingingService.snooze(this, alarmId, minutes)
        finish()
    }

    private fun prayerDisplayName(prayer: String?): String = when (prayer) {
        PrayerAnchor.FAJR -> getString(R.string.prayer_name_fajr)
        PrayerAnchor.SUNRISE -> getString(R.string.prayer_name_sunrise)
        PrayerAnchor.DHUHR -> getString(R.string.prayer_name_dhuhr)
        PrayerAnchor.ASR -> getString(R.string.prayer_name_asr)
        PrayerAnchor.MAGHRIB -> getString(R.string.prayer_name_maghrib)
        PrayerAnchor.ISHA -> getString(R.string.prayer_name_isha)
        else -> getString(R.string.prayer_connected)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && ClockPrefs.volumeToSnooze(this)) {
            val mins = alarm?.snoozeMinutes ?: ClockPrefs.defaultSnooze(this)
            triggerSnooze(mins)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val now = System.currentTimeMillis()

        // Shake challenge detection
        if (alarm?.challengeType == AlarmItem.CHALLENGE_SHAKE) {
            if (DismissChallenge.isShakeAcceleration(x, y, z) && now - lastShakeMs >= 320L) {
                lastShakeMs = now
                registerShakeHit()
            }
        }

        // Flip phone face-down to snooze
        if (ClockPrefs.flipToSnooze(this) && !snoozeTriggered) {
            if (z > DismissChallenge.FLIP_UPRIGHT_Z) {
                sawUpright = true
                faceDownSinceMs = 0L
            } else if (sawUpright && z < DismissChallenge.FLIP_FACE_DOWN_Z) {
                if (faceDownSinceMs == 0L) {
                    faceDownSinceMs = now
                } else if (now - faceDownSinceMs >= 600L) {
                    val mins = alarm?.snoozeMinutes ?: ClockPrefs.defaultSnooze(this)
                    triggerSnooze(mins)
                }
            } else {
                faceDownSinceMs = 0L
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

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

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensorManager?.unregisterListener(this)
        super.onPause()
    }

    override fun onDestroy() {
        pulseAnimX?.cancel()
        pulseAnimY?.cancel()
        sensorManager?.unregisterListener(this)
        runCatching { unregisterReceiver(closeReceiver) }
        super.onDestroy()
    }
}
