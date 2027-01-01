package com.sahl.clock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.random.Random

/**
 * Pure #000000 OLED Nightstand / Desk Clock Mode 2.0:
 * - Digital or Analog clock style toggle
 * - Emerald, Gold, or warm Amber OLED-friendly palette
 * - Vertical drag anywhere to smoothly adjust screen brightness (0.02..0.85)
 * - Next alarm pill + Next prayer pill + battery indicator
 * - Slow anti-burn-in pixel shift every 45 seconds
 */
class NightstandActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var colorMode = "emerald" // "emerald" | "gold" | "amber"
    private var clockStyle = "digital" // "digital" | "analog"
    private var dimLevel = 0 // 0 = ultra-dim, 1 = dim, 2 = normal
    private var customBrightness: Float? = null
    private var controlsVisible = false

    private lateinit var root: FrameLayout
    private lateinit var clockContainer: LinearLayout
    private lateinit var digitalRow: LinearLayout
    private lateinit var analogClock: ClockUi.AnalogClockView
    private lateinit var timeTv: TextView
    private lateinit var secTv: TextView
    private lateinit var periodTv: TextView
    private lateinit var dateTv: TextView
    private lateinit var alarmPill: LinearLayout
    private lateinit var alarmTextTv: TextView
    private lateinit var alarmIcon: ImageView
    private lateinit var prayerPill: LinearLayout
    private lateinit var prayerTextTv: TextView
    private lateinit var batteryTv: TextView
    private lateinit var brightnessBadge: TextView
    private lateinit var controlsBar: LinearLayout
    private lateinit var styleBtn: TextView
    private lateinit var colorBtn: TextView
    private lateinit var dimBtn: TextView

    private val tickRunnable = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 1000L)
        }
    }

    private val shiftRunnable = object : Runnable {
        override fun run() {
            val maxX = ClockUi.dpF(this@NightstandActivity, 14f)
            val maxY = ClockUi.dpF(this@NightstandActivity, 20f)
            val tx = (Random.nextFloat() * 2f - 1f) * maxX
            val ty = (Random.nextFloat() * 2f - 1f) * maxY
            clockContainer.animate()
                .translationX(tx)
                .translationY(ty)
                .setDuration(1800L)
                .start()
            handler.postDelayed(this, 45_000L)
        }
    }

    private val autoDimRunnable = Runnable {
        setControlsShown(false)
    }

    private val hideBrightnessRunnable = Runnable {
        brightnessBadge.animate().alpha(0f).setDuration(300L).withEndAction {
            brightnessBadge.visibility = View.GONE
        }.start()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ClockPrefs.localize(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        colorMode = ClockPrefs.nightstandColor(this)
        clockStyle = ClockPrefs.nightstandStyle(this)
        dimLevel = ClockPrefs.nightstandDim(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ClockUi.edgeToEdge(this)
        hideSystemBars()

        val isAr = ClockPrefs.isArabic(this)
        val p = ClockUi.Palette(dark = true)
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downY = 0f
        var startBrightness = 0.04f
        var dragging = false

        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            isClickable = true
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downY = event.y
                        dragging = false
                        startBrightness = customBrightness ?: defaultBrightnessForDim()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = downY - event.y
                        if (!dragging && abs(dy) > touchSlop) {
                            dragging = true
                        }
                        if (dragging) {
                            val span = (v.height.coerceAtLeast(300)) * 0.7f
                            val next = (startBrightness + (dy / span) * 0.83f).coerceIn(0.02f, 0.85f)
                            customBrightness = next
                            dimLevel = when {
                                next < 0.12f -> 0
                                next < 0.30f -> 1
                                else -> 2
                            }
                            ClockPrefs.setNightstandDim(this@NightstandActivity, dimLevel)
                            applyTheme()
                            showBrightnessBadge(next)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!dragging) {
                            if (controlsVisible) {
                                setControlsShown(false)
                            } else {
                                setControlsShown(true)
                                scheduleAutoDim()
                            }
                        }
                        dragging = false
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        dragging = false
                        true
                    }
                    else -> false
                }
            }
        }
        ClockUi.applyInsets(root)

        clockContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ClockUi.dp(this@NightstandActivity, 24), ClockUi.dp(this@NightstandActivity, 24),
                ClockUi.dp(this@NightstandActivity, 24), ClockUi.dp(this@NightstandActivity, 24))
        }

        // Digital Time row (huge digits + seconds + AM/PM)
        digitalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        timeTv = TextView(this).apply {
            textSize = 86f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.BOLD)
            includeFontPadding = false
        }
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            setPadding(ClockUi.dp(this@NightstandActivity, 8), 0, 0, ClockUi.dp(this@NightstandActivity, 12))
        }
        secTv = TextView(this).apply {
            textSize = 24f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.BOLD)
        }
        periodTv = TextView(this).apply {
            textSize = 18f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.NORMAL)
        }
        rightCol.addView(periodTv)
        rightCol.addView(secTv)
        digitalRow.addView(timeTv)
        digitalRow.addView(rightCol)
        clockContainer.addView(digitalRow)

        // Analog Clock (shown when clockStyle == "analog")
        analogClock = ClockUi.AnalogClockView(this, p).apply {
            visibility = if (clockStyle == "analog") View.VISIBLE else View.GONE
        }
        clockContainer.addView(analogClock, LinearLayout.LayoutParams(ClockUi.dp(this, 210), ClockUi.dp(this, 210)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        // Date
        dateTv = TextView(this).apply {
            textSize = 16f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.NORMAL)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        clockContainer.addView(dateTv, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = ClockUi.dp(this, 10)))

        // Next alarm pill + next prayer pill + battery row
        val pillsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        alarmPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ClockUi.dp(this@NightstandActivity, 12), ClockUi.dp(this@NightstandActivity, 6),
                ClockUi.dp(this@NightstandActivity, 12), ClockUi.dp(this@NightstandActivity, 6))
        }
        alarmIcon = ClockUi.icon(this, R.drawable.ic_tab_alarm, Color.WHITE, 15).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@NightstandActivity, 6)
        }
        alarmTextTv = TextView(this).apply {
            textSize = 13f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.BOLD)
            isSingleLine = true
        }
        alarmPill.addView(alarmIcon)
        alarmPill.addView(alarmTextTv)
        pillsRow.addView(alarmPill)

        prayerPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ClockUi.dp(this@NightstandActivity, 12), ClockUi.dp(this@NightstandActivity, 6),
                ClockUi.dp(this@NightstandActivity, 12), ClockUi.dp(this@NightstandActivity, 6))
        }
        prayerTextTv = TextView(this).apply {
            textSize = 13f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.BOLD)
            isSingleLine = true
        }
        prayerPill.addView(prayerTextTv)
        pillsRow.addView(prayerPill, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))

        batteryTv = TextView(this).apply {
            textSize = 13f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.NORMAL)
            setPadding(ClockUi.dp(this@NightstandActivity, 10), ClockUi.dp(this@NightstandActivity, 6),
                ClockUi.dp(this@NightstandActivity, 10), ClockUi.dp(this@NightstandActivity, 6))
        }
        pillsRow.addView(batteryTv, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))
        clockContainer.addView(pillsRow, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = ClockUi.dp(this, 18)))

        root.addView(clockContainer, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))

        // Floating brightness percentage badge
        brightnessBadge = TextView(this).apply {
            textSize = 15f
            setTypeface(ClockUi.font(this@NightstandActivity), Typeface.BOLD)
            setTextColor(p.ink)
            background = ClockUi.shape(0xCC141B19.toInt(), ClockUi.dp(this@NightstandActivity, 18), ClockUi.dp(this@NightstandActivity, 1), p.ring)
            setPadding(ClockUi.dp(this@NightstandActivity, 16), ClockUi.dp(this@NightstandActivity, 8),
                ClockUi.dp(this@NightstandActivity, 16), ClockUi.dp(this@NightstandActivity, 8))
            visibility = View.GONE
            alpha = 0f
        }
        root.addView(brightnessBadge, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = ClockUi.dp(this@NightstandActivity, 32)
        })

        // Subtle Controls Overlay (shown on tap, auto-hides after 5s)
        controlsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            alpha = 0f
            visibility = View.GONE
            setPadding(ClockUi.dp(this@NightstandActivity, 12), ClockUi.dp(this@NightstandActivity, 12),
                ClockUi.dp(this@NightstandActivity, 12), ClockUi.dp(this@NightstandActivity, 20))
        }

        styleBtn = actionChip(p) {
            clockStyle = if (clockStyle == "digital") "analog" else "digital"
            ClockPrefs.setNightstandStyle(this, clockStyle)
            applyTheme()
            scheduleAutoDim()
        }
        colorBtn = actionChip(p) {
            colorMode = when (colorMode) {
                "emerald" -> "gold"
                "gold" -> "amber"
                else -> "emerald"
            }
            ClockPrefs.setNightstandColor(this, colorMode)
            applyTheme()
            scheduleAutoDim()
        }
        dimBtn = actionChip(p) {
            customBrightness = null
            dimLevel = (dimLevel + 1) % 3
            ClockPrefs.setNightstandDim(this, dimLevel)
            applyTheme()
            scheduleAutoDim()
        }
        val exitBtn = actionChip(p).apply {
            text = getString(R.string.nightstand_exit)
            setOnClickListener { finish() }
        }
        controlsBar.addView(styleBtn, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT))
        controlsBar.addView(colorBtn, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))
        controlsBar.addView(dimBtn, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))
        controlsBar.addView(exitBtn, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))

        root.addView(controlsBar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))

        setContentView(root)
        ClockUi.applyFont(root)
        applyTheme()
        updateClock()
    }

    private fun defaultBrightnessForDim(): Float = when (dimLevel) {
        0 -> 0.04f
        1 -> 0.16f
        else -> 0.45f
    }

    private fun showBrightnessBadge(brightness: Float) {
        val pct = (((brightness - 0.02f) / 0.83f) * 100f).toInt().coerceIn(1, 100)
        val arabic = ClockPrefs.useArabicNumerals(this)
        brightnessBadge.text = getString(R.string.nightstand_brightness_pct, NumeralFormatter.formatDigits(pct.toString(), arabic))
        brightnessBadge.visibility = View.VISIBLE
        brightnessBadge.alpha = 1f
        handler.removeCallbacks(hideBrightnessRunnable)
        handler.postDelayed(hideBrightnessRunnable, 1200L)
    }

    private fun actionChip(p: ClockUi.Palette, onClick: (() -> Unit)? = null): TextView = TextView(this).apply {
        textSize = 12.5f
        setTypeface(ClockUi.font(this@NightstandActivity), Typeface.BOLD)
        setTextColor(p.ink)
        background = ClockUi.shape(0xFF141B19.toInt(), ClockUi.dp(this@NightstandActivity, 20), ClockUi.dp(this@NightstandActivity, 1), p.ring)
        setPadding(ClockUi.dp(this@NightstandActivity, 14), ClockUi.dp(this@NightstandActivity, 9),
            ClockUi.dp(this@NightstandActivity, 14), ClockUi.dp(this@NightstandActivity, 9))
        isClickable = true
        isFocusable = true
        if (onClick != null) setOnClickListener {
            ClockUi.tickHaptic(this)
            onClick()
        }
    }

    private fun applyTheme() {
        val brightness = customBrightness ?: if (controlsVisible) 0.45f else defaultBrightnessForDim()
        val alphaFactor = when {
            controlsVisible -> 0.92f
            customBrightness != null -> (0.35f + customBrightness!! * 0.72f).coerceIn(0.32f, 0.95f)
            dimLevel == 0 -> 0.42f
            dimLevel == 1 -> 0.65f
            else -> 0.88f
        }
        window.attributes = window.attributes.apply { screenBrightness = brightness }

        val baseColor = when (colorMode) {
            "gold" -> ClockUi.GOLD
            "amber" -> 0xFFFF9F43.toInt()
            else -> ClockUi.EMERALD_ACCENT
        }
        val mainColor = Color.argb(
            (alphaFactor * 255).toInt().coerceIn(55, 255),
            Color.red(baseColor),
            Color.green(baseColor),
            Color.blue(baseColor),
        )
        val softColor = Color.argb(
            (alphaFactor * 180).toInt().coerceIn(40, 220),
            Color.red(baseColor),
            Color.green(baseColor),
            Color.blue(baseColor),
        )
        val pillStroke = Color.argb(
            (alphaFactor * 95).toInt().coerceIn(24, 140),
            Color.red(baseColor),
            Color.green(baseColor),
            Color.blue(baseColor),
        )

        digitalRow.visibility = if (clockStyle == "digital") View.VISIBLE else View.GONE
        analogClock.visibility = if (clockStyle == "analog") View.VISIBLE else View.GONE
        analogClock.applyColors(
            dialColor = Color.BLACK,
            ringColor = softColor,
            majorTick = mainColor,
            minorTick = pillStroke,
            hourColor = mainColor,
            minuteColor = mainColor,
            secondColor = softColor,
            pivotColor = mainColor,
        )

        timeTv.setTextColor(mainColor)
        secTv.setTextColor(softColor)
        periodTv.setTextColor(softColor)
        dateTv.setTextColor(softColor)
        alarmTextTv.setTextColor(softColor)
        alarmIcon.imageTintList = android.content.res.ColorStateList.valueOf(softColor)
        alarmPill.background = ClockUi.shape(Color.TRANSPARENT, ClockUi.dp(this, 18), ClockUi.dp(this, 1), pillStroke)
        prayerTextTv.setTextColor(softColor)
        prayerPill.background = ClockUi.shape(Color.TRANSPARENT, ClockUi.dp(this, 18), ClockUi.dp(this, 1), pillStroke)
        batteryTv.setTextColor(softColor)

        styleBtn.text = if (clockStyle == "digital") getString(R.string.nightstand_style_analog) else getString(R.string.nightstand_style_digital)
        colorBtn.text = when (colorMode) {
            "emerald" -> getString(R.string.nightstand_color_gold)
            "gold" -> getString(R.string.nightstand_color_amber)
            else -> getString(R.string.nightstand_color_emerald)
        }
        dimBtn.text = when (dimLevel) {
            0 -> getString(R.string.nightstand_dim_ultra)
            1 -> getString(R.string.nightstand_dim_soft)
            else -> getString(R.string.nightstand_dim_normal)
        }
    }

    private fun setControlsShown(show: Boolean) {
        controlsVisible = show
        handler.removeCallbacks(autoDimRunnable)
        if (show) {
            controlsBar.visibility = View.VISIBLE
            controlsBar.animate().alpha(1f).setDuration(220L).start()
        } else {
            controlsBar.animate().alpha(0f).setDuration(260L).withEndAction {
                if (!controlsVisible) controlsBar.visibility = View.GONE
            }.start()
        }
        applyTheme()
    }

    private fun scheduleAutoDim() {
        handler.removeCallbacks(autoDimRunnable)
        handler.postDelayed(autoDimRunnable, 5000L)
    }

    private fun prayerDisplayName(prayer: String): String = when (prayer) {
        PrayerAnchor.FAJR -> getString(R.string.prayer_name_fajr)
        PrayerAnchor.SUNRISE -> getString(R.string.prayer_name_sunrise)
        PrayerAnchor.DHUHR -> getString(R.string.prayer_name_dhuhr)
        PrayerAnchor.ASR -> getString(R.string.prayer_name_asr)
        PrayerAnchor.MAGHRIB -> getString(R.string.prayer_name_maghrib)
        PrayerAnchor.ISHA -> getString(R.string.prayer_name_isha)
        else -> getString(R.string.prayer_name_fajr)
    }

    private fun updateClock() {
        val nowMs = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val isAr = ClockPrefs.isArabic(this)
        val is24 = ClockPrefs.is24h(this)

        val (t, ap) = NumeralFormatter.formatClock(
            zdt.hour, zdt.minute, is24, arabic,
            getString(R.string.am), getString(R.string.pm),
        )
        timeTv.text = t
        periodTv.text = ap
        periodTv.visibility = if (ap.isEmpty()) View.GONE else View.VISIBLE
        secTv.text = NumeralFormatter.formatDigits(NumeralFormatter.pad2(zdt.second), arabic)

        if (clockStyle == "analog") {
            analogClock.zoneId = TimeZone.getDefault()
            analogClock.invalidate()
        }

        val fmt = DateTimeFormatter.ofPattern("EEEE, d MMMM", if (isAr) Locale("ar") else Locale.ENGLISH)
        dateTv.text = NumeralFormatter.formatDigits(zdt.format(fmt), arabic)

        val prayerInfo = ClockPrefs.cachedPrayerInfo(this)
        val next = AlarmMath.findNextAlarm(
            alarms = ClockPrefs.loadAlarms(this),
            nowMs = nowMs,
            zone = zone,
            fajrTodayMs = prayerInfo.todayMs,
            fajrTomorrowMs = prayerInfo.tomorrowMs,
            prayerTodayMap = prayerInfo.todayByPrayer,
            prayerTomorrowMap = prayerInfo.tomorrowByPrayer,
        )
        alarmTextTv.text = if (next != null) {
            val az = Instant.ofEpochMilli(next.second).atZone(zone)
            val (at, aap) = NumeralFormatter.formatClock(az.hour, az.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
            if (aap.isNotEmpty()) "$at $aap" else at
        } else {
            getString(R.string.widget_no_alarm)
        }

        // Next prayer pill
        val nextPrayerName = prayerInfo.nextPrayerName.takeIf { it in PrayerAnchor.ALL_PRAYERS } ?: PrayerAnchor.FAJR
        val nextPrayerMs = prayerInfo.todayByPrayer[nextPrayerName]?.takeIf { it > nowMs }
            ?: prayerInfo.tomorrowByPrayer[nextPrayerName]?.takeIf { it > 0L }
            ?: AlarmMath.defaultPrayerEpoch(nextPrayerName, LocalDate.now(), zone)
        val pz = Instant.ofEpochMilli(nextPrayerMs).atZone(zone)
        val (pt, pap) = NumeralFormatter.formatClock(pz.hour, pz.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        val pTimeStr = if (pap.isNotEmpty()) "$pt $pap" else pt
        prayerTextTv.text = getString(R.string.nightstand_next_prayer, prayerDisplayName(nextPrayerName), pTimeStr)

        // Battery level
        val bmIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bmIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bmIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = bmIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        if (level >= 0 && scale > 0) {
            val pct = (level * 100) / scale
            val pctStr = NumeralFormatter.formatDigits("$pct%", arabic)
            batteryTv.text = if (charging) getString(R.string.nightstand_charging, pctStr) else pctStr
            batteryTv.visibility = View.VISIBLE
        } else {
            batteryTv.visibility = View.GONE
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { c ->
                c.hide(WindowInsets.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
        handler.removeCallbacks(shiftRunnable)
        handler.postDelayed(shiftRunnable, 45_000L)
    }

    override fun onPause() {
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(shiftRunnable)
        handler.removeCallbacks(autoDimRunnable)
        handler.removeCallbacks(hideBrightnessRunnable)
        super.onPause()
    }
}
