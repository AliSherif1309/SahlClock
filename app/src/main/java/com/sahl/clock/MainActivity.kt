package com.sahl.clock

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

/**
 * Main hub for Sahl Clock:
 * 4 crisp bottom tabs — Alarms, World Clock, Timer, Stopwatch.
 * Pure platform Kotlin + Android Views, Classic Sahl Emerald & Gold micro-accent palette, Thmanyah font.
 */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var currentTab = TAB_ALARMS
    private var lastDark = true
    private var lastLang = ""
    private var lastNumerals = ""
    private var last24h = false

    private var fajrInfo = AdhanUnionClient.FajrInfo(0L, 0L, false)
    private var pendingRingtoneCallback: ((String) -> Unit)? = null

    private lateinit var contentHost: FrameLayout
    private lateinit var navRow: LinearLayout
    private lateinit var fabBtn: ImageView
    private lateinit var topSubtitle: TextView

    // Live view hooks for smooth ticking without full tab rebuilds
    private var alarmsHeroCountdownTv: TextView? = null
    private var alarmsHeroTimeTv: TextView? = null

    private var localAnalogClock: ClockUi.AnalogClockView? = null
    private var localDigitalTime: TextView? = null
    private var localDigitalPeriod: TextView? = null
    private var localDateText: TextView? = null
    private var localShiftBadge: TextView? = null
    private var worldOffsetMinutes: Int = 0
    private val cityTimeViews = mutableListOf<CityRowRef>()

    private var timerFocusMode = false
    private var timerFeaturedRing: ClockUi.RingProgressView? = null
    private var timerFeaturedTime: TextView? = null
    private val timerRowRefs = mutableListOf<TimerRowRef>()
    private var pomoRing: ClockUi.RingProgressView? = null
    private var pomoTimeTv: TextView? = null

    private var swRing: ClockUi.RingProgressView? = null
    private var swMainText: TextView? = null
    private var swCentisText: TextView? = null
    private var swCurrentLapText: TextView? = null

    private var previewPlayer: MediaPlayer? = null
    private var previewVibrator: Vibrator? = null
    private val stopPreviewRunnable = Runnable { stopAlarmPreview() }

    private data class CityRowRef(
        val city: WorldCity,
        val timeTv: TextView,
        val offsetTv: TextView,
        val dayIcon: ImageView,
        val bizDot: View,
    )

    private data class TimerRowRef(
        val id: Long,
        val timeTv: TextView,
        val statusTv: TextView,
        val progressBar: ClockUi.LinearProgressView,
    )

    private val ticker = object : Runnable {
        override fun run() {
            when (currentTab) {
                TAB_ALARMS -> tickAlarms()
                TAB_WORLD -> tickWorldClock()
                TAB_TIMER -> if (timerFocusMode) tickPomodoro() else tickTimers()
                TAB_STOPWATCH -> tickStopwatch()
            }
            val delay = if (currentTab == TAB_STOPWATCH && ClockPrefs.loadStopwatch(this@MainActivity).running) 35L else 500L
            handler.postDelayed(this, delay)
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                AlarmRingingService.ACTION_RING_STATE_CHANGED -> if (currentTab == TAB_ALARMS) renderTab()
                AdhanUnionClient.ACTION_PRAYERS_UPDATED -> {
                    fajrInfo = ClockPrefs.cachedPrayerInfo(this@MainActivity)
                    if (currentTab == TAB_ALARMS) renderTab()
                }
                TimerService.ACTION_TIMERS_CHANGED -> if (currentTab == TAB_TIMER) renderTab()
                StopwatchService.ACTION_SW_CHANGED -> if (currentTab == TAB_STOPWATCH) renderTab()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ClockPrefs.localize(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClockUi.edgeToEdge(this)
        currentTab = intent.getIntExtra(EXTRA_TAB, TAB_ALARMS).coerceIn(0, 3)
        if (intent.getBooleanExtra(EXTRA_TIMER_FOCUS, false)) {
            timerFocusMode = true
        }

        fajrInfo = ClockPrefs.cachedPrayerInfo(this)

        recordDisplayState()
        buildShell()
        requestNotifPermissionIfNeeded()
        refreshFajrInBackground()
        checkUpdatesQuietly()
        handleSystemClockIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(EXTRA_TAB)) {
            currentTab = intent.getIntExtra(EXTRA_TAB, TAB_ALARMS).coerceIn(0, 3)
            if (intent.getBooleanExtra(EXTRA_TIMER_FOCUS, false)) {
                timerFocusMode = true
            }
            renderNav()
            renderTab()
        }
        handleSystemClockIntent(intent)
    }

    private fun handleSystemClockIntent(intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            AlarmClock.ACTION_SHOW_ALARMS -> {
                currentTab = TAB_ALARMS
                renderNav()
                renderTab()
            }
            AlarmClock.ACTION_SHOW_TIMERS -> {
                currentTab = TAB_TIMER
                timerFocusMode = false
                renderNav()
                renderTab()
            }
            AlarmClock.ACTION_SET_ALARM -> {
                currentTab = TAB_ALARMS
                renderNav()
                renderTab()
                val hasHour = intent.hasExtra(AlarmClock.EXTRA_HOUR)
                val hasMin = intent.hasExtra(AlarmClock.EXTRA_MINUTES)
                val hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, 7).coerceIn(0, 23)
                val minute = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).coerceIn(0, 59)
                val message = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim()
                val skipUi = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
                var daysMask = 0
                intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)?.forEach { d ->
                    daysMask = daysMask or when (d) {
                        java.util.Calendar.MONDAY -> AlarmItem.MON
                        java.util.Calendar.TUESDAY -> AlarmItem.TUE
                        java.util.Calendar.WEDNESDAY -> AlarmItem.WED
                        java.util.Calendar.THURSDAY -> AlarmItem.THU
                        java.util.Calendar.FRIDAY -> AlarmItem.FRI
                        java.util.Calendar.SATURDAY -> AlarmItem.SAT
                        java.util.Calendar.SUNDAY -> AlarmItem.SUN
                        else -> 0
                    }
                }
                val draft = AlarmItem(
                    id = System.currentTimeMillis(),
                    hour = hour,
                    minute = minute,
                    repeatDays = daysMask,
                    label = message,
                    enabled = true,
                    vibrate = ClockPrefs.defaultVibrate(this),
                    fadeInSeconds = ClockPrefs.defaultFade(this),
                    snoozeMinutes = ClockPrefs.defaultSnooze(this),
                )
                if (hasHour && hasMin && skipUi) {
                    val list = ClockPrefs.loadAlarms(this) + draft
                    ClockPrefs.saveAlarms(this, list)
                    val trigger = AlarmScheduler.scheduleAlarm(
                        this, draft,
                        fajrTodayMs = fajrInfo.todayMs,
                        fajrTomorrowMs = fajrInfo.tomorrowMs,
                        prayerTodayMap = fajrInfo.todayByPrayer,
                        prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
                    )
                    ClockWidgetProvider.updateAll(this)
                    if (trigger != null) {
                        Toast.makeText(
                            this,
                            getString(R.string.alarm_saved_in, formatCountdown(trigger - System.currentTimeMillis(), ClockPrefs.useArabicNumerals(this))),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    renderTab()
                } else {
                    openAlarmEditor(draft, isNewDraft = true)
                }
            }
            AlarmClock.ACTION_SET_TIMER -> {
                val seconds = intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)
                val message = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim()
                currentTab = TAB_TIMER
                timerFocusMode = false
                renderNav()
                if (seconds > 0) {
                    addTimer(message.ifBlank { getString(R.string.timer_default_label) }, seconds * 1000L)
                } else {
                    renderTab()
                    openCustomTimerSheet()
                }
            }
        }
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onResume() {
        super.onResume()
        val changed = lastDark != ClockPrefs.isDark(this) ||
            lastLang != ClockPrefs.lang(this) ||
            lastNumerals != ClockPrefs.numerals(this) ||
            last24h != ClockPrefs.is24h(this)
        if (changed) {
            recreate()
            return
        }
        val filter = IntentFilter().apply {
            addAction(AlarmRingingService.ACTION_RING_STATE_CHANGED)
            addAction(AdhanUnionClient.ACTION_PRAYERS_UPDATED)
            addAction(TimerService.ACTION_TIMERS_CHANGED)
            addAction(StopwatchService.ACTION_SW_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(stateReceiver, filter)

        refreshFajrInBackground()
        renderTab()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        stopAlarmPreview()
        runCatching { unregisterReceiver(stateReceiver) }
        super.onPause()
    }

    private fun startAlarmPreview(ringtoneUri: String, vibrate: Boolean) {
        stopAlarmPreview()
        val uri = if (ringtoneUri.isNotBlank()) runCatching { Uri.parse(ringtoneUri) }.getOrNull()
        else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (uri != null) {
            runCatching {
                previewPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(this@MainActivity, uri)
                    setVolume(0.45f, 0.45f)
                    isLooping = false
                    prepare()
                    start()
                }
            }
        }
        if (vibrate) {
            previewVibrator = if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            runCatching {
                previewVibrator?.vibrate(VibrationEffect.createOneShot(400L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
        handler.postDelayed(stopPreviewRunnable, 3000L)
    }

    private fun stopAlarmPreview() {
        handler.removeCallbacks(stopPreviewRunnable)
        runCatching {
            previewPlayer?.stop()
            previewPlayer?.release()
        }
        previewPlayer = null
        runCatching { previewVibrator?.cancel() }
        previewVibrator = null
    }

    private fun recordDisplayState() {
        lastDark = ClockPrefs.isDark(this)
        lastLang = ClockPrefs.lang(this)
        lastNumerals = ClockPrefs.numerals(this)
        last24h = ClockPrefs.is24h(this)
    }

    private fun requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    private fun refreshFajrInBackground() {
        Thread {
            val info = AdhanUnionClient.queryFajr(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val changed = info.todayMs != fajrInfo.todayMs || info.fromUnion != fajrInfo.fromUnion
                fajrInfo = info
                if (changed && currentTab == TAB_ALARMS) {
                    AlarmScheduler.rescheduleAllAlarms(this, refreshFajr = false)
                    renderTab()
                }
            }
        }.start()
    }

    private fun checkUpdatesQuietly() {
        Updater.check(this, manual = false) { res ->
            res.getOrNull()?.let { rel ->
                Toast.makeText(this, getString(R.string.update_available, rel.tag), Toast.LENGTH_LONG).show()
            }
        }
    }

    // ------------------------------------------------------------------ shell

    private fun buildShell() {
        val p = ClockUi.palette(this)
        val isAr = ClockPrefs.isArabic(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        ClockUi.applyInsets(root)

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 12),
                ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 8))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_sahl_fg)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = ClockUi.oval(ClockUi.DARK_SURFACE_ALT, ClockUi.dp(this@MainActivity, 1), p.emerald)
        }
        topBar.addView(logo, LinearLayout.LayoutParams(ClockUi.dp(this, 38), ClockUi.dp(this, 38)).apply {
            marginEnd = ClockUi.dp(this@MainActivity, 12)
        })
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(ClockUi.label(this, getString(R.string.app_name), p, 20f, bold = true))
        topSubtitle = ClockUi.label(this, "", p, 12f, color = p.muted)
        titleCol.addView(topSubtitle)
        topBar.addView(titleCol, ClockUi.lp(0, WRAP_CONTENT, 1f))

        topBar.addView(ClockUi.iconButton(this, R.drawable.ic_moon, getString(R.string.nightstand_open), p, p.gold) {
            startActivity(Intent(this, NightstandActivity::class.java))
        })
        topBar.addView(ClockUi.iconButton(this, R.drawable.ic_settings, getString(R.string.settings), p, p.ink) {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        root.addView(topBar)

        // Content host + floating action button
        val midFrame = FrameLayout(this)
        contentHost = FrameLayout(this)
        midFrame.addView(contentHost, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        fabBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_add)
            imageTintList = android.content.res.ColorStateList.valueOf(p.accentOn)
            scaleType = ImageView.ScaleType.CENTER
            background = ClockUi.ripple(ClockUi.oval(p.accent), p.accentOn, ClockUi.dp(this@MainActivity, 28))
            elevation = ClockUi.dpF(this@MainActivity, 6f)
            isClickable = true
            isFocusable = true
            setOnClickListener { onFabClick() }
        }
        midFrame.addView(fabBtn, FrameLayout.LayoutParams(ClockUi.dp(this, 56), ClockUi.dp(this, 56)).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            marginEnd = ClockUi.dp(this@MainActivity, 18)
            bottomMargin = ClockUi.dp(this@MainActivity, 16)
        })
        root.addView(midFrame, ClockUi.lp(MATCH_PARENT, 0, 1f))

        // Bottom Navigation Bar
        val navContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.surface)
        }
        navContainer.addView(View(this).apply { setBackgroundColor(p.ring) }, ClockUi.lp(MATCH_PARENT, ClockUi.dp(this, 1)))
        navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 6),
                ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 8))
        }
        navContainer.addView(navRow)
        root.addView(navContainer)

        setContentView(root)
        ClockUi.applySystemBarAppearance(this, p)
        ClockUi.applyFont(root)

        renderNav()
        renderTab()
    }

    private fun renderNav() {
        val p = ClockUi.palette(this)
        navRow.removeAllViews()
        val tabs = listOf(
            Triple(TAB_ALARMS, R.drawable.ic_tab_alarm, getString(R.string.tab_alarms)),
            Triple(TAB_WORLD, R.drawable.ic_tab_world, getString(R.string.tab_world)),
            Triple(TAB_TIMER, R.drawable.ic_tab_timer, getString(R.string.tab_timer)),
            Triple(TAB_STOPWATCH, R.drawable.ic_tab_stopwatch, getString(R.string.tab_stopwatch)),
        )
        tabs.forEach { (id, iconRes, text) ->
            val selected = id == currentTab
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = ClockUi.dp(this@MainActivity, 52)
                setPadding(ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 6),
                    ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 6))
                background = ClockUi.ripple(
                    if (selected) ClockUi.shape(p.emeraldSoft, ClockUi.dp(this@MainActivity, 16)) else null,
                    p.emerald, ClockUi.dp(this@MainActivity, 16),
                )
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (currentTab != id) {
                        currentTab = id
                        renderNav()
                        renderTab()
                    }
                }
                addView(ClockUi.icon(this@MainActivity, iconRes, if (selected) p.emerald else p.muted, 22))
                addView(ClockUi.label(this@MainActivity, text, p, 11.5f, bold = selected, color = if (selected) p.emerald else p.muted).apply {
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    isSingleLine = true
                }, ClockUi.lp(top = ClockUi.dp(this@MainActivity, 2)))
            }
            navRow.addView(item, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 2), end = ClockUi.dp(this, 2)))
        }
    }

    private fun onFabClick() {
        when (currentTab) {
            TAB_ALARMS -> openAlarmEditor(null)
            TAB_WORLD -> openAddCitySheet()
            TAB_TIMER -> openCustomTimerSheet()
        }
    }

    private fun renderTab() {
        alarmsHeroCountdownTv = null
        alarmsHeroTimeTv = null
        localAnalogClock = null
        localDigitalTime = null
        localDigitalPeriod = null
        localDateText = null
        localShiftBadge = null
        cityTimeViews.clear()
        timerFeaturedRing = null
        timerFeaturedTime = null
        timerRowRefs.clear()
        pomoRing = null
        pomoTimeTv = null
        swRing = null
        swMainText = null
        swCentisText = null
        swCurrentLapText = null

        val keepAwake = currentTab == TAB_STOPWATCH && ClockPrefs.stopwatchKeepAwake(this)
        if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        fabBtn.visibility = if (currentTab == TAB_STOPWATCH || (currentTab == TAB_TIMER && timerFocusMode)) View.GONE else View.VISIBLE
        fabBtn.contentDescription = when (currentTab) {
            TAB_ALARMS -> getString(R.string.new_alarm)
            TAB_WORLD -> getString(R.string.world_add_city)
            TAB_TIMER -> getString(R.string.timer_custom)
            else -> ""
        }

        updateTopSubtitle()
        contentHost.removeAllViews()
        val view = when (currentTab) {
            TAB_ALARMS -> buildAlarmsTab()
            TAB_WORLD -> buildWorldTab()
            TAB_TIMER -> buildTimerTab()
            else -> buildStopwatchTab()
        }
        ClockUi.applyFont(view)
        contentHost.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun updateTopSubtitle() {
        val arabic = ClockPrefs.useArabicNumerals(this)
        val next = AlarmMath.findNextAlarm(
            alarms = ClockPrefs.loadAlarms(this),
            nowMs = System.currentTimeMillis(),
            zone = ZoneId.systemDefault(),
            fajrTodayMs = fajrInfo.todayMs,
            fajrTomorrowMs = fajrInfo.tomorrowMs,
            prayerTodayMap = fajrInfo.todayByPrayer,
            prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
        )
        topSubtitle.text = if (next != null) {
            "${getString(R.string.alarm_next_prefix)} · ${formatCountdown(next.second - System.currentTimeMillis(), arabic)}"
        } else {
            getString(R.string.alarm_none_scheduled)
        }
    }

    private fun formatCountdown(deltaMs: Long, arabic: Boolean): String {
        val (h, m) = AlarmMath.countdownParts(deltaMs)
        val hs = NumeralFormatter.formatDigits(h.toString(), arabic)
        val ms = NumeralFormatter.formatDigits(m.toString(), arabic)
        return when {
            h == 0L && m <= 1L -> getString(R.string.alarm_in_less_min)
            h > 0L && m > 0L -> getString(R.string.alarm_in_hm, hs, ms)
            h > 0L -> getString(R.string.alarm_in_h, hs)
            else -> getString(R.string.alarm_in_m, ms)
        }
    }

    // ------------------------------------------------------------------ TAB 1: ALARMS

    private fun buildAlarmsTab(): View {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val isAr = ClockPrefs.isArabic(this)
        val is24 = ClockPrefs.is24h(this)
        val alarms = ClockPrefs.loadAlarms(this).sortedWith(
            compareByDescending<AlarmItem> { it.enabled }.thenBy { it.hour * 60 + it.minute }
        )

        val scroll = ScrollView(this).apply {
            clipToPadding = false
            setPadding(0, 0, 0, ClockUi.dp(this@MainActivity, 88))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 6),
                ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 16))
        }

        // Next Alarm Hero Card
        val next = AlarmMath.findNextAlarm(
            alarms, System.currentTimeMillis(), ZoneId.systemDefault(),
            fajrInfo.todayMs, fajrInfo.tomorrowMs,
            fajrInfo.todayByPrayer, fajrInfo.tomorrowByPrayer,
        )
        val hero = ClockUi.card(this, p, padDp = 16)
        if (next != null) {
            val zdt = Instant.ofEpochMilli(next.second).atZone(ZoneId.systemDefault())
            val (t, ap) = NumeralFormatter.formatClock(zdt.hour, zdt.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(ClockUi.label(this, getString(R.string.alarm_next_prefix), p, 12f, bold = true, color = p.emerald))
            val cdTv = ClockUi.label(this, formatCountdown(next.second - System.currentTimeMillis(), arabic), p, 19f, bold = true)
            alarmsHeroCountdownTv = cdTv
            left.addView(cdTv, ClockUi.lp(top = ClockUi.dp(this, 2)))
            row.addView(left, ClockUi.lp(0, WRAP_CONTENT, 1f))
            val heroTimeTv = ClockUi.label(this, if (ap.isNotEmpty()) "$t $ap" else t, p, 22f, bold = true, color = p.ink)
            alarmsHeroTimeTv = heroTimeTv
            row.addView(heroTimeTv)
            hero.addView(row)
        } else {
            hero.addView(ClockUi.label(this, getString(R.string.alarm_empty_title), p, 17f, bold = true))
            hero.addView(ClockUi.label(this, getString(R.string.alarm_empty_sub), p, 13f, color = p.muted),
                ClockUi.lp(top = ClockUi.dp(this, 4)))
        }
        col.addView(hero, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Quick Nap Strip (1-tap one-shot alarms)
        val napScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val napRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            15 to R.string.alarm_nap_15,
            20 to R.string.alarm_nap_20,
            30 to R.string.alarm_nap_30,
            45 to R.string.alarm_nap_45,
            90 to R.string.alarm_nap_90,
        ).forEachIndexed { idx, (mins, res) ->
            napRow.addView(
                ClockUi.chip(this, getString(res), p, selected = false, iconRes = R.drawable.ic_snooze) {
                    ClockUi.tickHaptic(napRow)
                    addQuickNapAlarm(mins)
                },
                ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 8) else 0),
            )
        }
        napScroll.addView(napRow)
        col.addView(napScroll, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        // Bedtime & Wind-Down Card (وضع النوم)
        col.addView(buildBedtimeCard(p, arabic, is24), ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        // All-Prayer Smart Alarms Bar (SahlAdhan Union + graceful standalone fallback)
        val fajrCard = ClockUi.card(this, p, padDp = 14)
        val fajrHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fajrHeader.addView(ClockUi.icon(this, R.drawable.ic_mosque, p.emerald, 20).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@MainActivity, 8)
        })
        fajrHeader.addView(ClockUi.label(this, getString(R.string.prayer_section_title), p, 14.5f, bold = true),
            ClockUi.lp(0, WRAP_CONTENT, 1f))
        val nextPrayerName = fajrInfo.nextPrayerName.takeIf { it in PrayerAnchor.ALL_PRAYERS } ?: PrayerAnchor.FAJR
        val nextPrayerMs = fajrInfo.todayByPrayer[nextPrayerName]?.takeIf { it > System.currentTimeMillis() }
            ?: fajrInfo.tomorrowByPrayer[nextPrayerName]?.takeIf { it > 0L }
            ?: AlarmMath.defaultPrayerEpoch(nextPrayerName, java.time.LocalDate.now(), ZoneId.systemDefault())
        val fz = Instant.ofEpochMilli(nextPrayerMs).atZone(ZoneId.systemDefault())
        val (ft, fap) = NumeralFormatter.formatClock(fz.hour, fz.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        val pTimeStr = if (fap.isNotEmpty()) "$ft $fap" else ft
        fajrHeader.addView(ClockUi.label(this, "${prayerDisplayName(nextPrayerName)} · $pTimeStr", p, 12f, color = p.emerald))
        fajrCard.addView(fajrHeader)

        fajrCard.addView(
            ClockUi.label(
                this,
                if (fajrInfo.fromUnion) getString(R.string.prayer_connected) else getString(R.string.prayer_standalone),
                p, 11.5f, color = p.muted,
            ),
            ClockUi.lp(top = ClockUi.dp(this, 3), bottom = ClockUi.dp(this, 8)),
        )

        // Compact horizontal row showing all 6 daily prayer times
        val allTimesScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val allTimesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val todayLocal = java.time.LocalDate.now()
        val zoneNow = ZoneId.systemDefault()
        PrayerAnchor.ALL_PRAYERS.forEachIndexed { idx, pr ->
            val pMs = fajrInfo.todayByPrayer[pr]?.takeIf { it > 0L }
                ?: AlarmMath.defaultPrayerEpoch(pr, todayLocal, zoneNow)
            val pz = Instant.ofEpochMilli(pMs).atZone(zoneNow)
            val (pt, pap) = NumeralFormatter.formatClock(pz.hour, pz.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
            val isNext = pr == nextPrayerName
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 6),
                    ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 6))
                background = ClockUi.shape(
                    if (isNext) p.emeraldSoft else p.surfaceAlt,
                    ClockUi.dp(this@MainActivity, 12),
                    ClockUi.dp(this@MainActivity, 1),
                    if (isNext) p.gold else p.ring,
                )
                addView(ClockUi.label(this@MainActivity, prayerDisplayName(pr), p, 11f, bold = isNext, color = if (isNext) p.emerald else p.muted).apply {
                    isSingleLine = true
                })
                addView(ClockUi.label(this@MainActivity, if (pap.isNotEmpty()) "$pt $pap" else pt, p, 12f, bold = true, color = if (isNext) p.ink else p.ink).apply {
                    isSingleLine = true
                })
            }
            allTimesRow.addView(box, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 6) else 0))
        }
        allTimesScroll.addView(allTimesRow)
        fajrCard.addView(allTimesScroll, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val smartOptions = listOf(
            "FAJR:-45" to getString(R.string.prayer_preset_tahajjud),
            "FAJR:-25" to getString(R.string.prayer_preset_suhoor),
            "FAJR:0" to getString(R.string.prayer_preset_fajr),
            "SUNRISE:20" to getString(R.string.prayer_preset_duha),
            "DHUHR:0" to getString(R.string.prayer_name_dhuhr),
            "ASR:0" to getString(R.string.prayer_name_asr),
            "MAGHRIB:0" to getString(R.string.prayer_name_maghrib),
            "ISHA:0" to getString(R.string.prayer_name_isha),
        )
        smartOptions.forEachIndexed { idx, (anchor, label) ->
            val exists = alarms.any { it.prayerAnchor == anchor && it.enabled }
            presetRow.addView(
                ClockUi.chip(this, label, p, selected = exists, iconRes = R.drawable.ic_mosque) {
                    addQuickPrayerAlarm(anchor, label)
                },
                ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 8) else 0),
            )
        }
        presetScroll.addView(presetRow)
        fajrCard.addView(presetScroll)
        col.addView(fajrCard, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Alarm Cards List
        alarms.forEach { alarm ->
            val card = ClockUi.card(this, p, padDp = 16)
            card.isClickable = true
            card.isFocusable = true
            card.background = ClockUi.ripple(card.background, p.emerald, ClockUi.dp(this, 20))
            card.setOnClickListener { openAlarmEditor(alarm) }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val (dispH, dispM) = AlarmMath.displayHourMinute(
                alarm, ZoneId.systemDefault(),
                fajrInfo.todayMs, fajrInfo.tomorrowMs,
                prayerTodayMap = fajrInfo.todayByPrayer,
                prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
            )
            val (timeStr, periodStr) = NumeralFormatter.formatClock(dispH, dispM, is24, arabic, getString(R.string.am), getString(R.string.pm))
            val timeBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
            timeBox.addView(ClockUi.label(this, timeStr, p, 34f, bold = true, color = if (alarm.enabled) p.ink else p.muted))
            if (periodStr.isNotEmpty()) {
                timeBox.addView(ClockUi.label(this, periodStr, p, 14f, bold = true, color = if (alarm.enabled) p.emerald else p.muted).apply {
                    setPadding(ClockUi.dp(this@MainActivity, 6), 0, 0, ClockUi.dp(this@MainActivity, 6))
                })
            }
            topRow.addView(timeBox, ClockUi.lp(0, WRAP_CONTENT, 1f))
            topRow.addView(ClockUi.SahlToggle(this, p, alarm.enabled) { checked ->
                toggleAlarm(alarm.id, checked)
            })
            card.addView(topRow)

            val metaRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titlePart = alarm.label.ifBlank { AlarmMath.repeatSummary(alarm.repeatDays, isAr) }
            val metaText = if (alarm.label.isNotBlank()) "$titlePart · ${AlarmMath.repeatSummary(alarm.repeatDays, isAr)}" else titlePart
            metaRow.addView(ClockUi.label(this, metaText, p, 13f, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 1f))

            if (alarm.isPrayerLinked) {
                val rel = prayerRelativeLabel(alarm.prayerName(), alarm.prayerOffsetMinutes(), arabic)
                val resolvedClock = if (periodStr.isNotEmpty()) "$timeStr $periodStr" else timeStr
                val badgeTxt = "$rel · $resolvedClock"
                metaRow.addView(ClockUi.label(this, badgeTxt, p, 11f, bold = true, color = p.gold).apply {
                    background = ClockUi.shape(p.emeraldSoft, ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 1), p.gold)
                    setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2),
                        ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2))
                })
            }
            if (alarm.hasChallenge()) {
                val chTxt = when (alarm.challengeType) {
                    AlarmItem.CHALLENGE_MATH -> getString(R.string.challenge_badge_math)
                    AlarmItem.CHALLENGE_MEMORY -> getString(R.string.challenge_badge_memory)
                    else -> getString(R.string.challenge_badge_shake)
                }
                metaRow.addView(ClockUi.label(this, chTxt, p, 11f, bold = true, color = p.gold).apply {
                    background = ClockUi.shape(p.surfaceAlt, ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 1), p.gold)
                    setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2),
                        ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2))
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))
            }
            val nowMsCard = System.currentTimeMillis()
            if (alarm.snoozedUntilMs > nowMsCard) {
                metaRow.addView(ClockUi.label(this, getString(R.string.alarm_snoozed_badge), p, 11f, bold = true, color = p.emerald).apply {
                    background = ClockUi.shape(p.emeraldSoft, ClockUi.dp(this@MainActivity, 10))
                    setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2),
                        ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2))
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))
            }
            card.addView(metaRow, ClockUi.lp(top = ClockUi.dp(this, 6)))

            // Quick card actions: Cancel snooze / Skip next / Restore skipped
            if (alarm.snoozedUntilMs > nowMsCard) {
                val qRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                qRow.addView(ClockUi.chip(this, getString(R.string.alarm_cancel_snooze), p, selected = true, iconRes = R.drawable.ic_close) {
                    cancelAlarmSnooze(alarm.id)
                })
                card.addView(qRow, ClockUi.lp(top = ClockUi.dp(this, 8)))
            } else if (alarm.enabled && alarm.repeatDays != 0) {
                val skipping = AlarmMath.isSkippingNext(alarm, nowMsCard)
                val nextUnskipped = AlarmMath.nextTriggerMillis(
                    alarm = alarm.copy(skipUntilMs = 0L),
                    nowMs = nowMsCard,
                    zone = ZoneId.systemDefault(),
                    fajrTodayMs = fajrInfo.todayMs,
                    fajrTomorrowMs = fajrInfo.tomorrowMs,
                    prayerTodayMap = fajrInfo.todayByPrayer,
                    prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
                )
                if (skipping) {
                    val qRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    qRow.addView(ClockUi.chip(this, getString(R.string.alarm_skipped_restore), p, selected = true, iconRes = R.drawable.ic_reset) {
                        setAlarmSkipUntil(alarm.id, 0L)
                    })
                    card.addView(qRow, ClockUi.lp(top = ClockUi.dp(this, 8)))
                } else if (nextUnskipped != null && (nextUnskipped - nowMsCard) <= 36 * 3_600_000L) {
                    val qRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    qRow.addView(ClockUi.chip(this, getString(R.string.alarm_skip_next), p, selected = false) {
                        setAlarmSkipUntil(alarm.id, nextUnskipped)
                    })
                    card.addView(qRow, ClockUi.lp(top = ClockUi.dp(this, 8)))
                }
            }
            col.addView(card, ClockUi.lp(bottom = ClockUi.dp(this, 10)))
        }

        scroll.addView(col)
        return scroll
    }

    private fun tickAlarms() {
        val cdTv = alarmsHeroCountdownTv ?: return
        val arabic = ClockPrefs.useArabicNumerals(this)
        val is24 = ClockPrefs.is24h(this)
        val next = AlarmMath.findNextAlarm(
            alarms = ClockPrefs.loadAlarms(this),
            nowMs = System.currentTimeMillis(),
            zone = ZoneId.systemDefault(),
            fajrTodayMs = fajrInfo.todayMs,
            fajrTomorrowMs = fajrInfo.tomorrowMs,
            prayerTodayMap = fajrInfo.todayByPrayer,
            prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
        ) ?: return
        val delta = next.second - System.currentTimeMillis()
        cdTv.text = formatCountdown(delta, arabic)
        val zdt = Instant.ofEpochMilli(next.second).atZone(ZoneId.systemDefault())
        val (t, ap) = NumeralFormatter.formatClock(zdt.hour, zdt.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        alarmsHeroTimeTv?.text = if (ap.isNotEmpty()) "$t $ap" else t
        topSubtitle.text = "${getString(R.string.alarm_next_prefix)} · ${formatCountdown(delta, arabic)}"
    }

    private fun addQuickNapAlarm(minutes: Int) {
        val arabic = ClockPrefs.useArabicNumerals(this)
        val target = ZonedDateTime.now().plusMinutes(minutes.toLong())
        val item = AlarmItem(
            id = System.currentTimeMillis(),
            hour = target.hour,
            minute = target.minute,
            repeatDays = 0,
            label = getString(R.string.alarm_nap_label, NumeralFormatter.formatDigits(minutes.toString(), arabic)),
            enabled = true,
            vibrate = ClockPrefs.defaultVibrate(this),
            fadeInSeconds = ClockPrefs.defaultFade(this).coerceAtMost(20),
            snoozeMinutes = 5,
        )
        val list = ClockPrefs.loadAlarms(this) + item
        ClockPrefs.saveAlarms(this, list)
        val trigger = AlarmScheduler.scheduleAlarm(
            this, item,
            fajrTodayMs = fajrInfo.todayMs,
            fajrTomorrowMs = fajrInfo.tomorrowMs,
            prayerTodayMap = fajrInfo.todayByPrayer,
            prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
        )
        ClockWidgetProvider.updateAll(this)
        if (trigger != null) {
            Toast.makeText(
                this,
                getString(R.string.alarm_saved_in, formatCountdown(trigger - System.currentTimeMillis(), arabic)),
                Toast.LENGTH_SHORT,
            ).show()
        }
        renderTab()
    }

    private fun cancelAlarmSnooze(id: Long) {
        val updated = ClockPrefs.loadAlarms(this).map { a ->
            if (a.id == id) a.copy(snoozedUntilMs = 0L, snoozeCount = 0) else a
        }
        ClockPrefs.saveAlarms(this, updated)
        updated.firstOrNull { it.id == id }?.let {
            if (it.enabled) AlarmScheduler.scheduleAlarm(
                this, it,
                fajrTodayMs = fajrInfo.todayMs,
                fajrTomorrowMs = fajrInfo.tomorrowMs,
                prayerTodayMap = fajrInfo.todayByPrayer,
                prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
            )
        }
        ClockWidgetProvider.updateAll(this)
        renderTab()
    }

    private fun setAlarmSkipUntil(id: Long, skipUntilMs: Long) {
        val updated = ClockPrefs.loadAlarms(this).map { a ->
            if (a.id == id) a.copy(skipUntilMs = skipUntilMs) else a
        }
        ClockPrefs.saveAlarms(this, updated)
        updated.firstOrNull { it.id == id }?.let {
            if (it.enabled) AlarmScheduler.scheduleAlarm(
                this, it,
                fajrTodayMs = fajrInfo.todayMs,
                fajrTomorrowMs = fajrInfo.tomorrowMs,
                prayerTodayMap = fajrInfo.todayByPrayer,
                prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
            )
        }
        ClockWidgetProvider.updateAll(this)
        renderTab()
    }

    private fun prayerDisplayName(prayer: String?): String = when (prayer) {
        PrayerAnchor.FAJR -> getString(R.string.prayer_name_fajr)
        PrayerAnchor.SUNRISE -> getString(R.string.prayer_name_sunrise)
        PrayerAnchor.DHUHR -> getString(R.string.prayer_name_dhuhr)
        PrayerAnchor.ASR -> getString(R.string.prayer_name_asr)
        PrayerAnchor.MAGHRIB -> getString(R.string.prayer_name_maghrib)
        PrayerAnchor.ISHA -> getString(R.string.prayer_name_isha)
        else -> getString(R.string.prayer_name_fajr)
    }

    private fun prayerRelativeLabel(prayer: String?, offsetMinutes: Int, arabic: Boolean): String {
        val pName = prayerDisplayName(prayer)
        return when {
            offsetMinutes < 0 -> getString(
                R.string.prayer_before_fmt,
                NumeralFormatter.formatDigits((-offsetMinutes).toString(), arabic),
                pName,
            )
            offsetMinutes > 0 -> getString(
                R.string.prayer_after_fmt,
                NumeralFormatter.formatDigits(offsetMinutes.toString(), arabic),
                pName,
            )
            else -> getString(R.string.prayer_at_fmt, pName)
        }
    }

    private fun buildBedtimeCard(p: ClockUi.Palette, arabic: Boolean, is24: Boolean): View {
        val cfg = ClockPrefs.loadBedtime(this)
        val card = ClockUi.card(this, p, padDp = 14)
        card.isClickable = true
        card.isFocusable = true
        card.background = ClockUi.ripple(card.background, p.emerald, ClockUi.dp(this, 20))
        card.setOnClickListener { openBedtimeEditor() }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val arcBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 84), ClockUi.dp(this@MainActivity, 84)).apply {
                marginEnd = ClockUi.dp(this@MainActivity, 14)
            }
        }
        arcBox.addView(ClockUi.SleepArcView(this, p).apply { config = cfg }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val (dh, dm) = BedtimeMath.durationParts(cfg)
        val durStr = getString(
            R.string.bedtime_duration_short,
            NumeralFormatter.formatDigits(dh.toString(), arabic),
            NumeralFormatter.formatDigits(dm.toString(), arabic),
        )
        arcBox.addView(ClockUi.label(this, durStr, p, 11.5f, bold = true, color = p.ink).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        row.addView(arcBox)

        val infoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        infoCol.addView(ClockUi.label(this, getString(R.string.bedtime_title), p, 14.5f, bold = true, color = p.emerald))
        val (bt, bap) = NumeralFormatter.formatClock(cfg.bedHour, cfg.bedMinute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        val (wt, wap) = NumeralFormatter.formatClock(cfg.wakeHour, cfg.wakeMinute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        val bedStr = if (bap.isNotEmpty()) "$bt $bap" else bt
        val wakeStr = if (wap.isNotEmpty()) "$wt $wap" else wt
        infoCol.addView(ClockUi.label(this, "$bedStr → $wakeStr", p, 15.5f, bold = true, color = p.ink),
            ClockUi.lp(top = ClockUi.dp(this, 2)))
        val qLabel = when (BedtimeMath.quality(cfg)) {
            BedtimeMath.SleepQuality.OPTIMAL -> getString(R.string.bedtime_quality_optimal)
            BedtimeMath.SleepQuality.SHORT -> getString(R.string.bedtime_quality_short)
            BedtimeMath.SleepQuality.EXTENDED -> getString(R.string.bedtime_quality_extended)
        }
        val cycles = BedtimeMath.cycleCountApprox(cfg)
        val cyclesFmt = NumeralFormatter.formatDigits(String.format(Locale.US, "%.1f", cycles).removeSuffix(".0"), arabic)
        infoCol.addView(ClockUi.label(this, "$qLabel · ${getString(R.string.bedtime_cycles_approx, cyclesFmt)}", p, 12f, color = p.muted), ClockUi.lp(top = ClockUi.dp(this, 2)))
        row.addView(infoCol, ClockUi.lp(0, WRAP_CONTENT, 1f))

        row.addView(ClockUi.SahlToggle(this, p, cfg.enabled) { on ->
            val updated = ClockPrefs.loadBedtime(this).copy(enabled = on)
            ClockPrefs.saveBedtime(this, updated)
            AlarmScheduler.scheduleBedtimeReminder(this)
            renderTab()
        })

        card.addView(row)
        return card
    }

    private fun openBedtimeEditor() {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val cur = ClockPrefs.loadBedtime(this)
        var bedH = cur.bedHour
        var bedM = cur.bedMinute
        var wakeH = cur.wakeHour
        var wakeM = cur.wakeMinute
        var remBefore = cur.reminderMinutesBefore
        var enabled = cur.enabled

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val previewTv = ClockUi.label(this, "", p, 14f, bold = true, color = p.emerald).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        val arcView = ClockUi.SleepArcView(this, p).apply {
            layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 144), ClockUi.dp(this@MainActivity, 144)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = ClockUi.dp(this@MainActivity, 6)
            }
        }
        fun refreshPreview() {
            val draft = BedtimeConfig(bedH, bedM, wakeH, wakeM, true, remBefore)
            arcView.config = draft
            val (dh, dm) = BedtimeMath.durationParts(draft)
            previewTv.text = getString(
                R.string.bedtime_duration_short,
                NumeralFormatter.formatDigits(dh.toString(), arabic),
                NumeralFormatter.formatDigits(dm.toString(), arabic),
            )
        }
        content.addView(arcView)
        content.addView(previewTv, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, bottom = ClockUi.dp(this, 12)))

        // Bedtime steppers (12h/24h aware)
        val is24 = ClockPrefs.is24h(this)
        content.addView(ClockUi.label(this, getString(R.string.bedtime_sleep_at), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(bottom = ClockUi.dp(this, 4)))
        val bedContainer = FrameLayout(this)
        val wakeContainer = FrameLayout(this)

        fun renderBedtimeSteppers() {
            bedContainer.removeAllViews()
            val bedWrap = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            bedWrap.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_hour), p,
                {
                    val hDisp = if (is24) NumeralFormatter.pad2(bedH) else {
                        val h12 = if (bedH % 12 == 0) 12 else bedH % 12
                        h12.toString()
                    }
                    NumeralFormatter.formatDigits(hDisp, arabic)
                },
                { bedH = (bedH + 1) % 24; refreshPreview(); renderBedtimeSteppers() },
                { bedH = (bedH + 23) % 24; refreshPreview(); renderBedtimeSteppers() }))
            bedWrap.addView(ClockUi.label(this, ":", p, 28f, bold = true).apply {
                setPadding(ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 18), ClockUi.dp(this@MainActivity, 10), 0)
            })
            bedWrap.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_minute), p,
                { NumeralFormatter.formatDigits(NumeralFormatter.pad2(bedM), arabic) },
                { bedM = (bedM + 5) % 60; refreshPreview() },
                { bedM = (bedM + 55) % 60; refreshPreview() }))
            if (!is24) {
                val apCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
                val isPm = bedH >= 12
                apCol.addView(ClockUi.chip(this, getString(R.string.am), p, selected = !isPm) {
                    if (bedH >= 12) bedH -= 12; refreshPreview(); renderBedtimeSteppers()
                })
                apCol.addView(ClockUi.chip(this, getString(R.string.pm), p, selected = isPm) {
                    if (bedH < 12) bedH += 12; refreshPreview(); renderBedtimeSteppers()
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = ClockUi.dp(this, 6)))
                bedWrap.addView(apCol, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 10)))
            }
            bedContainer.addView(bedWrap)
            ClockUi.applyFont(bedContainer)
        }

        fun renderWakeSteppers() {
            wakeContainer.removeAllViews()
            val wakeWrap = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            wakeWrap.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_hour), p,
                {
                    val hDisp = if (is24) NumeralFormatter.pad2(wakeH) else {
                        val h12 = if (wakeH % 12 == 0) 12 else wakeH % 12
                        h12.toString()
                    }
                    NumeralFormatter.formatDigits(hDisp, arabic)
                },
                { wakeH = (wakeH + 1) % 24; refreshPreview(); renderWakeSteppers() },
                { wakeH = (wakeH + 23) % 24; refreshPreview(); renderWakeSteppers() }))
            wakeWrap.addView(ClockUi.label(this, ":", p, 28f, bold = true).apply {
                setPadding(ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 18), ClockUi.dp(this@MainActivity, 10), 0)
            })
            wakeWrap.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_minute), p,
                { NumeralFormatter.formatDigits(NumeralFormatter.pad2(wakeM), arabic) },
                { wakeM = (wakeM + 5) % 60; refreshPreview() },
                { wakeM = (wakeM + 55) % 60; refreshPreview() }))
            if (!is24) {
                val apCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
                val isPm = wakeH >= 12
                apCol.addView(ClockUi.chip(this, getString(R.string.am), p, selected = !isPm) {
                    if (wakeH >= 12) wakeH -= 12; refreshPreview(); renderWakeSteppers()
                })
                apCol.addView(ClockUi.chip(this, getString(R.string.pm), p, selected = isPm) {
                    if (wakeH < 12) wakeH += 12; refreshPreview(); renderWakeSteppers()
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = ClockUi.dp(this, 6)))
                wakeWrap.addView(apCol, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 10)))
            }
            wakeContainer.addView(wakeWrap)
            ClockUi.applyFont(wakeContainer)
        }

        renderBedtimeSteppers()
        content.addView(bedContainer, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Optimal Sleep Cycle chips + Wake at Fajr
        content.addView(ClockUi.label(this, getString(R.string.bedtime_cycles_title), p, 12f, bold = true, color = p.gold),
            ClockUi.lp(bottom = ClockUi.dp(this, 6)))
        val cyclesScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val cyclesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun rebuildCycleChips() {
            cyclesRow.removeAllViews()
            BedtimeMath.sleepCycleOptionsFromBedtime(bedH, bedM).forEachIndexed { idx, opt ->
                val durStr = if (opt.sleepMinutes == 0) "${NumeralFormatter.formatDigits(opt.sleepHours.toString(), arabic)}h"
                else "${NumeralFormatter.formatDigits(opt.sleepHours.toString(), arabic)}.5h"
                val lbl = getString(
                    R.string.bedtime_cycle_chip,
                    NumeralFormatter.formatDigits(opt.cycles.toString(), arabic),
                    durStr,
                )
                cyclesRow.addView(ClockUi.chip(this, lbl, p, selected = wakeH == opt.wakeHour && wakeM == opt.wakeMinute) {
                    wakeH = opt.wakeHour
                    wakeM = opt.wakeMinute
                    refreshPreview()
                    renderWakeSteppers()
                    rebuildCycleChips()
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 6) else 0))
            }
            val fajrMs = fajrInfo.todayByPrayer[PrayerAnchor.FAJR]?.takeIf { it > 0L }
                ?: fajrInfo.todayMs.takeIf { it > 0L }
                ?: AlarmMath.defaultPrayerEpoch(PrayerAnchor.FAJR, java.time.LocalDate.now(), ZoneId.systemDefault())
            val fz = Instant.ofEpochMilli(fajrMs).atZone(ZoneId.systemDefault())
            cyclesRow.addView(ClockUi.chip(this, getString(R.string.bedtime_wake_fajr), p,
                selected = wakeH == fz.hour && wakeM == fz.minute, iconRes = R.drawable.ic_mosque) {
                wakeH = fz.hour
                wakeM = fz.minute
                refreshPreview()
                renderWakeSteppers()
                rebuildCycleChips()
            }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))
            ClockUi.applyFont(cyclesRow)
        }
        rebuildCycleChips()
        cyclesScroll.addView(cyclesRow)
        content.addView(cyclesScroll, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Wake time steppers
        content.addView(ClockUi.label(this, getString(R.string.bedtime_wake_at), p, 12.5f, bold = true, color = p.gold),
            ClockUi.lp(bottom = ClockUi.dp(this, 4)))
        renderWakeSteppers()
        content.addView(wakeContainer, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        // Reminder chips (15 / 30 / 60 min before)
        content.addView(ClockUi.label(this, getString(R.string.bedtime_reminder_label), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(bottom = ClockUi.dp(this, 6)))
        val remRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun rebuildRem() {
            remRow.removeAllViews()
            listOf(15, 30, 60).forEachIndexed { idx, mins ->
                val lbl = getString(R.string.minutes_label, NumeralFormatter.formatDigits(mins.toString(), arabic))
                remRow.addView(ClockUi.chip(this, lbl, p, selected = remBefore == mins) {
                    remBefore = mins; rebuildRem()
                }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) ClockUi.dp(this, 8) else 0))
            }
        }
        rebuildRem()
        content.addView(remRow, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        val enRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        enRow.addView(ClockUi.label(this, getString(R.string.bedtime_enable_reminder), p, 14.5f, bold = true), ClockUi.lp(0, WRAP_CONTENT, 1f))
        enRow.addView(ClockUi.SahlToggle(this, p, enabled) { enabled = it })
        content.addView(enRow, ClockUi.lp(bottom = ClockUi.dp(this, 8)))

        var syncWakeAlarm = false
        val syncRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        syncRow.addView(ClockUi.label(this, getString(R.string.bedtime_sync_wake_alarm), p, 14.5f, bold = true), ClockUi.lp(0, WRAP_CONTENT, 1f))
        syncRow.addView(ClockUi.SahlToggle(this, p, false) { syncWakeAlarm = it })
        content.addView(syncRow)

        refreshPreview()
        ClockUi.bottomSheet(this, getString(R.string.bedtime_title), content, actions = listOf(
            ClockUi.Action(getString(R.string.cancel)),
            ClockUi.Action(getString(R.string.save), primary = true) {
                ClockPrefs.saveBedtime(this, BedtimeConfig(bedH, bedM, wakeH, wakeM, enabled, remBefore))
                AlarmScheduler.scheduleBedtimeReminder(this)
                if (syncWakeAlarm) {
                    val wakeLabel = getString(R.string.bedtime_wake_alarm_label)
                    val list = ClockPrefs.loadAlarms(this).toMutableList()
                    val existingIdx = list.indexOfFirst { it.label == wakeLabel && !it.isPrayerLinked }
                    val wakeItem = if (existingIdx >= 0) {
                        list[existingIdx].copy(hour = wakeH, minute = wakeM, repeatDays = AlarmItem.ALL_DAYS, enabled = true, snoozedUntilMs = 0L)
                            .also { list[existingIdx] = it }
                    } else {
                        AlarmItem(
                            id = System.currentTimeMillis(),
                            hour = wakeH,
                            minute = wakeM,
                            repeatDays = AlarmItem.ALL_DAYS,
                            label = wakeLabel,
                            enabled = true,
                            vibrate = ClockPrefs.defaultVibrate(this),
                            fadeInSeconds = ClockPrefs.defaultFade(this),
                            snoozeMinutes = ClockPrefs.defaultSnooze(this),
                        ).also { list.add(it) }
                    }
                    ClockPrefs.saveAlarms(this, list)
                    AlarmScheduler.scheduleAlarm(
                        this, wakeItem,
                        fajrTodayMs = fajrInfo.todayMs,
                        fajrTomorrowMs = fajrInfo.tomorrowMs,
                        prayerTodayMap = fajrInfo.todayByPrayer,
                        prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
                    )
                    ClockWidgetProvider.updateAll(this)
                }
                renderTab()
            },
        ))
    }

    private fun addQuickPrayerAlarm(anchor: String, label: String) {
        val alarms = ClockPrefs.loadAlarms(this).toMutableList()
        val existingIdx = alarms.indexOfFirst { it.prayerAnchor == anchor }
        val item = if (existingIdx >= 0) {
            alarms[existingIdx].copy(enabled = true, snoozedUntilMs = 0L).also { alarms[existingIdx] = it }
        } else {
            AlarmItem(
                id = System.currentTimeMillis(),
                hour = AlarmMath.DEFAULT_FAJR_HOUR,
                minute = AlarmMath.DEFAULT_FAJR_MINUTE,
                repeatDays = AlarmItem.ALL_DAYS,
                label = label,
                enabled = true,
                vibrate = ClockPrefs.defaultVibrate(this),
                fadeInSeconds = ClockPrefs.defaultFade(this),
                snoozeMinutes = ClockPrefs.defaultSnooze(this),
                prayerAnchor = anchor,
            ).also { alarms.add(it) }
        }
        ClockPrefs.saveAlarms(this, alarms)
        val trigger = AlarmScheduler.scheduleAlarm(
            this, item,
            fajrTodayMs = fajrInfo.todayMs,
            fajrTomorrowMs = fajrInfo.tomorrowMs,
            prayerTodayMap = fajrInfo.todayByPrayer,
            prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
        )
        ClockWidgetProvider.updateAll(this)
        Toast.makeText(
            this,
            if (trigger != null) getString(R.string.alarm_saved_in, formatCountdown(trigger - System.currentTimeMillis(), ClockPrefs.useArabicNumerals(this)))
            else getString(R.string.prayer_added_toast, label),
            Toast.LENGTH_SHORT,
        ).show()
        renderTab()
    }

    private fun toggleAlarm(id: Long, enabled: Boolean) {
        val updated = ClockPrefs.loadAlarms(this).map { a ->
            if (a.id == id) a.copy(enabled = enabled, snoozedUntilMs = 0L) else a
        }
        ClockPrefs.saveAlarms(this, updated)
        val item = updated.firstOrNull { it.id == id }
        if (item != null && enabled) {
            val trigger = AlarmScheduler.scheduleAlarm(
                this, item,
                fajrTodayMs = fajrInfo.todayMs,
                fajrTomorrowMs = fajrInfo.tomorrowMs,
                prayerTodayMap = fajrInfo.todayByPrayer,
                prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
            )
            if (trigger != null) {
                Toast.makeText(
                    this,
                    getString(R.string.alarm_saved_in, formatCountdown(trigger - System.currentTimeMillis(), ClockPrefs.useArabicNumerals(this))),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        } else {
            AlarmScheduler.cancelAlarm(this, id)
        }
        ClockWidgetProvider.updateAll(this)
        updateTopSubtitle()
        renderTab()
    }

    private fun openAlarmEditor(existing: AlarmItem?, isNewDraft: Boolean = false) {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val is24 = ClockPrefs.is24h(this)
        val cal = java.util.Calendar.getInstance()

        var hour = existing?.hour ?: cal.get(java.util.Calendar.HOUR_OF_DAY)
        var minute = existing?.minute ?: cal.get(java.util.Calendar.MINUTE)
        var repeatDays = existing?.repeatDays ?: 0
        var vibrate = existing?.vibrate ?: ClockPrefs.defaultVibrate(this)
        var fadeSec = existing?.fadeInSeconds ?: ClockPrefs.defaultFade(this)
        var snoozeMin = existing?.snoozeMinutes ?: ClockPrefs.defaultSnooze(this)
        var maxSnoozes = existing?.maxSnoozes ?: 0
        var usePrayer = existing?.isPrayerLinked == true
        var selectedPrayer = existing?.prayerName() ?: PrayerAnchor.FAJR
        var prayerOffset = existing?.prayerOffsetMinutes() ?: 0
        var challengeType = existing?.challengeType ?: AlarmItem.CHALLENGE_NONE
        var challengeLevel = existing?.challengeLevel ?: AlarmItem.LEVEL_EASY
        var challengeCount = existing?.challengeCount ?: 1
        var shakeTarget = existing?.shakeTarget ?: 10
        var ringtoneUri = existing?.ringtoneUri ?: ""
        val isEditingExisting = existing != null && !isNewDraft

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Mode toggle: Clock Time vs Prayer-Linked
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val modeContainer = FrameLayout(this)

        fun buildTimeOrPrayerSection() {
            modeRow.removeAllViews()
            modeRow.addView(ClockUi.chip(this, getString(R.string.alarm_mode_clock), p, selected = !usePrayer, iconRes = R.drawable.ic_tab_alarm) {
                usePrayer = false; buildTimeOrPrayerSection()
            }, ClockUi.lp(0, WRAP_CONTENT, 1f))
            modeRow.addView(ClockUi.chip(this, getString(R.string.alarm_mode_prayer), p, selected = usePrayer, iconRes = R.drawable.ic_mosque) {
                usePrayer = true; buildTimeOrPrayerSection()
            }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 8)))

            modeContainer.removeAllViews()
            if (!usePrayer) {
                val timeWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                val timeRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                val hrCol = ClockUi.stepperColumn(
                    this, getString(R.string.alarm_hour), p,
                    getValue = {
                        val hDisp = if (is24) NumeralFormatter.pad2(hour) else {
                            val h12 = if (hour % 12 == 0) 12 else hour % 12
                            h12.toString()
                        }
                        NumeralFormatter.formatDigits(hDisp, arabic)
                    },
                    onUp = { hour = (hour + 1) % 24; buildTimeOrPrayerSection() },
                    onDown = { hour = (hour + 23) % 24; buildTimeOrPrayerSection() },
                )
                val minCol = ClockUi.stepperColumn(
                    this, getString(R.string.alarm_minute), p,
                    getValue = { NumeralFormatter.formatDigits(NumeralFormatter.pad2(minute), arabic) },
                    onUp = { minute = (minute + 1) % 60 },
                    onDown = { minute = (minute + 59) % 60 },
                )
                timeRow.addView(hrCol)
                timeRow.addView(ClockUi.label(this, ":", p, 32f, bold = true, color = p.ink).apply {
                    setPadding(ClockUi.dp(this@MainActivity, 12), ClockUi.dp(this@MainActivity, 18), ClockUi.dp(this@MainActivity, 12), 0)
                })
                timeRow.addView(minCol)
                if (!is24) {
                    val apCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
                    val isPm = hour >= 12
                    apCol.addView(ClockUi.chip(this, getString(R.string.am), p, selected = !isPm) {
                        if (hour >= 12) hour -= 12; buildTimeOrPrayerSection()
                    })
                    apCol.addView(ClockUi.chip(this, getString(R.string.pm), p, selected = isPm) {
                        if (hour < 12) hour += 12; buildTimeOrPrayerSection()
                    }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = ClockUi.dp(this, 6)))
                    timeRow.addView(apCol, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 10)))
                }
                timeWrap.addView(timeRow)
                // -5m / +5m quick minute nudge chips
                val nudgeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                nudgeRow.addView(ClockUi.chip(this, NumeralFormatter.formatDigits("-5m", arabic), p) {
                    ClockUi.tickHaptic(nudgeRow); minute = (minute + 55) % 60; buildTimeOrPrayerSection()
                })
                nudgeRow.addView(ClockUi.chip(this, NumeralFormatter.formatDigits("+5m", arabic), p) {
                    ClockUi.tickHaptic(nudgeRow); minute = (minute + 5) % 60; buildTimeOrPrayerSection()
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))
                timeWrap.addView(nudgeRow, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = ClockUi.dp(this, 8)))
                modeContainer.addView(timeWrap)
            } else {
                val pCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val previewTv = ClockUi.label(this, "", p, 14f, bold = true, color = p.gold).apply {
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    background = ClockUi.shape(p.emeraldSoft, ClockUi.dp(this@MainActivity, 12), ClockUi.dp(this@MainActivity, 1), p.gold)
                    setPadding(ClockUi.dp(this@MainActivity, 12), ClockUi.dp(this@MainActivity, 8),
                        ClockUi.dp(this@MainActivity, 12), ClockUi.dp(this@MainActivity, 8))
                }
                val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
                val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val pChipsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
                val pChipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val dirRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val offsetStepRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                val sliderHost = FrameLayout(this)

                fun updatePrayerPreview() {
                    val nowMs = System.currentTimeMillis()
                    val zone = ZoneId.systemDefault()
                    val anchor = PrayerAnchor.format(selectedPrayer, prayerOffset)
                    val draft = AlarmItem(id = 0L, hour = 5, minute = 0, prayerAnchor = anchor, repeatDays = repeatDays)
                    val triggerMs = AlarmMath.nextTriggerMillis(
                        alarm = draft.copy(enabled = true, snoozedUntilMs = 0L),
                        nowMs = nowMs,
                        zone = zone,
                        fajrTodayMs = fajrInfo.todayMs,
                        fajrTomorrowMs = fajrInfo.tomorrowMs,
                        prayerTodayMap = fajrInfo.todayByPrayer,
                        prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
                    )
                    val (dh, dm, dayHint) = if (triggerMs != null) {
                        val z = Instant.ofEpochMilli(triggerMs).atZone(zone)
                        val todayDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
                        val hint = if (z.toLocalDate() == todayDate) getString(R.string.prayer_preview_today)
                        else getString(R.string.prayer_preview_tomorrow)
                        Triple(z.hour, z.minute, hint)
                    } else {
                        Triple(5, 0, getString(R.string.prayer_preview_today))
                    }
                    val (t, ap) = NumeralFormatter.formatClock(dh, dm, is24, arabic, getString(R.string.am), getString(R.string.pm))
                    val timeStr = if (ap.isNotEmpty()) "$t $ap" else t
                    val rel = prayerRelativeLabel(selectedPrayer, prayerOffset, arabic)
                    previewTv.text = "$rel · $timeStr ($dayHint)"
                }

                lateinit var rebuildAllPrayerControls: () -> Unit

                val quickPresets = listOf(
                    Triple(PrayerAnchor.FAJR, -45, getString(R.string.prayer_preset_tahajjud)),
                    Triple(PrayerAnchor.FAJR, -25, getString(R.string.prayer_preset_suhoor)),
                    Triple(PrayerAnchor.FAJR, 0, getString(R.string.prayer_preset_fajr)),
                    Triple(PrayerAnchor.SUNRISE, 20, getString(R.string.prayer_preset_duha)),
                )

                fun rebuildSlider() {
                    sliderHost.removeAllViews()
                    val clampedSteps = (prayerOffset.coerceIn(-120, 120) / 5)
                    sliderHost.addView(ClockUi.SahlSlider(this, p, -24, 24, clampedSteps) { step ->
                        prayerOffset = step * 5
                        updatePrayerPreview()
                        rebuildAllPrayerControls()
                    })
                    ClockUi.applyFont(sliderHost)
                }

                rebuildAllPrayerControls = {
                    presetRow.removeAllViews()
                    quickPresets.forEachIndexed { idx, (pr, off, lbl) ->
                        val active = selectedPrayer == pr && prayerOffset == off
                        val offFmt = if (off == 0) "" else " (${NumeralFormatter.formatDigits(AlarmMath.formatOffsetSigned(off), arabic)}m)"
                        presetRow.addView(
                            ClockUi.chip(this, "$lbl$offFmt", p, selected = active, iconRes = R.drawable.ic_mosque) {
                                ClockUi.tickHaptic(presetRow)
                                selectedPrayer = pr
                                prayerOffset = off
                                rebuildSlider()
                                rebuildAllPrayerControls()
                            },
                            ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 6) else 0),
                        )
                    }

                    pChipsRow.removeAllViews()
                    PrayerAnchor.ALL_PRAYERS.forEachIndexed { idx, pr ->
                        pChipsRow.addView(
                            ClockUi.chip(this, prayerDisplayName(pr), p, selected = selectedPrayer == pr) {
                                selectedPrayer = pr
                                rebuildAllPrayerControls()
                            },
                            ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 6) else 0),
                        )
                    }

                    dirRow.removeAllViews()
                    dirRow.addView(ClockUi.chip(this, getString(R.string.prayer_dir_before), p, selected = prayerOffset < 0) {
                        if (prayerOffset >= 0) prayerOffset = if (prayerOffset == 0) -25 else -prayerOffset
                        rebuildSlider()
                        rebuildAllPrayerControls()
                    }, ClockUi.lp(0, WRAP_CONTENT, 1f))
                    dirRow.addView(ClockUi.chip(this, getString(R.string.prayer_dir_at), p, selected = prayerOffset == 0) {
                        prayerOffset = 0
                        rebuildSlider()
                        rebuildAllPrayerControls()
                    }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 6)))
                    dirRow.addView(ClockUi.chip(this, getString(R.string.prayer_dir_after), p, selected = prayerOffset > 0) {
                        if (prayerOffset <= 0) prayerOffset = if (prayerOffset == 0) 20 else -prayerOffset
                        rebuildSlider()
                        rebuildAllPrayerControls()
                    }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 6)))

                    offsetStepRow.removeAllViews()
                    offsetStepRow.addView(ClockUi.chip(this, NumeralFormatter.formatDigits("-15m", arabic), p) {
                        prayerOffset = (prayerOffset - 15).coerceIn(-120, 120)
                        rebuildSlider(); rebuildAllPrayerControls()
                    })
                    offsetStepRow.addView(ClockUi.chip(this, NumeralFormatter.formatDigits("-5m", arabic), p) {
                        prayerOffset = (prayerOffset - 5).coerceIn(-120, 120)
                        rebuildSlider(); rebuildAllPrayerControls()
                    }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))
                    offsetStepRow.addView(
                        ClockUi.label(
                            this,
                            NumeralFormatter.formatDigits("${AlarmMath.formatOffsetSigned(prayerOffset)}m", arabic),
                            p, 14f, bold = true, color = p.ink,
                        ).apply {
                            setPadding(ClockUi.dp(this@MainActivity, 10), 0, ClockUi.dp(this@MainActivity, 10), 0)
                        }
                    )
                    offsetStepRow.addView(ClockUi.chip(this, NumeralFormatter.formatDigits("+5m", arabic), p) {
                        prayerOffset = (prayerOffset + 5).coerceIn(-120, 120)
                        rebuildSlider(); rebuildAllPrayerControls()
                    })
                    offsetStepRow.addView(ClockUi.chip(this, NumeralFormatter.formatDigits("+15m", arabic), p) {
                        prayerOffset = (prayerOffset + 15).coerceIn(-120, 120)
                        rebuildSlider(); rebuildAllPrayerControls()
                    }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))

                    updatePrayerPreview()
                    ClockUi.applyFont(presetRow)
                    ClockUi.applyFont(pChipsRow)
                    ClockUi.applyFont(dirRow)
                    ClockUi.applyFont(offsetStepRow)
                }

                // 1-Tap Islamic Quick Presets
                pCol.addView(ClockUi.label(this, getString(R.string.prayer_presets_label), p, 12f, bold = true, color = p.gold),
                    ClockUi.lp(bottom = ClockUi.dp(this, 6)))
                presetScroll.addView(presetRow)
                pCol.addView(presetScroll, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

                // Prayer selector
                pChipsScroll.addView(pChipsRow)
                pCol.addView(pChipsScroll, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

                // Before / At / After + 5-min step selector (-120..+120)
                pCol.addView(ClockUi.label(this, getString(R.string.prayer_offset_label), p, 12f, bold = true, color = p.emerald),
                    ClockUi.lp(bottom = ClockUi.dp(this, 6)))
                pCol.addView(dirRow, ClockUi.lp(bottom = ClockUi.dp(this, 8)))
                pCol.addView(offsetStepRow, ClockUi.lp(bottom = ClockUi.dp(this, 6)))
                pCol.addView(sliderHost, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

                // Live resolved time preview
                pCol.addView(previewTv, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, bottom = ClockUi.dp(this, 4)))

                rebuildSlider()
                rebuildAllPrayerControls()
                modeContainer.addView(pCol)
            }
            ClockUi.applyFont(modeRow)
            ClockUi.applyFont(modeContainer)
        }
        buildTimeOrPrayerSection()
        content.addView(modeRow, ClockUi.lp(bottom = ClockUi.dp(this, 12)))
        content.addView(modeContainer, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Label input
        val labelField = ClockUi.field(this, getString(R.string.alarm_label_hint), p).apply {
            setText(existing?.label.orEmpty())
        }
        content.addView(labelField, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Repeat day pills (Mon..Sun) + 1-tap quick presets
        content.addView(ClockUi.label(this, getString(R.string.alarm_repeat), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(bottom = ClockUi.dp(this, 6)))
        val dayDefs = listOf(
            AlarmItem.MON to R.string.alarm_day_mon,
            AlarmItem.TUE to R.string.alarm_day_tue,
            AlarmItem.WED to R.string.alarm_day_wed,
            AlarmItem.THU to R.string.alarm_day_thu,
            AlarmItem.FRI to R.string.alarm_day_fri,
            AlarmItem.SAT to R.string.alarm_day_sat,
            AlarmItem.SUN to R.string.alarm_day_sun,
        )
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val repeatPresetsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val repeatPresetsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        fun rebuildRepeatControls() {
            repeatPresetsRow.removeAllViews()
            val weekendMask = if (ClockPrefs.isArabic(this)) AlarmItem.FRI or AlarmItem.SAT else AlarmItem.SAT or AlarmItem.SUN
            val weekdayMask = if (ClockPrefs.isArabic(this)) AlarmItem.WEEKDAYS_SUN_THU else AlarmItem.WEEKDAYS_MON_FRI
            listOf(
                0 to R.string.alarm_once,
                AlarmItem.ALL_DAYS to R.string.alarm_daily,
                weekdayMask to R.string.alarm_weekdays,
                weekendMask to R.string.alarm_weekends,
            ).forEachIndexed { idx, (mask, res) ->
                repeatPresetsRow.addView(
                    ClockUi.chip(this, getString(res), p, selected = repeatDays == mask) {
                        repeatDays = mask
                        rebuildRepeatControls()
                    },
                    ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 6) else 0),
                )
            }
            dayRow.removeAllViews()
            dayDefs.forEachIndexed { idx, (bit, res) ->
                val active = (repeatDays and bit) != 0
                val pill = TextView(this).apply {
                    text = getString(res)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    setTypeface(ClockUi.font(this@MainActivity), Typeface.BOLD)
                    setTextColor(if (active) p.accentOn else p.ink)
                    background = ClockUi.oval(
                        if (active) p.accent else p.surfaceAlt,
                        ClockUi.dp(this@MainActivity, 1),
                        if (active) p.accent else p.ring,
                    )
                    setOnClickListener {
                        repeatDays = repeatDays xor bit
                        rebuildRepeatControls()
                    }
                }
                dayRow.addView(pill, LinearLayout.LayoutParams(ClockUi.dp(this, 38), ClockUi.dp(this, 38)).apply {
                    marginStart = if (idx > 0) ClockUi.dp(this@MainActivity, 6) else 0
                })
            }
            ClockUi.applyFont(repeatPresetsRow)
            ClockUi.applyFont(dayRow)
        }
        repeatPresetsScroll.addView(repeatPresetsRow)
        rebuildRepeatControls()
        content.addView(repeatPresetsScroll, ClockUi.lp(bottom = ClockUi.dp(this, 8)))
        content.addView(dayRow, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Snooze pills (5 / 10 / 15m)
        content.addView(ClockUi.label(this, getString(R.string.alarm_snooze_duration), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(bottom = ClockUi.dp(this, 6)))
        val snoozeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val snoozeChips = mutableMapOf<Int, LinearLayout>()
        fun rebuildSnoozeRow() {
            snoozeRow.removeAllViews()
            listOf(5, 10, 15).forEachIndexed { idx, mins ->
                val lbl = getString(R.string.minutes_label, NumeralFormatter.formatDigits(mins.toString(), arabic))
                val c = ClockUi.chip(this, lbl, p, selected = snoozeMin == mins) {
                    snoozeMin = mins
                    rebuildSnoozeRow()
                }
                snoozeChips[mins] = c
                snoozeRow.addView(c, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) ClockUi.dp(this, 8) else 0))
            }
        }
        rebuildSnoozeRow()
        content.addView(snoozeRow, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Snooze limit chips: Unlimited / No snooze / 1x / 2x / 3x
        content.addView(ClockUi.label(this, getString(R.string.alarm_snooze_limit_title), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(bottom = ClockUi.dp(this, 6)))
        val limitScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val limitRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun rebuildLimitRow() {
            limitRow.removeAllViews()
            listOf(
                0 to getString(R.string.alarm_snooze_unlimited),
                -1 to getString(R.string.alarm_snooze_none),
                1 to getString(R.string.alarm_snooze_times, NumeralFormatter.formatDigits("1", arabic)),
                2 to getString(R.string.alarm_snooze_times, NumeralFormatter.formatDigits("2", arabic)),
                3 to getString(R.string.alarm_snooze_times, NumeralFormatter.formatDigits("3", arabic)),
            ).forEachIndexed { idx, (valLimit, lbl) ->
                limitRow.addView(ClockUi.chip(this, lbl, p, selected = maxSnoozes == valLimit) {
                    maxSnoozes = valLimit
                    rebuildLimitRow()
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 6) else 0))
            }
            ClockUi.applyFont(limitRow)
        }
        rebuildLimitRow()
        limitScroll.addView(limitRow)
        content.addView(limitScroll, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Gentle fade-in custom slider
        val fadeHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fadeHeader.addView(ClockUi.label(this, getString(R.string.alarm_fade_in), p, 13.5f, bold = true), ClockUi.lp(0, WRAP_CONTENT, 1f))
        val fadeVal = ClockUi.label(this, getString(R.string.alarm_fade_sec, NumeralFormatter.formatDigits(fadeSec.toString(), arabic)), p, 13f, bold = true, color = p.emerald)
        fadeHeader.addView(fadeVal)
        content.addView(fadeHeader)
        content.addView(ClockUi.SahlSlider(this, p, 0, 120, fadeSec) { v ->
            fadeSec = v
            fadeVal.text = getString(R.string.alarm_fade_sec, NumeralFormatter.formatDigits(v.toString(), arabic))
        }, ClockUi.lp(top = ClockUi.dp(this, 4), bottom = ClockUi.dp(this, 10)))

        // Vibrate custom toggle
        val vibRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        vibRow.addView(ClockUi.label(this, getString(R.string.alarm_vibrate), p, 14.5f, bold = true), ClockUi.lp(0, WRAP_CONTENT, 1f))
        vibRow.addView(ClockUi.SahlToggle(this, p, vibrate) { vibrate = it })
        content.addView(vibRow, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        // Custom ringtone picker row
        fun ringtoneTitle(uriStr: String): String {
            if (uriStr.isBlank()) return getString(R.string.ringtone_default)
            return runCatching { RingtoneManager.getRingtone(this, Uri.parse(uriStr))?.getTitle(this) }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: getString(R.string.ringtone_default)
        }
        val ringHost = FrameLayout(this)
        fun rebuildRingRow() {
            ringHost.removeAllViews()
            ringHost.addView(ClockUi.sheetRow(this, p, getString(R.string.ringtone_title), R.drawable.ic_bell, ringtoneTitle(ringtoneUri)) {
                pendingRingtoneCallback = { picked ->
                    ringtoneUri = picked
                    rebuildRingRow()
                }
                val exUri = if (ringtoneUri.isNotBlank()) runCatching { Uri.parse(ringtoneUri) }.getOrNull() else null
                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.ringtone_pick_title))
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, exUri)
                }
                @Suppress("DEPRECATION")
                runCatching { startActivityForResult(intent, RC_ALARM_RINGTONE) }
            })
            ClockUi.applyFont(ringHost)
        }
        rebuildRingRow()
        content.addView(ringHost, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        // Smart Dismiss Challenge selector
        content.addView(ClockUi.label(this, getString(R.string.challenge_title), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(bottom = ClockUi.dp(this, 6)))
        val chScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val chRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chExtra = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun rebuildChallenge() {
            chRow.removeAllViews()
            listOf(
                AlarmItem.CHALLENGE_NONE to R.string.challenge_none,
                AlarmItem.CHALLENGE_MATH to R.string.challenge_math,
                AlarmItem.CHALLENGE_SHAKE to R.string.challenge_shake,
                AlarmItem.CHALLENGE_MEMORY to R.string.challenge_memory,
            ).forEachIndexed { idx, (type, res) ->
                chRow.addView(ClockUi.chip(this, getString(res), p, selected = challengeType == type) {
                    challengeType = type
                    rebuildChallenge()
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 6) else 0))
            }
            chExtra.removeAllViews()
            if (challengeType == AlarmItem.CHALLENGE_MATH) {
                val lvlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                lvlRow.addView(ClockUi.chip(this, getString(R.string.challenge_level_easy), p, selected = challengeLevel == AlarmItem.LEVEL_EASY) {
                    challengeLevel = AlarmItem.LEVEL_EASY; rebuildChallenge()
                }, ClockUi.lp(0, WRAP_CONTENT, 1f))
                lvlRow.addView(ClockUi.chip(this, getString(R.string.challenge_level_medium), p, selected = challengeLevel == AlarmItem.LEVEL_MEDIUM) {
                    challengeLevel = AlarmItem.LEVEL_MEDIUM; rebuildChallenge()
                }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 8)))
                chExtra.addView(lvlRow, ClockUi.lp(top = ClockUi.dp(this, 8)))

                chExtra.addView(ClockUi.label(this, getString(R.string.challenge_count_label), p, 12f, color = p.muted),
                    ClockUi.lp(top = ClockUi.dp(this, 8), bottom = ClockUi.dp(this, 4)))
                val cntRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                listOf(1, 2, 3).forEachIndexed { idx, c ->
                    cntRow.addView(ClockUi.chip(this, NumeralFormatter.formatDigits(c.toString(), arabic), p, selected = challengeCount == c) {
                        challengeCount = c; rebuildChallenge()
                    }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) ClockUi.dp(this, 8) else 0))
                }
                chExtra.addView(cntRow)
            } else if (challengeType == AlarmItem.CHALLENGE_MEMORY) {
                val lvlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                lvlRow.addView(ClockUi.chip(this, getString(R.string.challenge_memory_easy), p, selected = challengeLevel == AlarmItem.LEVEL_EASY) {
                    challengeLevel = AlarmItem.LEVEL_EASY; rebuildChallenge()
                }, ClockUi.lp(0, WRAP_CONTENT, 1f))
                lvlRow.addView(ClockUi.chip(this, getString(R.string.challenge_memory_medium), p, selected = challengeLevel == AlarmItem.LEVEL_MEDIUM) {
                    challengeLevel = AlarmItem.LEVEL_MEDIUM; rebuildChallenge()
                }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 8)))
                chExtra.addView(lvlRow, ClockUi.lp(top = ClockUi.dp(this, 8)))
            } else if (challengeType == AlarmItem.CHALLENGE_SHAKE) {
                val sHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                sHeader.addView(ClockUi.label(this, getString(R.string.challenge_shake_count_label), p, 13f), ClockUi.lp(0, WRAP_CONTENT, 1f))
                val sVal = ClockUi.label(this, NumeralFormatter.formatDigits(shakeTarget.toString(), arabic), p, 13f, bold = true, color = p.gold)
                sHeader.addView(sVal)
                chExtra.addView(sHeader, ClockUi.lp(top = ClockUi.dp(this, 8)))
                chExtra.addView(ClockUi.SahlSlider(this, p, DismissChallenge.SHAKE_MIN, DismissChallenge.SHAKE_MAX, shakeTarget) { v ->
                    shakeTarget = v
                    sVal.text = NumeralFormatter.formatDigits(v.toString(), arabic)
                }, ClockUi.lp(top = ClockUi.dp(this, 4)))
            }
            ClockUi.applyFont(chRow)
            ClockUi.applyFont(chExtra)
        }
        rebuildChallenge()
        chScroll.addView(chRow)
        content.addView(chScroll)
        content.addView(chExtra, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Utility row: Preview (3s) + Duplicate (when editing existing)
        val utilRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        utilRow.addView(ClockUi.pillButton(this, getString(R.string.alarm_preview), primary = false, p = p, iconRes = R.drawable.ic_bell) {
            startAlarmPreview(ringtoneUri, vibrate)
        }, ClockUi.lp(0, WRAP_CONTENT, 1f))
        lateinit var editorDialog: android.app.Dialog
        if (isEditingExisting && existing != null) {
            utilRow.addView(ClockUi.pillButton(this, getString(R.string.alarm_duplicate), primary = false, p = p, iconRes = R.drawable.ic_add) {
                val finalAnchor = if (usePrayer) PrayerAnchor.format(selectedPrayer, prayerOffset) else ""
                val copyItem = AlarmItem(
                    id = System.currentTimeMillis(),
                    hour = hour,
                    minute = minute,
                    repeatDays = repeatDays,
                    label = labelField.text.toString().trim(),
                    enabled = true,
                    vibrate = vibrate,
                    fadeInSeconds = fadeSec,
                    snoozeMinutes = snoozeMin,
                    prayerAnchor = finalAnchor,
                    snoozedUntilMs = 0L,
                    challengeType = challengeType,
                    challengeLevel = challengeLevel,
                    shakeTarget = DismissChallenge.clampShakeTarget(shakeTarget),
                    ringtoneUri = ringtoneUri,
                    maxSnoozes = maxSnoozes,
                    snoozeCount = 0,
                    skipUntilMs = 0L,
                    challengeCount = DismissChallenge.clampChallengeCount(challengeCount),
                )
                val list = ClockPrefs.loadAlarms(this@MainActivity) + copyItem
                ClockPrefs.saveAlarms(this@MainActivity, list)
                AlarmScheduler.scheduleAlarm(
                    this@MainActivity, copyItem,
                    fajrTodayMs = fajrInfo.todayMs,
                    fajrTomorrowMs = fajrInfo.tomorrowMs,
                    prayerTodayMap = fajrInfo.todayByPrayer,
                    prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
                )
                ClockWidgetProvider.updateAll(this@MainActivity)
                Toast.makeText(this@MainActivity, getString(R.string.alarm_duplicated), Toast.LENGTH_SHORT).show()
                editorDialog.dismiss()
                renderTab()
            }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 8)))
        }
        content.addView(utilRow, ClockUi.lp(bottom = ClockUi.dp(this, 6)))

        val actions = buildList {
            if (isEditingExisting && existing != null) {
                add(ClockUi.Action(getString(R.string.delete), danger = true) {
                    ClockUi.confirm(this@MainActivity, getString(R.string.alarm_delete_confirm_title),
                        getString(R.string.alarm_delete_confirm_msg), getString(R.string.delete), danger = true) {
                        val list = ClockPrefs.loadAlarms(this@MainActivity).filterNot { it.id == existing.id }
                        ClockPrefs.saveAlarms(this@MainActivity, list)
                        AlarmScheduler.cancelAlarm(this@MainActivity, existing.id)
                        ClockWidgetProvider.updateAll(this@MainActivity)
                        Toast.makeText(this@MainActivity, getString(R.string.alarm_deleted), Toast.LENGTH_SHORT).show()
                        renderTab()
                    }
                })
            } else {
                add(ClockUi.Action(getString(R.string.cancel)))
            }
            add(ClockUi.Action(getString(R.string.save), primary = true) {
                val finalAnchor = if (usePrayer) PrayerAnchor.format(selectedPrayer, prayerOffset) else ""
                val item = AlarmItem(
                    id = if (isEditingExisting && existing != null) existing.id else System.currentTimeMillis(),
                    hour = hour,
                    minute = minute,
                    repeatDays = repeatDays,
                    label = labelField.text.toString().trim(),
                    enabled = true,
                    vibrate = vibrate,
                    fadeInSeconds = fadeSec,
                    snoozeMinutes = snoozeMin,
                    prayerAnchor = finalAnchor,
                    snoozedUntilMs = 0L,
                    challengeType = challengeType,
                    challengeLevel = challengeLevel,
                    shakeTarget = DismissChallenge.clampShakeTarget(shakeTarget),
                    ringtoneUri = ringtoneUri,
                    maxSnoozes = maxSnoozes,
                    snoozeCount = 0,
                    skipUntilMs = 0L,
                    challengeCount = DismissChallenge.clampChallengeCount(challengeCount),
                )
                val list = ClockPrefs.loadAlarms(this@MainActivity).toMutableList()
                val idx = list.indexOfFirst { it.id == item.id }
                if (idx >= 0) list[idx] = item else list.add(item)
                ClockPrefs.saveAlarms(this@MainActivity, list)
                val trigger = AlarmScheduler.scheduleAlarm(
                    this@MainActivity, item,
                    fajrTodayMs = fajrInfo.todayMs,
                    fajrTomorrowMs = fajrInfo.tomorrowMs,
                    prayerTodayMap = fajrInfo.todayByPrayer,
                    prayerTomorrowMap = fajrInfo.tomorrowByPrayer,
                )
                ClockWidgetProvider.updateAll(this@MainActivity)
                if (trigger != null) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.alarm_saved_in, formatCountdown(trigger - System.currentTimeMillis(), arabic)),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                renderTab()
            })
        }

        editorDialog = ClockUi.bottomSheet(this, if (!isEditingExisting) getString(R.string.new_alarm) else getString(R.string.edit_alarm), content, actions)
        editorDialog.setOnDismissListener { stopAlarmPreview() }
    }

    // ------------------------------------------------------------------ TAB 2: WORLD CLOCK

    private fun buildWorldTab(): View {
        val p = ClockUi.palette(this)
        val isAr = ClockPrefs.isArabic(this)
        val cityIds = ClockPrefs.loadWorldCityIds(this)

        val scroll = ScrollView(this).apply {
            clipToPadding = false
            setPadding(0, 0, 0, ClockUi.dp(this@MainActivity, 88))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 6),
                ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 16))
        }

        // Local Hero Clock Card with AnalogClockView + large digital time
        val hero = ClockUi.card(this, p, padDp = 18).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val analog = ClockUi.AnalogClockView(this, p)
        localAnalogClock = analog
        hero.addView(analog, LinearLayout.LayoutParams(ClockUi.dp(this, 164), ClockUi.dp(this, 164)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        localDigitalTime = ClockUi.label(this, "", p, 44f, bold = true, color = p.ink)
        localDigitalPeriod = ClockUi.label(this, "", p, 16f, bold = true, color = p.emerald).apply {
            setPadding(ClockUi.dp(this@MainActivity, 6), 0, 0, ClockUi.dp(this@MainActivity, 8))
        }
        timeRow.addView(localDigitalTime)
        timeRow.addView(localDigitalPeriod)
        hero.addView(timeRow, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = ClockUi.dp(this, 10)))

        localDateText = ClockUi.label(this, "", p, 13.5f, color = p.muted).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        hero.addView(localDateText, ClockUi.lp(top = ClockUi.dp(this, 2)))

        val shiftTv = ClockUi.label(this, "", p, 11.5f, bold = true, color = p.gold).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            background = ClockUi.shape(p.surfaceAlt, ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 1), p.gold)
            setPadding(ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 3),
                ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 3))
            visibility = if (worldOffsetMinutes != 0) View.VISIBLE else View.GONE
        }
        localShiftBadge = shiftTv
        hero.addView(shiftTv, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = ClockUi.dp(this@MainActivity, 8)
        })
        col.addView(hero, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Interactive Time Converter Scrubber Card (-12h .. +12h in 30m steps)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val scrubberCard = ClockUi.card(this, p, padDp = 12)
        val scHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        scHeader.addView(ClockUi.label(this, getString(R.string.world_compare_title), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(0, WRAP_CONTENT, 1f))
        val scValTv = ClockUi.label(this, formatWorldOffset(worldOffsetMinutes, arabic), p, 12.5f, bold = true, color = if (worldOffsetMinutes != 0) p.gold else p.muted)
        scHeader.addView(scValTv)
        val resetChip = ClockUi.chip(this, getString(R.string.world_now), p, selected = false) {
            worldOffsetMinutes = 0
            renderTab()
        }.apply {
            visibility = if (worldOffsetMinutes != 0) View.VISIBLE else View.GONE
        }
        scHeader.addView(resetChip, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))
        scrubberCard.addView(scHeader)

        scrubberCard.addView(ClockUi.SahlSlider(this, p, -24, 24, worldOffsetMinutes / 30) { step ->
            worldOffsetMinutes = step * 30
            scValTv.text = formatWorldOffset(worldOffsetMinutes, arabic)
            scValTv.setTextColor(if (worldOffsetMinutes != 0) p.gold else p.muted)
            resetChip.visibility = if (worldOffsetMinutes != 0) View.VISIBLE else View.GONE
            tickWorldClock()
        }, ClockUi.lp(top = ClockUi.dp(this, 4)))
        col.addView(scrubberCard, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        // World Cities List
        if (cityIds.isEmpty()) {
            col.addView(ClockUi.card(this, p, padDp = 18).apply {
                addView(ClockUi.label(this@MainActivity, getString(R.string.world_empty_cities), p, 14f, color = p.muted).apply {
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                })
            })
        } else {
            val previewMs = System.currentTimeMillis() + worldOffsetMinutes * 60_000L
            cityIds.mapNotNull { WorldCities.findById(it) }.forEach { city ->
                val card = ClockUi.card(this, p, padDp = 14)
                card.isClickable = true
                card.isFocusable = true
                card.background = ClockUi.ripple(card.background, p.emerald, ClockUi.dp(this, 20))
                card.setOnClickListener { openCityDetailSheet(city) }
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

                val zoned = Instant.ofEpochMilli(previewMs).atZone(ZoneId.of(city.zoneId))
                val isDay = WorldCities.isDaytime(zoned)
                val dayIcon = ClockUi.icon(this, if (isDay) R.drawable.ic_sun else R.drawable.ic_moon, if (isDay) p.gold else p.muted, 20).apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@MainActivity, 12)
                }
                row.addView(dayIcon)

                val nameCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val titleLine = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                titleLine.addView(ClockUi.label(this, city.displayName(isAr), p, 16f, bold = true))
                val bizDot = View(this).apply {
                    background = ClockUi.oval(p.fastest)
                    visibility = if (WorldCities.isBusinessHours(zoned)) View.VISIBLE else View.GONE
                }
                titleLine.addView(bizDot, LinearLayout.LayoutParams(ClockUi.dp(this, 7), ClockUi.dp(this, 7)).apply {
                    marginStart = ClockUi.dp(this@MainActivity, 6)
                })
                nameCol.addView(titleLine)
                val offsetTv = ClockUi.label(this, "", p, 12f, color = p.muted)
                nameCol.addView(offsetTv)
                row.addView(nameCol, ClockUi.lp(0, WRAP_CONTENT, 1f))

                val timeTv = ClockUi.label(this, "", p, 22f, bold = true, color = p.ink)
                row.addView(timeTv)

                row.addView(ClockUi.iconButton(this, R.drawable.ic_close, getString(R.string.world_remove_city), p, p.muted) {
                    val updated = ClockPrefs.loadWorldCityIds(this).filterNot { it == city.id }
                    ClockPrefs.saveWorldCityIds(this, updated)
                    renderTab()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 36), ClockUi.dp(this@MainActivity, 36)).apply {
                        marginStart = ClockUi.dp(this@MainActivity, 4)
                    }
                })

                card.addView(row)
                col.addView(card, ClockUi.lp(bottom = ClockUi.dp(this, 8)))
                cityTimeViews.add(CityRowRef(city, timeTv, offsetTv, dayIcon, bizDot))
            }
        }

        scroll.addView(col)
        return scroll
    }

    private fun formatWorldOffset(offsetMin: Int, arabic: Boolean): String {
        if (offsetMin == 0) return getString(R.string.world_now)
        val sign = if (offsetMin > 0) "+" else "−"
        val absM = kotlin.math.abs(offsetMin)
        val h = absM / 60
        val m = absM % 60
        val raw = if (m == 0) "${sign}${h}h" else "${sign}${h}h ${m}m"
        return NumeralFormatter.formatDigits(raw, arabic)
    }

    private fun tickWorldClock() {
        val p = ClockUi.palette(this)
        val nowMs = System.currentTimeMillis()
        val previewMs = nowMs + worldOffsetMinutes * 60_000L
        val arabic = ClockPrefs.useArabicNumerals(this)
        val isAr = ClockPrefs.isArabic(this)
        val is24 = ClockPrefs.is24h(this)
        val localZone = ZoneId.systemDefault()
        val localZoned = Instant.ofEpochMilli(previewMs).atZone(localZone)

        localAnalogClock?.let {
            it.zoneId = TimeZone.getDefault()
            it.invalidate()
        }
        val (lt, lap) = NumeralFormatter.formatClock(localZoned.hour, localZoned.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        localDigitalTime?.text = lt
        localDigitalPeriod?.text = lap
        localDigitalPeriod?.visibility = if (lap.isEmpty()) View.GONE else View.VISIBLE

        val fmt = DateTimeFormatter.ofPattern("EEEE, d MMMM", if (isAr) Locale("ar") else Locale.ENGLISH)
        localDateText?.text = "${getString(R.string.world_local_label)} · ${NumeralFormatter.formatDigits(localZoned.format(fmt), arabic)}"
        localShiftBadge?.apply {
            visibility = if (worldOffsetMinutes != 0) View.VISIBLE else View.GONE
            text = getString(R.string.world_preview_shift, formatWorldOffset(worldOffsetMinutes, arabic))
        }

        cityTimeViews.forEach { ref ->
            val z = Instant.ofEpochMilli(previewMs).atZone(ZoneId.of(ref.city.zoneId))
            val (ct, cap) = NumeralFormatter.formatClock(z.hour, z.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
            ref.timeTv.text = if (cap.isNotEmpty()) "$ct $cap" else ct

            val isDay = WorldCities.isDaytime(z)
            ref.dayIcon.setImageResource(if (isDay) R.drawable.ic_sun else R.drawable.ic_moon)
            ref.dayIcon.imageTintList = android.content.res.ColorStateList.valueOf(if (isDay) p.gold else p.muted)
            ref.bizDot.visibility = if (WorldCities.isBusinessHours(z)) View.VISIBLE else View.GONE

            val delta = WorldCities.offsetDeltaMinutes(ref.city.zoneId, localZone, previewMs)
            val deltaStr = when {
                delta == 0 -> getString(R.string.same_time)
                delta > 0 -> getString(R.string.hours_ahead, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
                else -> getString(R.string.hours_behind, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
            }
            val dayDelta = WorldCities.dayDeltaLabel(z, localZoned)
            val dayStr = when (dayDelta) {
                -1 -> getString(R.string.world_yesterday)
                1 -> getString(R.string.world_tomorrow)
                else -> getString(R.string.world_today)
            }
            ref.offsetTv.text = "${ref.city.displayCountry(isAr)} · $dayStr · $deltaStr"
        }
    }

    private fun openCityDetailSheet(city: WorldCity) {
        val p = ClockUi.palette(this)
        val isAr = ClockPrefs.isArabic(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val is24 = ClockPrefs.is24h(this)
        val nowMs = System.currentTimeMillis()
        val previewMs = nowMs + worldOffsetMinutes * 60_000L
        val localZone = ZoneId.systemDefault()
        val cityZone = ZoneId.of(city.zoneId)
        val cityZoned = Instant.ofEpochMilli(previewMs).atZone(cityZone)
        val localZoned = Instant.ofEpochMilli(previewMs).atZone(localZone)

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val (ct, cap) = NumeralFormatter.formatClock(cityZoned.hour, cityZoned.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        content.addView(ClockUi.label(this, if (cap.isNotEmpty()) "$ct $cap" else ct, p, 42f, bold = true, color = p.ink).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
        })
        val fmt = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", if (isAr) Locale("ar") else Locale.ENGLISH)
        content.addView(ClockUi.label(this, NumeralFormatter.formatDigits(cityZoned.format(fmt), arabic), p, 13.5f, color = p.muted).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, ClockUi.lp(top = ClockUi.dp(this, 2), bottom = ClockUi.dp(this, 12)))

        val utcSec = cityZone.rules.getOffset(Instant.ofEpochMilli(previewMs)).totalSeconds
        val utcH = utcSec / 3600
        val utcM = kotlin.math.abs((utcSec % 3600) / 60)
        val utcRaw = when {
            utcSec == 0 -> ""
            utcM == 0 -> (if (utcH > 0) "+$utcH" else "$utcH")
            else -> (if (utcSec > 0) "+" else "-") + "${kotlin.math.abs(utcH)}:${NumeralFormatter.pad2(utcM)}"
        }
        val utcStr = getString(R.string.world_utc_offset, NumeralFormatter.formatDigits(utcRaw, arabic))
        val delta = WorldCities.offsetDeltaMinutes(city.zoneId, localZone, previewMs)
        val deltaStr = when {
            delta == 0 -> getString(R.string.same_time)
            delta > 0 -> getString(R.string.hours_ahead, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
            else -> getString(R.string.hours_behind, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
        }
        val statusStr = buildString {
            append(if (WorldCities.isDaytime(cityZoned)) getString(R.string.day_label) else getString(R.string.night_label))
            append(" · ")
            append(if (WorldCities.isBusinessHours(cityZoned)) getString(R.string.world_business_hours) else getString(R.string.world_off_hours))
        }

        val infoCard = ClockUi.card(this, p, padDp = 12)
        infoCard.addView(ClockUi.label(this, "${city.displayCountry(isAr)} · $utcStr", p, 14f, bold = true))
        infoCard.addView(ClockUi.label(this, "$deltaStr · $statusStr", p, 13f, color = p.muted), ClockUi.lp(top = ClockUi.dp(this, 4)))
        content.addView(infoCard, ClockUi.lp(bottom = ClockUi.dp(this, 12)))

        content.addView(ClockUi.sheetRow(this, p, getString(R.string.world_move_to_top), R.drawable.ic_check) {
            val reordered = listOf(city.id) + ClockPrefs.loadWorldCityIds(this).filterNot { it == city.id }
            ClockPrefs.saveWorldCityIds(this, reordered)
            renderTab()
        })
        content.addView(ClockUi.sheetRow(this, p, getString(R.string.world_set_alarm_city), R.drawable.ic_tab_alarm) {
            // Convert current city time (next 9:00 AM if off hours, else current preview time) to local time.
            val targetCityHour = cityZoned.hour
            val targetCityMin = cityZoned.minute
            val cityInLocal = cityZoned.withZoneSameInstant(localZone)
            val draft = AlarmItem(
                id = System.currentTimeMillis(),
                hour = cityInLocal.hour,
                minute = cityInLocal.minute,
                label = "${city.displayName(isAr)} (${NumeralFormatter.formatDigits("${NumeralFormatter.pad2(targetCityHour)}:${NumeralFormatter.pad2(targetCityMin)}", arabic)})",
            )
            currentTab = TAB_ALARMS
            renderNav()
            renderTab()
            openAlarmEditor(draft, isNewDraft = true)
        })

        ClockUi.bottomSheet(this, city.displayName(isAr), content, actions = listOf(
            ClockUi.Action(getString(R.string.close), primary = true),
        ))
    }

    private fun openAddCitySheet() {
        val p = ClockUi.palette(this)
        val isAr = ClockPrefs.isArabic(this)
        val existing = ClockPrefs.loadWorldCityIds(this).toSet()

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val searchField = ClockUi.field(this, getString(R.string.search_hint), p)
        content.addView(searchField, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listCol)

        lateinit var sheet: android.app.Dialog
        fun populate(q: String) {
            listCol.removeAllViews()
            val matches = WorldCities.search(q).filterNot { it.id in existing }
            if (matches.isEmpty()) {
                listCol.addView(ClockUi.label(this, getString(R.string.world_no_matches), p, 14f, color = p.muted).apply {
                    setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 14), ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 14))
                })
                return
            }
            val localZone = ZoneId.systemDefault()
            val nowMs = System.currentTimeMillis()
            val arabic = ClockPrefs.useArabicNumerals(this)
            matches.take(30).forEach { city ->
                val delta = WorldCities.offsetDeltaMinutes(city.zoneId, localZone, nowMs)
                val off = when {
                    delta == 0 -> getString(R.string.same_time)
                    delta > 0 -> getString(R.string.hours_ahead, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
                    else -> getString(R.string.hours_behind, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
                }
                listCol.addView(ClockUi.sheetRow(this, p, "${city.displayName(isAr)} · ${city.displayCountry(isAr)}", R.drawable.ic_tab_world, off) {
                    val updated = ClockPrefs.loadWorldCityIds(this) + city.id
                    ClockPrefs.saveWorldCityIds(this, updated)
                    sheet.dismiss()
                    Toast.makeText(this, getString(R.string.world_city_added, city.displayName(isAr)), Toast.LENGTH_SHORT).show()
                    renderTab()
                })
            }
            ClockUi.applyFont(listCol)
        }

        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populate(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        populate("")
        sheet = ClockUi.bottomSheet(this, getString(R.string.world_add_city), content)
    }

    // ------------------------------------------------------------------ TAB 3: TIMER

    private fun buildTimerTab(): View {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val timers = ClockPrefs.loadTimers(this)
        val nowMs = System.currentTimeMillis()

        val scroll = ScrollView(this).apply {
            clipToPadding = false
            setPadding(0, 0, 0, ClockUi.dp(this@MainActivity, 88))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 6),
                ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 16))
        }

        // Segmented mode toggle: Timers | Focus (Pomodoro)
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeRow.addView(ClockUi.chip(this, getString(R.string.timer_mode_timers), p, selected = !timerFocusMode, iconRes = R.drawable.ic_tab_timer) {
            if (timerFocusMode) { timerFocusMode = false; renderTab() }
        }, ClockUi.lp(0, WRAP_CONTENT, 1f))
        modeRow.addView(ClockUi.chip(this, getString(R.string.timer_mode_focus), p, selected = timerFocusMode, iconRes = R.drawable.ic_moon) {
            if (!timerFocusMode) { timerFocusMode = true; renderTab() }
        }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 8)))
        col.addView(modeRow, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        if (timerFocusMode) {
            col.addView(buildPomodoroSection(p, arabic, nowMs))
            scroll.addView(col)
            return scroll
        }

        // Saved Favorite Timers Strip (1-tap start, long-press to delete, + Save new)
        val favs = ClockPrefs.loadFavoriteTimers(this)
        col.addView(ClockUi.label(this, getString(R.string.timer_favorites), p, 12.5f, bold = true, color = p.gold),
            ClockUi.lp(bottom = ClockUi.dp(this, 8)))
        val favScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val favRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        favs.forEachIndexed { idx, fav ->
            val durSec = (fav.durationMs / 1_000L).coerceAtLeast(1L)
            val durLabel = if (durSec % 60L == 0L) {
                getString(R.string.timer_preset_fmt, NumeralFormatter.formatDigits((durSec / 60L).toString(), arabic))
            } else {
                NumeralFormatter.formatDuration(fav.durationMs, arabic)
            }
            val label = "${fav.name} · $durLabel"
            val chipView = ClockUi.chip(this, label, p, selected = true, iconRes = R.drawable.ic_play) {
                addTimer(label = fav.name, durationMs = fav.durationMs)
            }
            chipView.setOnLongClickListener {
                ClockUi.confirm(
                    this,
                    getString(R.string.timer_fav_delete_title),
                    getString(R.string.timer_fav_delete_msg, fav.name),
                    getString(R.string.delete),
                    danger = true,
                ) {
                    val updated = FavoriteTimers.remove(ClockPrefs.loadFavoriteTimers(this), fav.id)
                    ClockPrefs.saveFavoriteTimers(this, updated)
                    renderTab()
                }
                true
            }
            favRow.addView(chipView, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 8) else 0))
        }
        favRow.addView(
            ClockUi.chip(this, getString(R.string.timer_fav_add), p, selected = false, iconRes = R.drawable.ic_add) {
                openAddFavoriteTimerSheet()
            },
            ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (favs.isNotEmpty()) ClockUi.dp(this, 8) else 0),
        )
        favScroll.addView(favRow)
        col.addView(favScroll, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Quick Presets Strip (1m, 5m, 10m, 15m, 30m)
        col.addView(ClockUi.label(this, getString(R.string.timer_presets), p, 12.5f, bold = true, color = p.emerald),
            ClockUi.lp(bottom = ClockUi.dp(this, 8)))
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        TimerEngine.PRESET_MINUTES.forEachIndexed { idx, mins ->
            val lbl = getString(R.string.timer_preset_fmt, NumeralFormatter.formatDigits(mins.toString(), arabic))
            presetRow.addView(
                ClockUi.chip(this, lbl, p, selected = false, iconRes = R.drawable.ic_tab_timer) {
                    addTimer(label = lbl, durationMs = mins * 60_000L)
                },
                ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 8) else 0),
            )
        }
        presetScroll.addView(presetRow)
        col.addView(presetScroll, ClockUi.lp(bottom = ClockUi.dp(this, 16)))

        if (timers.isEmpty()) {
            val emptyCard = ClockUi.card(this, p, padDp = 24).apply { gravity = Gravity.CENTER_HORIZONTAL }
            emptyCard.addView(ClockUi.icon(this, R.drawable.ic_tab_timer, p.emerald, 36))
            emptyCard.addView(ClockUi.label(this, getString(R.string.timer_empty_title), p, 18f, bold = true).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
            }, ClockUi.lp(top = ClockUi.dp(this, 10)))
            emptyCard.addView(ClockUi.label(this, getString(R.string.timer_empty_sub), p, 13.5f, color = p.muted).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
            }, ClockUi.lp(top = ClockUi.dp(this, 4)))
            col.addView(emptyCard)
        } else {
            // Featured Circular Ring for primary timer
            val featured = timers.firstOrNull { it.running } ?: timers.first()
            val ringBox = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 210), ClockUi.dp(this@MainActivity, 210)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = ClockUi.dp(this@MainActivity, 14)
                }
            }
            val ring = ClockUi.RingProgressView(this, p).apply { strokeDp = 8f }
            timerFeaturedRing = ring
            ringBox.addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

            val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            inner.addView(ClockUi.label(this, featured.label.ifBlank { getString(R.string.timer_default_label) }, p, 13f, bold = true, color = p.emerald).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
            })
            val fTime = ClockUi.label(this, NumeralFormatter.formatDuration(TimerEngine.remainingAt(featured, nowMs), arabic), p, 36f, bold = true).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
            }
            timerFeaturedTime = fTime
            inner.addView(fTime, ClockUi.lp(top = ClockUi.dp(this, 2)))
            ringBox.addView(inner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
            col.addView(ringBox)

            // Multiple concurrent timer cards
            timers.forEach { t ->
                val card = ClockUi.card(this, p, padDp = 14)
                val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val meta = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                meta.addView(ClockUi.label(this, t.label.ifBlank { getString(R.string.timer_default_label) }, p, 14f, bold = true))
                val statusTv = ClockUi.label(
                    this,
                    when {
                        t.finished -> getString(R.string.timer_finished)
                        t.running -> getString(R.string.timer_running)
                        else -> getString(R.string.timer_paused)
                    },
                    p, 12f, color = if (t.finished || t.running) p.emerald else p.muted,
                )
                meta.addView(statusTv)
                topRow.addView(meta, ClockUi.lp(0, WRAP_CONTENT, 1f))

                val overtimeMs = TimerEngine.overtimeAt(t, nowMs)
                val displayTime = if (t.finished && overtimeMs > 0L) "+${NumeralFormatter.formatDuration(overtimeMs, arabic)}"
                else NumeralFormatter.formatDuration(TimerEngine.remainingAt(t, nowMs), arabic)
                val timeTv = ClockUi.label(this, displayTime, p, 24f, bold = true, color = if (t.finished) p.gold else p.ink)
                topRow.addView(timeTv)
                card.addView(topRow)

                val pBar = ClockUi.LinearProgressView(this, p).apply {
                    fraction = if (t.finished) 1f else TimerEngine.progressAt(t, nowMs)
                    activeColor = if (t.finished) p.gold else p.emerald
                }
                card.addView(pBar, ClockUi.lp(MATCH_PARENT, ClockUi.dp(this, 6), top = ClockUi.dp(this, 10)))

                val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val playPauseLabel = if (t.running) getString(R.string.timer_pause) else if (t.finished) getString(R.string.timer_dismiss) else getString(R.string.timer_resume)
                val playPauseIcon = if (t.running) R.drawable.ic_pause else if (t.finished) R.drawable.ic_check else R.drawable.ic_play
                btnRow.addView(ClockUi.pillButton(this, playPauseLabel, primary = true, p = p, iconRes = playPauseIcon) {
                    if (t.running) mutateTimer(t.id) { TimerEngine.pause(it, System.currentTimeMillis()) }
                    else if (t.finished) {
                        TimerService.dismissAlert(this, t.id)
                        mutateTimer(t.id) { TimerEngine.reset(it) }
                    } else mutateTimer(t.id) { TimerEngine.start(it, System.currentTimeMillis()) }
                }, ClockUi.lp(0, WRAP_CONTENT, 1f))

                btnRow.addView(ClockUi.pillButton(this, getString(R.string.timer_plus_one), primary = false, p = p) {
                    if (t.finished) TimerService.dismissAlert(this, t.id)
                    mutateTimer(t.id) {
                        val b = TimerEngine.addMinute(it, System.currentTimeMillis())
                        if (it.finished) TimerEngine.start(b, System.currentTimeMillis()) else b
                    }
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))

                if (t.finished) {
                    btnRow.addView(ClockUi.pillButton(this, getString(R.string.timer_plus_five), primary = false, p = p) {
                        TimerService.dismissAlert(this, t.id)
                        val now5 = System.currentTimeMillis()
                        mutateTimer(t.id) {
                            TimerEngine.create(id = it.id, label = it.label, durationMs = 5 * 60_000L, nowMs = now5, autoStart = true)
                        }
                    }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))
                }

                btnRow.addView(ClockUi.iconButton(this, R.drawable.ic_reset, getString(R.string.timer_reset), p, p.muted) {
                    if (t.finished) TimerService.dismissAlert(this, t.id)
                    mutateTimer(t.id) { TimerEngine.reset(it) }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 44), ClockUi.dp(this@MainActivity, 44)).apply {
                        marginStart = ClockUi.dp(this@MainActivity, 4)
                    }
                })

                btnRow.addView(ClockUi.iconButton(this, R.drawable.ic_delete, getString(R.string.delete), p, p.red) {
                    if (t.finished) TimerService.dismissAlert(this, t.id)
                    removeTimer(t.id)
                })
                card.addView(btnRow, ClockUi.lp(top = ClockUi.dp(this, 10)))
                col.addView(card, ClockUi.lp(bottom = ClockUi.dp(this, 10)))
                timerRowRefs.add(TimerRowRef(t.id, timeTv, statusTv, pBar))
            }
        }

        scroll.addView(col)
        return scroll
    }

    private fun buildPomodoroSection(p: ClockUi.Palette, arabic: Boolean, nowMs: Long): View {
        val state = ClockPrefs.loadPomodoro(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Preset chips: 25/5, 50/10, 15/3
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            Triple(25, 5, 15),
            Triple(50, 10, 20),
            Triple(15, 3, 10),
        ).forEachIndexed { idx, (f, s, l) ->
            val lbl = getString(
                R.string.pomo_preset_fmt,
                NumeralFormatter.formatDigits(f.toString(), arabic),
                NumeralFormatter.formatDigits(s.toString(), arabic),
            )
            val selected = state.focusMinutes == f && state.shortBreakMinutes == s
            presetRow.addView(ClockUi.chip(this, lbl, p, selected = selected) {
                val updated = PomodoroEngine.applyPreset(ClockPrefs.loadPomodoro(this), f, s, l)
                ClockPrefs.savePomodoro(this, updated)
                AlarmScheduler.cancelPomodoro(this)
                renderTab()
            }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) ClockUi.dp(this, 8) else 0))
        }
        col.addView(presetRow, ClockUi.lp(bottom = ClockUi.dp(this, 16)))

        // Large circular ring card
        val isFocus = state.phase == PomodoroPhase.FOCUS
        val accent = if (isFocus) p.emerald else p.gold
        val phaseLabel = when (state.phase) {
            PomodoroPhase.FOCUS -> getString(R.string.pomo_focus)
            PomodoroPhase.SHORT_BREAK -> getString(R.string.pomo_short_break)
            PomodoroPhase.LONG_BREAK -> getString(R.string.pomo_long_break)
        }

        val ringBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 232), ClockUi.dp(this@MainActivity, 232)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = ClockUi.dp(this@MainActivity, 14)
            }
        }
        val ring = ClockUi.RingProgressView(this, p).apply {
            strokeDp = 9f
            activeColor = accent
            fraction = PomodoroEngine.progressAt(state, nowMs)
        }
        pomoRing = ring
        ringBox.addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        inner.addView(ClockUi.label(this, phaseLabel, p, 14f, bold = true, color = accent).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
        })
        val tTv = ClockUi.label(this, NumeralFormatter.formatDuration(PomodoroEngine.remainingAt(state, nowMs), arabic), p, 40f, bold = true).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        pomoTimeTv = tTv
        inner.addView(tTv, ClockUi.lp(top = ClockUi.dp(this, 2)))
        inner.addView(ClockUi.label(
            this,
            getString(
                R.string.pomo_round_label,
                NumeralFormatter.formatDigits(state.currentRound.toString(), arabic),
                NumeralFormatter.formatDigits(state.roundsPerCycle.toString(), arabic),
            ),
            p, 12f, color = p.muted,
        ).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }, ClockUi.lp(top = ClockUi.dp(this, 4)))
        ringBox.addView(inner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        col.addView(ringBox)

        // Round dots
        val dotsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (i in 1..state.roundsPerCycle) {
            val active = i <= state.currentRound
            val dot = View(this).apply {
                background = ClockUi.oval(
                    if (active) accent else p.ring,
                    if (active && i == state.currentRound) ClockUi.dp(this@MainActivity, 2) else 0,
                    if (active && i == state.currentRound) p.gold else Color.TRANSPARENT,
                )
            }
            dotsRow.addView(dot, LinearLayout.LayoutParams(ClockUi.dp(this, 10), ClockUi.dp(this, 10)).apply {
                marginStart = if (i > 1) ClockUi.dp(this@MainActivity, 10) else 0
            })
        }
        col.addView(dotsRow, ClockUi.lp(bottom = ClockUi.dp(this, 18)))

        // Controls: Reset / Start-Pause / Skip
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(ClockUi.pillButton(this, getString(R.string.timer_reset), primary = false, p = p, iconRes = R.drawable.ic_reset) {
            ClockUi.tickHaptic(btnRow)
            val updated = PomodoroEngine.resetPhase(ClockPrefs.loadPomodoro(this))
            ClockPrefs.savePomodoro(this, updated)
            AlarmScheduler.cancelPomodoro(this)
            renderTab()
        }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT))

        btnRow.addView(ClockUi.pillButton(
            this,
            if (state.running) getString(R.string.timer_pause) else getString(R.string.timer_start),
            primary = true, p = p,
            iconRes = if (state.running) R.drawable.ic_pause else R.drawable.ic_play,
        ) {
            ClockUi.tickHaptic(btnRow)
            val now = System.currentTimeMillis()
            val cur = ClockPrefs.loadPomodoro(this)
            val updated = if (cur.running) PomodoroEngine.pause(cur, now) else PomodoroEngine.start(cur, now)
            ClockPrefs.savePomodoro(this, updated)
            if (updated.running) AlarmScheduler.schedulePomodoro(this, updated)
            else AlarmScheduler.cancelPomodoro(this)
            renderTab()
        }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 8), end = ClockUi.dp(this, 8)))

        btnRow.addView(ClockUi.pillButton(this, getString(R.string.pomo_skip), primary = false, p = p) {
            ClockUi.tickHaptic(btnRow)
            val updated = PomodoroEngine.advancePhase(ClockPrefs.loadPomodoro(this), System.currentTimeMillis(), autoStart = false, creditFocus = false)
            ClockPrefs.savePomodoro(this, updated)
            AlarmScheduler.cancelPomodoro(this)
            renderTab()
        }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT))
        col.addView(btnRow, ClockUi.lp(bottom = ClockUi.dp(this, 16)))

        // Stats badge card
        val statsCard = ClockUi.card(this, p, padDp = 14)
        statsCard.addView(ClockUi.label(
            this,
            getString(
                R.string.pomo_stats,
                NumeralFormatter.formatDigits(state.completedFocusSessions.toString(), arabic),
                NumeralFormatter.formatDigits(state.totalFocusMinutes.toString(), arabic),
            ),
            p, 13.5f, bold = true, color = p.gold,
        ).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER })
        col.addView(statsCard)

        return col
    }

    private fun tickPomodoro() {
        val state = ClockPrefs.loadPomodoro(this)
        val nowMs = System.currentTimeMillis()
        if (PomodoroEngine.isPhaseFinishedAt(state, nowMs)) {
            val next = PomodoroEngine.advancePhase(state, nowMs, autoStart = false, creditFocus = true)
            ClockPrefs.savePomodoro(this, next)
            AlarmScheduler.cancelPomodoro(this)
            renderTab()
            return
        }
        val arabic = ClockPrefs.useArabicNumerals(this)
        pomoRing?.fraction = PomodoroEngine.progressAt(state, nowMs)
        pomoTimeTv?.text = NumeralFormatter.formatDuration(PomodoroEngine.remainingAt(state, nowMs), arabic)
    }

    private fun tickTimers() {
        val p = ClockUi.palette(this)
        val timers = ClockPrefs.loadTimers(this)
        if (timers.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        val arabic = ClockPrefs.useArabicNumerals(this)
        val featured = timers.firstOrNull { it.running } ?: timers.first()
        timerFeaturedRing?.fraction = TimerEngine.progressAt(featured, nowMs)
        timerFeaturedTime?.text = NumeralFormatter.formatDuration(TimerEngine.remainingAt(featured, nowMs), arabic)

        var anyJustFinished = false
        timerRowRefs.forEach { ref ->
            val t = timers.firstOrNull { it.id == ref.id } ?: return@forEach
            if (t.running && TimerEngine.isFinishedAt(t, nowMs)) anyJustFinished = true
            val overtimeMs = TimerEngine.overtimeAt(t, nowMs)
            ref.timeTv.text = if (t.finished && overtimeMs > 0L) "+${NumeralFormatter.formatDuration(overtimeMs, arabic)}"
            else NumeralFormatter.formatDuration(TimerEngine.remainingAt(t, nowMs), arabic)
            ref.statusTv.text = when {
                t.finished -> getString(R.string.timer_finished)
                t.running -> getString(R.string.timer_running)
                else -> getString(R.string.timer_paused)
            }
            ref.progressBar.fraction = if (t.finished) 1f else TimerEngine.progressAt(t, nowMs)
            ref.progressBar.activeColor = if (t.finished) p.gold else p.emerald
        }
        if (anyJustFinished) {
            val updated = timers.map { if (it.running && TimerEngine.isFinishedAt(it, nowMs)) TimerEngine.markFinished(it, nowMs) else it }
            ClockPrefs.saveTimers(this, updated)
            renderTab()
        }
    }

    private fun addTimer(label: String, durationMs: Long) {
        val nowMs = System.currentTimeMillis()
        val item = TimerEngine.create(id = nowMs, label = label, durationMs = durationMs, nowMs = nowMs, autoStart = true)
        val list = listOf(item) + ClockPrefs.loadTimers(this)
        ClockPrefs.saveTimers(this, list)
        AlarmScheduler.scheduleTimer(this, item)
        TimerService.sync(this)
        renderTab()
    }

    private fun mutateTimer(id: Long, transform: (TimerItem) -> TimerItem) {
        val list = ClockPrefs.loadTimers(this).map { t ->
            if (t.id == id) {
                val next = transform(t)
                if (next.running && !next.finished) AlarmScheduler.scheduleTimer(this, next)
                else AlarmScheduler.cancelTimer(this, next.id)
                next
            } else t
        }
        ClockPrefs.saveTimers(this, list)
        TimerService.sync(this)
        renderTab()
    }

    private fun removeTimer(id: Long) {
        AlarmScheduler.cancelTimer(this, id)
        val list = ClockPrefs.loadTimers(this).filterNot { it.id == id }
        ClockPrefs.saveTimers(this, list)
        TimerService.sync(this)
        renderTab()
    }

    private fun openCustomTimerSheet() {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val digits = StringBuilder("0500") // Default 00h 05m 00s
        var saveToFav = false

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val displayTv = TextView(this).apply {
            textSize = 32f
            setTypeface(ClockUi.font(this@MainActivity), Typeface.BOLD)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setTextColor(p.emerald)
            background = ClockUi.shape(p.surfaceAlt, ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 1), p.ring)
            setPadding(ClockUi.dp(this@MainActivity, 12), ClockUi.dp(this@MainActivity, 12),
                ClockUi.dp(this@MainActivity, 12), ClockUi.dp(this@MainActivity, 12))
        }
        fun parseDigitsHms(): Triple<Int, Int, Int> {
            val padded = digits.toString().padStart(6, '0').takeLast(6)
            val h = padded.substring(0, 2).toIntOrNull() ?: 0
            val m = padded.substring(2, 4).toIntOrNull() ?: 0
            val s = padded.substring(4, 6).toIntOrNull() ?: 0
            return Triple(h, m, s)
        }
        fun refreshDisplay() {
            val (h, m, s) = parseDigitsHms()
            val formatted = "${NumeralFormatter.pad2(h)}h ${NumeralFormatter.pad2(m)}m ${NumeralFormatter.pad2(s)}s"
            displayTv.text = NumeralFormatter.formatDigits(formatted, arabic)
        }
        refreshDisplay()
        content.addView(displayTv, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, bottom = ClockUi.dp(this, 12)))

        // Numpad 0..9, 00, backspace
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("00", "0", "⌫"),
        )
        rows.forEachIndexed { rIdx, keys ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            keys.forEachIndexed { cIdx, key ->
                val txt = if (key == "⌫") key else NumeralFormatter.formatDigits(key, arabic)
                val btn = TextView(this).apply {
                    text = txt
                    textSize = 20f
                    setTypeface(ClockUi.font(this@MainActivity), Typeface.BOLD)
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    setTextColor(p.ink)
                    background = ClockUi.ripple(
                        ClockUi.shape(p.surfaceAlt, ClockUi.dp(this@MainActivity, 14), ClockUi.dp(this@MainActivity, 1), p.ring),
                        p.emerald, ClockUi.dp(this@MainActivity, 14),
                    )
                    minimumHeight = ClockUi.dp(this@MainActivity, 48)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        ClockUi.tickHaptic(this)
                        when (key) {
                            "⌫" -> if (digits.isNotEmpty()) digits.deleteCharAt(digits.length - 1)
                            "00" -> {
                                repeat(2) {
                                    if (digits.length < 6) digits.append('0')
                                    else {
                                        digits.deleteCharAt(0)
                                        digits.append('0')
                                    }
                                }
                            }
                            else -> {
                                val next = (digits.toString() + key).trimStart('0')
                                if (next.length <= 6) {
                                    digits.clear()
                                    digits.append(next)
                                }
                            }
                        }
                        refreshDisplay()
                    }
                }
                row.addView(btn, ClockUi.lp(0, WRAP_CONTENT, 1f, start = if (cIdx > 0) ClockUi.dp(this, 6) else 0))
            }
            content.addView(row, ClockUi.lp(MATCH_PARENT, WRAP_CONTENT, top = if (rIdx > 0) ClockUi.dp(this, 6) else 0))
        }

        val labelField = ClockUi.field(this, getString(R.string.timer_label_hint), p)
        content.addView(labelField, ClockUi.lp(top = ClockUi.dp(this, 12), bottom = ClockUi.dp(this, 10)))

        val favRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        favRow.addView(ClockUi.label(this, getString(R.string.timer_save_to_fav), p, 14f, bold = true), ClockUi.lp(0, WRAP_CONTENT, 1f))
        favRow.addView(ClockUi.SahlToggle(this, p, false) { saveToFav = it })
        content.addView(favRow)

        ClockUi.bottomSheet(this, getString(R.string.timer_custom), content, actions = listOf(
            ClockUi.Action(getString(R.string.cancel)),
            ClockUi.Action(getString(R.string.timer_start), primary = true) {
                val (h, m, s) = parseDigitsHms()
                val totalMs = ((h * 3600L) + (m * 60L) + s) * 1000L
                if (totalMs <= 0L) {
                    Toast.makeText(this, getString(R.string.timer_invalid), Toast.LENGTH_SHORT).show()
                } else {
                    val lbl = labelField.text.toString().trim().ifBlank { getString(R.string.timer_default_label) }
                    if (saveToFav) {
                        val updatedFavs = FavoriteTimers.add(ClockPrefs.loadFavoriteTimers(this), lbl, totalMs, System.currentTimeMillis())
                        ClockPrefs.saveFavoriteTimers(this, updatedFavs)
                    }
                    addTimer(lbl, totalMs)
                }
            },
        ))
    }

    // ------------------------------------------------------------------ TAB 4: STOPWATCH

    private fun buildStopwatchTab(): View {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        val state = ClockPrefs.loadStopwatch(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 8),
                ClockUi.dp(this@MainActivity, 16), ClockUi.dp(this@MainActivity, 16))
        }

        // Circular millisecond display
        val ringBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 236), ClockUi.dp(this@MainActivity, 236)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = ClockUi.dp(this@MainActivity, 8)
                bottomMargin = ClockUi.dp(this@MainActivity, 18)
            }
        }
        val ring = ClockUi.RingProgressView(this, p).apply { strokeDp = 7f }
        swRing = ring
        ringBox.addView(ring, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val innerSw = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val digitsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        swMainText = ClockUi.label(this, "00:00", p, 42f, bold = true, color = p.ink)
        swCentisText = ClockUi.label(this, ".00", p, 24f, bold = true, color = p.emerald).apply {
            setPadding(ClockUi.dp(this@MainActivity, 2), 0, 0, ClockUi.dp(this@MainActivity, 5))
        }
        digitsRow.addView(swMainText)
        digitsRow.addView(swCentisText)
        innerSw.addView(digitsRow)
        val curLapTv = ClockUi.label(this, "", p, 12.5f, bold = true, color = p.gold).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            visibility = if (state.laps.isNotEmpty() || state.running) View.VISIBLE else View.GONE
        }
        swCurrentLapText = curLapTv
        innerSw.addView(curLapTv, ClockUi.lp(top = ClockUi.dp(this, 4)))
        ringBox.addView(innerSw, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        root.addView(ringBox)

        // Control buttons
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val elapsed = StopwatchEngine.elapsedAt(state, System.currentTimeMillis())
        val secondaryLabel = if (state.running) getString(R.string.sw_lap) else getString(R.string.sw_reset)
        val secondaryIcon = if (state.running) R.drawable.ic_flag else R.drawable.ic_reset
        btnRow.addView(ClockUi.pillButton(this, secondaryLabel, primary = false, p = p, iconRes = secondaryIcon) {
            ClockUi.tickHaptic(btnRow)
            val cur = ClockPrefs.loadStopwatch(this)
            val now = System.currentTimeMillis()
            val next = if (cur.running) StopwatchEngine.lap(cur, now) else StopwatchEngine.reset()
            ClockPrefs.saveStopwatch(this, next)
            StopwatchService.sync(this)
            renderTab()
        }, ClockUi.lp(0, WRAP_CONTENT, 1f))

        val primaryLabel = when {
            state.running -> getString(R.string.sw_pause)
            elapsed > 0L -> getString(R.string.sw_resume)
            else -> getString(R.string.sw_start)
        }
        btnRow.addView(ClockUi.pillButton(this, primaryLabel, primary = true, p = p, iconRes = if (state.running) R.drawable.ic_pause else R.drawable.ic_play) {
            ClockUi.tickHaptic(btnRow)
            val cur = ClockPrefs.loadStopwatch(this)
            val now = System.currentTimeMillis()
            val next = if (cur.running) StopwatchEngine.pause(cur, now) else StopwatchEngine.start(cur, now)
            ClockPrefs.saveStopwatch(this, next)
            StopwatchService.sync(this)
            renderTab()
        }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 12)))
        root.addView(btnRow, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Keep screen on toggle chip
        val keepRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val keepAwake = ClockPrefs.stopwatchKeepAwake(this)
        keepRow.addView(ClockUi.chip(this, getString(R.string.sw_keep_awake), p, selected = keepAwake, iconRes = R.drawable.ic_sun) {
            ClockPrefs.setStopwatchKeepAwake(this, !keepAwake)
            renderTab()
        })
        root.addView(keepRow, ClockUi.lp(bottom = ClockUi.dp(this, 10)))

        // Lap list with Best / Avg / Worst summary, delta vs avg & Share button
        val lapCard = ClockUi.card(this, p, padDp = 12)
        if (state.laps.isEmpty()) {
            lapCard.addView(ClockUi.label(this, getString(R.string.sw_empty_laps), p, 13.5f, color = p.muted).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
                setPadding(0, ClockUi.dp(this@MainActivity, 14), 0, ClockUi.dp(this@MainActivity, 14))
            })
        } else {
            val avgMs = StopwatchEngine.averageSplitMs(state.laps)
            val (fastestIdx, slowestIdx) = StopwatchEngine.fastestAndSlowest(state.laps)

            if (state.laps.size >= 2) {
                val bestMs = state.laps.minOf { it.splitMs }
                val worstMs = state.laps.maxOf { it.splitMs }
                val statsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, ClockUi.dp(this@MainActivity, 8))
                }
                fun statCol(title: String, valueMs: Long, colColor: Int) = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = ClockUi.shape(p.surfaceAlt, ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 1), p.ring)
                    setPadding(ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 6),
                        ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 6))
                    addView(ClockUi.label(this@MainActivity, title, p, 10.5f, color = p.muted))
                    addView(ClockUi.label(this@MainActivity, NumeralFormatter.formatStopwatchFull(valueMs, arabic), p, 12.5f, bold = true, color = colColor))
                }
                statsRow.addView(statCol(getString(R.string.sw_best), bestMs, p.fastest), ClockUi.lp(0, WRAP_CONTENT, 1f))
                statsRow.addView(statCol(getString(R.string.sw_avg), avgMs, p.ink), ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 6)))
                statsRow.addView(statCol(getString(R.string.sw_worst), worstMs, p.slowest), ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 6)))
                lapCard.addView(statsRow)
            }

            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ClockUi.dp(this@MainActivity, 6), 0, ClockUi.dp(this@MainActivity, 2), ClockUi.dp(this@MainActivity, 6))
            }
            header.addView(ClockUi.label(this, getString(R.string.sw_lap_col), p, 12f, bold = true, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 1.0f))
            header.addView(ClockUi.label(this, getString(R.string.sw_split_col), p, 12f, bold = true, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 1.15f))
            header.addView(ClockUi.label(this, getString(R.string.sw_total_col), p, 12f, bold = true, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 0.9f))
            header.addView(ClockUi.chip(this, getString(R.string.sw_share), p, selected = false) {
                val report = StopwatchEngine.formatShareText(
                    state = ClockPrefs.loadStopwatch(this),
                    nowMs = System.currentTimeMillis(),
                    isArabic = ClockPrefs.isArabic(this),
                    arabicNumerals = ClockPrefs.useArabicNumerals(this),
                )
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                startActivity(Intent.createChooser(share, getString(R.string.sw_share_title)))
            })
            lapCard.addView(header)

            val lapScroll = ScrollView(this)
            val lapRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            state.laps.forEach { lap ->
                val isFast = lap.index == fastestIdx
                val isSlow = lap.index == slowestIdx
                val rowColor = when {
                    isFast -> p.fastest
                    isSlow -> p.slowest
                    else -> p.ink
                }
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 8),
                        ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 8))
                }
                val tag = when {
                    isFast -> " · ${getString(R.string.sw_fastest)}"
                    isSlow -> " · ${getString(R.string.sw_slowest)}"
                    else -> ""
                }
                val deltaText = if (state.laps.size >= 2) {
                    val dMs = lap.splitMs - avgMs
                    val sign = if (dMs >= 0L) "+" else "−"
                    val secs = kotlin.math.abs(dMs) / 1000.0
                    " ($sign${NumeralFormatter.formatDigits(String.format(Locale.US, "%.2fs", secs), arabic)})"
                } else ""
                r.addView(ClockUi.label(this, "#${NumeralFormatter.formatDigits(lap.index.toString(), arabic)}$tag", p, 12.5f, bold = isFast || isSlow, color = rowColor), ClockUi.lp(0, WRAP_CONTENT, 1.0f))
                r.addView(ClockUi.label(this, NumeralFormatter.formatStopwatchFull(lap.splitMs, arabic) + deltaText, p, 12.5f, bold = isFast || isSlow, color = rowColor), ClockUi.lp(0, WRAP_CONTENT, 1.25f))
                r.addView(ClockUi.label(this, NumeralFormatter.formatStopwatchFull(lap.totalMs, arabic), p, 12.5f, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 0.85f))
                lapRows.addView(r)
                lapRows.addView(View(this).apply { setBackgroundColor(p.ring) }, ClockUi.lp(MATCH_PARENT, ClockUi.dp(this, 1)))
            }
            lapScroll.addView(lapRows)
            lapCard.addView(lapScroll)
        }
        root.addView(lapCard, ClockUi.lp(MATCH_PARENT, 0, 1f))
        return root
    }

    private fun tickStopwatch() {
        val state = ClockPrefs.loadStopwatch(this)
        val nowMs = System.currentTimeMillis()
        val elapsed = StopwatchEngine.elapsedAt(state, nowMs)
        val arabic = ClockPrefs.useArabicNumerals(this)
        swMainText?.text = NumeralFormatter.formatStopwatchMain(elapsed, arabic)
        swCentisText?.text = NumeralFormatter.formatStopwatchCentis(elapsed, arabic)
        swRing?.fraction = if (elapsed == 0L) 1f else ((elapsed % 60_000L) / 60_000f)
        swCurrentLapText?.let { tv ->
            if (state.laps.isNotEmpty() || state.running) {
                val lapElapsed = StopwatchEngine.currentLapElapsedAt(state, nowMs)
                val lapNum = NumeralFormatter.formatDigits((state.laps.size + 1).toString(), arabic)
                tv.text = "${getString(R.string.sw_current_lap, lapNum)} · ${NumeralFormatter.formatStopwatchFull(lapElapsed, arabic)}"
                tv.visibility = View.VISIBLE
            } else {
                tv.visibility = View.GONE
            }
        }
    }

    private fun openAddFavoriteTimerSheet() {
        val p = ClockUi.palette(this)
        val arabic = ClockPrefs.useArabicNumerals(this)
        var mins = 5
        var secs = 0

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nameField = ClockUi.field(this, getString(R.string.timer_fav_name_hint), p)
        content.addView(nameField, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        val pickerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pickerRow.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_minute), p,
            { NumeralFormatter.formatDigits(NumeralFormatter.pad2(mins), arabic) },
            { mins = (mins + 1).coerceAtMost(180) }, { mins = (mins - 1).coerceAtLeast(0) }))
        pickerRow.addView(ClockUi.label(this, ":", p, 28f, bold = true, color = p.ink).apply {
            setPadding(ClockUi.dp(this@MainActivity, 10), ClockUi.dp(this@MainActivity, 18), ClockUi.dp(this@MainActivity, 10), 0)
        })
        pickerRow.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_second), p,
            { NumeralFormatter.formatDigits(NumeralFormatter.pad2(secs), arabic) },
            { secs = (secs + 5) % 60 }, { secs = (secs + 55) % 60 }))
        content.addView(pickerRow)

        ClockUi.bottomSheet(this, getString(R.string.timer_fav_add), content, actions = listOf(
            ClockUi.Action(getString(R.string.cancel)),
            ClockUi.Action(getString(R.string.save), primary = true) {
                val clean = nameField.text.toString().trim()
                val totalMs = ((mins * 60L) + secs) * 1_000L
                if (clean.isEmpty()) {
                    Toast.makeText(this, getString(R.string.timer_fav_name_required), Toast.LENGTH_SHORT).show()
                } else if (totalMs <= 0L) {
                    Toast.makeText(this, getString(R.string.timer_invalid), Toast.LENGTH_SHORT).show()
                } else {
                    val updated = FavoriteTimers.add(
                        ClockPrefs.loadFavoriteTimers(this),
                        clean,
                        totalMs,
                        System.currentTimeMillis(),
                    )
                    ClockPrefs.saveFavoriteTimers(this, updated)
                    renderTab()
                }
            },
        ))
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC_ALARM_RINGTONE && resultCode == RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            pendingRingtoneCallback?.invoke(uri?.toString().orEmpty())
            pendingRingtoneCallback = null
        }
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val EXTRA_TIMER_FOCUS = "timer_focus"
        const val TAB_ALARMS = 0
        const val TAB_WORLD = 1
        const val TAB_TIMER = 2
        const val TAB_STOPWATCH = 3
        private const val RC_ALARM_RINGTONE = 702
    }
}
