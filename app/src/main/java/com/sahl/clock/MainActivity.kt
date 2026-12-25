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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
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
 * Pure platform Kotlin + Android Views, Dark Emerald & Sahl Gold palette, Thmanyah font.
 */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var currentTab = TAB_ALARMS
    private var lastDark = true
    private var lastLang = ""
    private var lastNumerals = ""
    private var last24h = false

    private var fajrInfo = AdhanUnionClient.FajrInfo(0L, 0L, false)

    private lateinit var contentHost: FrameLayout
    private lateinit var navRow: LinearLayout
    private lateinit var fabBtn: ImageView
    private lateinit var topSubtitle: TextView

    // Live view hooks for smooth ticking without full tab rebuilds
    private var localAnalogClock: ClockUi.AnalogClockView? = null
    private var localDigitalTime: TextView? = null
    private var localDigitalPeriod: TextView? = null
    private var localDateText: TextView? = null
    private val cityTimeViews = mutableListOf<Triple<WorldCity, TextView, TextView>>()

    private var timerFeaturedRing: ClockUi.RingProgressView? = null
    private var timerFeaturedTime: TextView? = null
    private val timerRowRefs = mutableListOf<TimerRowRef>()

    private var swRing: ClockUi.RingProgressView? = null
    private var swMainText: TextView? = null
    private var swCentisText: TextView? = null

    private data class TimerRowRef(
        val id: Long,
        val timeTv: TextView,
        val statusTv: TextView,
    )

    private val ticker = object : Runnable {
        override fun run() {
            when (currentTab) {
                TAB_WORLD -> tickWorldClock()
                TAB_TIMER -> tickTimers()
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

        fajrInfo = AdhanUnionClient.FajrInfo(
            todayMs = ClockPrefs.cachedFajrToday(this),
            tomorrowMs = ClockPrefs.cachedFajrTomorrow(this),
            fromUnion = ClockPrefs.cachedFajrFromUnion(this),
        )

        recordDisplayState()
        buildShell()
        requestNotifPermissionIfNeeded()
        refreshFajrInBackground()
        checkUpdatesQuietly()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(EXTRA_TAB)) {
            currentTab = intent.getIntExtra(EXTRA_TAB, TAB_ALARMS).coerceIn(0, 3)
            renderNav()
            renderTab()
        }
    }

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
        runCatching { unregisterReceiver(stateReceiver) }
        super.onPause()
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
            background = ClockUi.oval(ClockUi.DARK_SURFACE_ALT, ClockUi.dp(this@MainActivity, 1), p.gold)
        }
        topBar.addView(logo, LinearLayout.LayoutParams(ClockUi.dp(this, 38), ClockUi.dp(this, 38)).apply {
            marginEnd = ClockUi.dp(this@MainActivity, 12)
        })
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(ClockUi.label(this, getString(R.string.app_name), p, 20f, bold = true))
        topSubtitle = ClockUi.label(this, "", p, 12f, color = p.gold)
        titleCol.addView(topSubtitle)
        topBar.addView(titleCol, ClockUi.lp(0, WRAP_CONTENT, 1f))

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
        localAnalogClock = null
        localDigitalTime = null
        localDigitalPeriod = null
        localDateText = null
        cityTimeViews.clear()
        timerFeaturedRing = null
        timerFeaturedTime = null
        timerRowRefs.clear()
        swRing = null
        swMainText = null
        swCentisText = null

        fabBtn.visibility = if (currentTab == TAB_STOPWATCH) View.GONE else View.VISIBLE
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
        val next = AlarmMath.findNextAlarm(alarms, System.currentTimeMillis(), ZoneId.systemDefault(), fajrInfo.todayMs, fajrInfo.tomorrowMs)
        val hero = ClockUi.card(this, p, padDp = 16, goldBorder = next != null)
        if (next != null) {
            val zdt = Instant.ofEpochMilli(next.second).atZone(ZoneId.systemDefault())
            val (t, ap) = NumeralFormatter.formatClock(zdt.hour, zdt.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(ClockUi.label(this, getString(R.string.alarm_next_prefix), p, 12f, bold = true, color = p.gold))
            left.addView(ClockUi.label(this, formatCountdown(next.second - System.currentTimeMillis(), arabic), p, 19f, bold = true),
                ClockUi.lp(top = ClockUi.dp(this, 2)))
            row.addView(left, ClockUi.lp(0, WRAP_CONTENT, 1f))
            row.addView(ClockUi.label(this, if (ap.isNotEmpty()) "$t $ap" else t, p, 22f, bold = true, color = p.gold))
            hero.addView(row)
        } else {
            hero.addView(ClockUi.label(this, getString(R.string.alarm_empty_title), p, 17f, bold = true))
            hero.addView(ClockUi.label(this, getString(R.string.alarm_empty_sub), p, 13f, color = p.muted),
                ClockUi.lp(top = ClockUi.dp(this, 4)))
        }
        col.addView(hero, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Smart Fajr Prayer-Linked Bar (SahlAdhan Union + graceful standalone fallback)
        val fajrCard = ClockUi.card(this, p, padDp = 14)
        val fajrHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fajrHeader.addView(ClockUi.icon(this, R.drawable.ic_mosque, p.gold, 20).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@MainActivity, 8)
        })
        fajrHeader.addView(ClockUi.label(this, getString(R.string.prayer_section_title), p, 14.5f, bold = true),
            ClockUi.lp(0, WRAP_CONTENT, 1f))
        val fajrBaseMs = if (fajrInfo.todayMs > System.currentTimeMillis()) fajrInfo.todayMs
        else if (fajrInfo.tomorrowMs > 0L) fajrInfo.tomorrowMs
        else AlarmMath.defaultFajrEpoch(java.time.LocalDate.now(), ZoneId.systemDefault())
        val fz = Instant.ofEpochMilli(fajrBaseMs).atZone(ZoneId.systemDefault())
        val (ft, fap) = NumeralFormatter.formatClock(fz.hour, fz.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
        val fajrTimeStr = if (fap.isNotEmpty()) "$ft $fap" else ft
        fajrHeader.addView(ClockUi.label(this, getString(R.string.prayer_next_hint, fajrTimeStr), p, 12f, color = p.gold))
        fajrCard.addView(fajrHeader)

        fajrCard.addView(
            ClockUi.label(
                this,
                if (fajrInfo.fromUnion) getString(R.string.prayer_connected) else getString(R.string.prayer_standalone),
                p, 11.5f, color = p.muted,
            ),
            ClockUi.lp(top = ClockUi.dp(this, 3), bottom = ClockUi.dp(this, 10)),
        )

        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val smartOptions = listOf(
            Triple("FAJR:-30", getString(R.string.prayer_fajr_m30), -30),
            Triple("FAJR:-15", getString(R.string.prayer_fajr_m15), -15),
            Triple("FAJR:0", getString(R.string.prayer_fajr_at), 0),
        )
        smartOptions.forEachIndexed { idx, (anchor, label, _) ->
            val exists = alarms.any { it.prayerAnchor == anchor && it.enabled }
            presetRow.addView(
                ClockUi.chip(this, label, p, selected = exists, iconRes = R.drawable.ic_mosque) {
                    addQuickFajrAlarm(anchor, label)
                },
                ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) ClockUi.dp(this, 8) else 0),
            )
        }
        presetScroll.addView(presetRow)
        fajrCard.addView(presetScroll)
        col.addView(fajrCard, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Alarm Cards List
        alarms.forEach { alarm ->
            val card = ClockUi.card(this, p, padDp = 16, goldBorder = alarm.enabled && alarm.isPrayerLinked)
            card.isClickable = true
            card.isFocusable = true
            card.background = ClockUi.ripple(card.background, p.gold, ClockUi.dp(this, 20))
            card.setOnClickListener { openAlarmEditor(alarm) }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val (dispH, dispM) = AlarmMath.displayHourMinute(alarm, ZoneId.systemDefault(), fajrInfo.todayMs, fajrInfo.tomorrowMs)
            val (timeStr, periodStr) = NumeralFormatter.formatClock(dispH, dispM, is24, arabic, getString(R.string.am), getString(R.string.pm))
            val timeBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
            timeBox.addView(ClockUi.label(this, timeStr, p, 34f, bold = true, color = if (alarm.enabled) p.ink else p.muted))
            if (periodStr.isNotEmpty()) {
                timeBox.addView(ClockUi.label(this, periodStr, p, 14f, bold = true, color = if (alarm.enabled) p.gold else p.muted).apply {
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
                val off = alarm.prayerOffsetMinutes()
                val badgeTxt = if (off == 0) getString(R.string.prayer_fajr_badge)
                else getString(R.string.prayer_fajr_offset_badge, NumeralFormatter.formatDigits(off.toString(), arabic))
                metaRow.addView(ClockUi.label(this, badgeTxt, p, 11.5f, bold = true, color = p.gold).apply {
                    background = ClockUi.shape(p.goldSoft, ClockUi.dp(this@MainActivity, 10))
                    setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2),
                        ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2))
                })
            }
            if (alarm.snoozedUntilMs > System.currentTimeMillis()) {
                metaRow.addView(ClockUi.label(this, getString(R.string.alarm_snoozed_badge), p, 11.5f, bold = true, color = p.emerald).apply {
                    background = ClockUi.shape(p.emeraldSoft, ClockUi.dp(this@MainActivity, 10))
                    setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2),
                        ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 2))
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 6)))
            }
            card.addView(metaRow, ClockUi.lp(top = ClockUi.dp(this, 6)))
            col.addView(card, ClockUi.lp(bottom = ClockUi.dp(this, 10)))
        }

        scroll.addView(col)
        return scroll
    }

    private fun addQuickFajrAlarm(anchor: String, label: String) {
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
        val trigger = AlarmScheduler.scheduleAlarm(this, item, fajrInfo.todayMs, fajrInfo.tomorrowMs)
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
            val trigger = AlarmScheduler.scheduleAlarm(this, item, fajrInfo.todayMs, fajrInfo.tomorrowMs)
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

    private fun openAlarmEditor(existing: AlarmItem?) {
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
        val prayerAnchor = existing?.prayerAnchor.orEmpty()

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Time stepper row (hidden for prayer-linked alarms whose time tracks Fajr)
        if (prayerAnchor.isBlank()) {
            val timeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val hrCol = ClockUi.stepperColumn(
                this, getString(R.string.alarm_hour), p,
                getValue = { NumeralFormatter.formatDigits(NumeralFormatter.pad2(hour), arabic) },
                onUp = { hour = (hour + 1) % 24 },
                onDown = { hour = (hour + 23) % 24 },
            )
            val minCol = ClockUi.stepperColumn(
                this, getString(R.string.alarm_minute), p,
                getValue = { NumeralFormatter.formatDigits(NumeralFormatter.pad2(minute), arabic) },
                onUp = { minute = (minute + 1) % 60 },
                onDown = { minute = (minute + 59) % 60 },
            )
            timeRow.addView(hrCol)
            timeRow.addView(ClockUi.label(this, ":", p, 32f, bold = true, color = p.gold).apply {
                setPadding(ClockUi.dp(this@MainActivity, 14), ClockUi.dp(this@MainActivity, 18), ClockUi.dp(this@MainActivity, 14), 0)
            })
            timeRow.addView(minCol)
            content.addView(timeRow, ClockUi.lp(bottom = ClockUi.dp(this, 14)))
        } else {
            val (dh, dm) = AlarmMath.displayHourMinute(existing!!, ZoneId.systemDefault(), fajrInfo.todayMs, fajrInfo.tomorrowMs)
            val (t, ap) = NumeralFormatter.formatClock(dh, dm, is24, arabic, getString(R.string.am), getString(R.string.pm))
            content.addView(
                ClockUi.chip(this, "${existing.label} · ${if (ap.isNotEmpty()) "$t $ap" else t}", p, selected = true, iconRes = R.drawable.ic_mosque) {},
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = ClockUi.dp(this@MainActivity, 14)
                },
            )
        }

        // Label input
        val labelField = ClockUi.field(this, getString(R.string.alarm_label_hint), p).apply {
            setText(existing?.label.orEmpty())
        }
        content.addView(labelField, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Repeat day pills (Mon..Sun)
        content.addView(ClockUi.label(this, getString(R.string.alarm_repeat), p, 12.5f, bold = true, color = p.gold),
            ClockUi.lp(bottom = ClockUi.dp(this, 6)))
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val dayDefs = listOf(
            AlarmItem.MON to R.string.alarm_day_mon,
            AlarmItem.TUE to R.string.alarm_day_tue,
            AlarmItem.WED to R.string.alarm_day_wed,
            AlarmItem.THU to R.string.alarm_day_thu,
            AlarmItem.FRI to R.string.alarm_day_fri,
            AlarmItem.SAT to R.string.alarm_day_sat,
            AlarmItem.SUN to R.string.alarm_day_sun,
        )
        dayDefs.forEachIndexed { idx, (bit, res) ->
            val pill = TextView(this).apply {
                text = getString(res)
                textSize = 13f
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                setTypeface(ClockUi.font(this@MainActivity), Typeface.BOLD)
                fun style(active: Boolean) {
                    setTextColor(if (active) p.accentOn else p.ink)
                    background = ClockUi.oval(
                        if (active) p.accent else p.surfaceAlt,
                        ClockUi.dp(this@MainActivity, 1),
                        if (active) p.accent else p.ring,
                    )
                }
                style((repeatDays and bit) != 0)
                setOnClickListener {
                    repeatDays = repeatDays xor bit
                    style((repeatDays and bit) != 0)
                }
            }
            dayRow.addView(pill, LinearLayout.LayoutParams(ClockUi.dp(this, 38), ClockUi.dp(this, 38)).apply {
                marginStart = if (idx > 0) ClockUi.dp(this@MainActivity, 6) else 0
            })
        }
        content.addView(dayRow, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Snooze pills (5 / 10 / 15m)
        content.addView(ClockUi.label(this, getString(R.string.alarm_snooze_duration), p, 12.5f, bold = true, color = p.gold),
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
        content.addView(snoozeRow, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // Gentle fade-in custom slider
        val fadeHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fadeHeader.addView(ClockUi.label(this, getString(R.string.alarm_fade_in), p, 13.5f, bold = true), ClockUi.lp(0, WRAP_CONTENT, 1f))
        val fadeVal = ClockUi.label(this, getString(R.string.alarm_fade_sec, NumeralFormatter.formatDigits(fadeSec.toString(), arabic)), p, 13f, bold = true, color = p.gold)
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
        content.addView(vibRow, ClockUi.lp(bottom = ClockUi.dp(this, 8)))

        val actions = buildList {
            if (existing != null) {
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
                val item = AlarmItem(
                    id = existing?.id ?: System.currentTimeMillis(),
                    hour = hour,
                    minute = minute,
                    repeatDays = repeatDays,
                    label = labelField.text.toString().trim(),
                    enabled = true,
                    vibrate = vibrate,
                    fadeInSeconds = fadeSec,
                    snoozeMinutes = snoozeMin,
                    prayerAnchor = prayerAnchor,
                    snoozedUntilMs = 0L,
                )
                val list = ClockPrefs.loadAlarms(this@MainActivity).toMutableList()
                val idx = list.indexOfFirst { it.id == item.id }
                if (idx >= 0) list[idx] = item else list.add(item)
                ClockPrefs.saveAlarms(this@MainActivity, list)
                val trigger = AlarmScheduler.scheduleAlarm(this@MainActivity, item, fajrInfo.todayMs, fajrInfo.tomorrowMs)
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

        ClockUi.bottomSheet(this, if (existing == null) getString(R.string.new_alarm) else getString(R.string.edit_alarm), content, actions)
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
        val hero = ClockUi.card(this, p, padDp = 18, goldBorder = true).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val analog = ClockUi.AnalogClockView(this, p)
        localAnalogClock = analog
        hero.addView(analog, LinearLayout.LayoutParams(ClockUi.dp(this, 164), ClockUi.dp(this, 164)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        localDigitalTime = ClockUi.label(this, "", p, 44f, bold = true, color = p.ink)
        localDigitalPeriod = ClockUi.label(this, "", p, 16f, bold = true, color = p.gold).apply {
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
        col.addView(hero, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        // World Cities List
        if (cityIds.isEmpty()) {
            col.addView(ClockUi.card(this, p, padDp = 18).apply {
                addView(ClockUi.label(this@MainActivity, getString(R.string.world_empty_cities), p, 14f, color = p.muted).apply {
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                })
            })
        } else {
            val localZone = ZoneId.systemDefault()
            val nowMs = System.currentTimeMillis()
            cityIds.mapNotNull { WorldCities.findById(it) }.forEach { city ->
                val card = ClockUi.card(this, p, padDp = 14)
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

                val zoned = Instant.ofEpochMilli(nowMs).atZone(ZoneId.of(city.zoneId))
                val isDay = WorldCities.isDaytime(zoned)
                row.addView(ClockUi.icon(this, if (isDay) R.drawable.ic_sun else R.drawable.ic_moon, if (isDay) p.gold else p.muted, 20).apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = ClockUi.dp(this@MainActivity, 12)
                })

                val nameCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                nameCol.addView(ClockUi.label(this, city.displayName(isAr), p, 16f, bold = true))
                val offsetTv = ClockUi.label(this, "", p, 12f, color = p.muted)
                nameCol.addView(offsetTv)
                row.addView(nameCol, ClockUi.lp(0, WRAP_CONTENT, 1f))

                val timeTv = ClockUi.label(this, "", p, 22f, bold = true, color = p.gold)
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
                cityTimeViews.add(Triple(city, timeTv, offsetTv))
            }
        }

        scroll.addView(col)
        return scroll
    }

    private fun tickWorldClock() {
        val nowMs = System.currentTimeMillis()
        val arabic = ClockPrefs.useArabicNumerals(this)
        val isAr = ClockPrefs.isArabic(this)
        val is24 = ClockPrefs.is24h(this)
        val localZone = ZoneId.systemDefault()
        val localZoned = Instant.ofEpochMilli(nowMs).atZone(localZone)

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

        cityTimeViews.forEach { (city, timeTv, offsetTv) ->
            val z = Instant.ofEpochMilli(nowMs).atZone(ZoneId.of(city.zoneId))
            val (ct, cap) = NumeralFormatter.formatClock(z.hour, z.minute, is24, arabic, getString(R.string.am), getString(R.string.pm))
            timeTv.text = if (cap.isNotEmpty()) "$ct $cap" else ct

            val delta = WorldCities.offsetDeltaMinutes(city.zoneId, localZone, nowMs)
            val deltaStr = when {
                delta == 0 -> getString(R.string.same_time)
                delta > 0 -> getString(R.string.hours_ahead, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
                else -> getString(R.string.hours_behind, NumeralFormatter.formatDigits(WorldCities.formatOffsetNumber(delta), arabic))
            }
            val dayNight = if (WorldCities.isDaytime(z)) getString(R.string.day_label) else getString(R.string.night_label)
            offsetTv.text = "${city.displayCountry(isAr)} · $deltaStr · $dayNight"
        }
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

        // Quick Presets Strip (1m, 5m, 10m, 15m, 30m)
        col.addView(ClockUi.label(this, getString(R.string.timer_presets), p, 12.5f, bold = true, color = p.gold),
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
            emptyCard.addView(ClockUi.icon(this, R.drawable.ic_tab_timer, p.gold, 36))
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
            inner.addView(ClockUi.label(this, featured.label.ifBlank { getString(R.string.timer_default_label) }, p, 13f, bold = true, color = p.gold).apply {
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
                val card = ClockUi.card(this, p, padDp = 14, goldBorder = t.running || t.finished)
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
                    p, 12f, color = if (t.finished || t.running) p.gold else p.muted,
                )
                meta.addView(statusTv)
                topRow.addView(meta, ClockUi.lp(0, WRAP_CONTENT, 1f))

                val timeTv = ClockUi.label(this, NumeralFormatter.formatDuration(TimerEngine.remainingAt(t, nowMs), arabic), p, 24f, bold = true, color = if (t.finished) p.gold else p.ink)
                topRow.addView(timeTv)
                card.addView(topRow)

                val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val playPauseLabel = if (t.running) getString(R.string.timer_pause) else if (t.finished) getString(R.string.timer_dismiss) else getString(R.string.timer_resume)
                val playPauseIcon = if (t.running) R.drawable.ic_pause else if (t.finished) R.drawable.ic_check else R.drawable.ic_play
                btnRow.addView(ClockUi.pillButton(this, playPauseLabel, primary = true, p = p, iconRes = playPauseIcon) {
                    if (t.running) mutateTimer(t.id) { TimerEngine.pause(it, System.currentTimeMillis()) }
                    else if (t.finished) mutateTimer(t.id) { TimerEngine.reset(it) }
                    else mutateTimer(t.id) { TimerEngine.start(it, System.currentTimeMillis()) }
                }, ClockUi.lp(0, WRAP_CONTENT, 1f))

                btnRow.addView(ClockUi.pillButton(this, getString(R.string.timer_plus_one), primary = false, p = p) {
                    mutateTimer(t.id) {
                        val b = TimerEngine.addMinute(it, System.currentTimeMillis())
                        if (it.finished) TimerEngine.start(b, System.currentTimeMillis()) else b
                    }
                }, ClockUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = ClockUi.dp(this, 8)))

                btnRow.addView(ClockUi.iconButton(this, R.drawable.ic_reset, getString(R.string.timer_reset), p, p.muted) {
                    mutateTimer(t.id) { TimerEngine.reset(it) }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ClockUi.dp(this@MainActivity, 44), ClockUi.dp(this@MainActivity, 44)).apply {
                        marginStart = ClockUi.dp(this@MainActivity, 4)
                    }
                })

                btnRow.addView(ClockUi.iconButton(this, R.drawable.ic_delete, getString(R.string.delete), p, p.red) {
                    removeTimer(t.id)
                })
                card.addView(btnRow, ClockUi.lp(top = ClockUi.dp(this, 12)))
                col.addView(card, ClockUi.lp(bottom = ClockUi.dp(this, 10)))
                timerRowRefs.add(TimerRowRef(t.id, timeTv, statusTv))
            }
        }

        scroll.addView(col)
        return scroll
    }

    private fun tickTimers() {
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
            ref.timeTv.text = NumeralFormatter.formatDuration(TimerEngine.remainingAt(t, nowMs), arabic)
            ref.statusTv.text = when {
                t.finished -> getString(R.string.timer_finished)
                t.running -> getString(R.string.timer_running)
                else -> getString(R.string.timer_paused)
            }
        }
        if (anyJustFinished) {
            val updated = timers.map { if (it.running && TimerEngine.isFinishedAt(it, nowMs)) TimerEngine.markFinished(it) else it }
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
        var hours = 0
        var mins = 5
        var secs = 0

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pickerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pickerRow.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_hour), p,
            { NumeralFormatter.formatDigits(NumeralFormatter.pad2(hours), arabic) },
            { hours = (hours + 1) % 24 }, { hours = (hours + 23) % 24 }))
        pickerRow.addView(ClockUi.label(this, ":", p, 28f, bold = true, color = p.gold).apply {
            setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 18), ClockUi.dp(this@MainActivity, 8), 0)
        })
        pickerRow.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_minute), p,
            { NumeralFormatter.formatDigits(NumeralFormatter.pad2(mins), arabic) },
            { mins = (mins + 1) % 60 }, { mins = (mins + 59) % 60 }))
        pickerRow.addView(ClockUi.label(this, ":", p, 28f, bold = true, color = p.gold).apply {
            setPadding(ClockUi.dp(this@MainActivity, 8), ClockUi.dp(this@MainActivity, 18), ClockUi.dp(this@MainActivity, 8), 0)
        })
        pickerRow.addView(ClockUi.stepperColumn(this, getString(R.string.alarm_second), p,
            { NumeralFormatter.formatDigits(NumeralFormatter.pad2(secs), arabic) },
            { secs = (secs + 1) % 60 }, { secs = (secs + 59) % 60 }))
        content.addView(pickerRow, ClockUi.lp(bottom = ClockUi.dp(this, 14)))

        val labelField = ClockUi.field(this, getString(R.string.timer_label_hint), p)
        content.addView(labelField)

        ClockUi.bottomSheet(this, getString(R.string.timer_custom), content, actions = listOf(
            ClockUi.Action(getString(R.string.cancel)),
            ClockUi.Action(getString(R.string.timer_start), primary = true) {
                val totalMs = ((hours * 3600L) + (mins * 60L) + secs) * 1000L
                if (totalMs <= 0L) {
                    Toast.makeText(this, getString(R.string.timer_invalid), Toast.LENGTH_SHORT).show()
                } else {
                    addTimer(labelField.text.toString().trim().ifBlank { getString(R.string.timer_default_label) }, totalMs)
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

        val digitsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        swMainText = ClockUi.label(this, "00:00", p, 42f, bold = true, color = p.ink)
        swCentisText = ClockUi.label(this, ".00", p, 24f, bold = true, color = p.gold).apply {
            setPadding(ClockUi.dp(this@MainActivity, 2), 0, 0, ClockUi.dp(this@MainActivity, 5))
        }
        digitsRow.addView(swMainText)
        digitsRow.addView(swCentisText)
        ringBox.addView(digitsRow, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        root.addView(ringBox)

        // Control buttons
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val elapsed = StopwatchEngine.elapsedAt(state, System.currentTimeMillis())
        val secondaryLabel = if (state.running) getString(R.string.sw_lap) else getString(R.string.sw_reset)
        val secondaryIcon = if (state.running) R.drawable.ic_flag else R.drawable.ic_reset
        btnRow.addView(ClockUi.pillButton(this, secondaryLabel, primary = false, p = p, iconRes = secondaryIcon) {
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
            val cur = ClockPrefs.loadStopwatch(this)
            val now = System.currentTimeMillis()
            val next = if (cur.running) StopwatchEngine.pause(cur, now) else StopwatchEngine.start(cur, now)
            ClockPrefs.saveStopwatch(this, next)
            StopwatchService.sync(this)
            renderTab()
        }, ClockUi.lp(0, WRAP_CONTENT, 1f, start = ClockUi.dp(this, 12)))
        root.addView(btnRow, ClockUi.lp(bottom = ClockUi.dp(this, 16)))

        // Lap list with fastest / slowest highlighted
        val lapCard = ClockUi.card(this, p, padDp = 12)
        if (state.laps.isEmpty()) {
            lapCard.addView(ClockUi.label(this, getString(R.string.sw_empty_laps), p, 13.5f, color = p.muted).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
                setPadding(0, ClockUi.dp(this@MainActivity, 14), 0, ClockUi.dp(this@MainActivity, 14))
            })
        } else {
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(ClockUi.dp(this@MainActivity, 6), 0, ClockUi.dp(this@MainActivity, 6), ClockUi.dp(this@MainActivity, 8))
            }
            header.addView(ClockUi.label(this, getString(R.string.sw_lap_col), p, 12f, bold = true, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 1.1f))
            header.addView(ClockUi.label(this, getString(R.string.sw_split_col), p, 12f, bold = true, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 1f))
            header.addView(ClockUi.label(this, getString(R.string.sw_total_col), p, 12f, bold = true, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 1f))
            lapCard.addView(header)

            val (fastestIdx, slowestIdx) = StopwatchEngine.fastestAndSlowest(state.laps)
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
                r.addView(ClockUi.label(this, "#${NumeralFormatter.formatDigits(lap.index.toString(), arabic)}$tag", p, 13f, bold = isFast || isSlow, color = rowColor), ClockUi.lp(0, WRAP_CONTENT, 1.1f))
                r.addView(ClockUi.label(this, NumeralFormatter.formatStopwatchFull(lap.splitMs, arabic), p, 13.5f, bold = isFast || isSlow, color = rowColor), ClockUi.lp(0, WRAP_CONTENT, 1f))
                r.addView(ClockUi.label(this, NumeralFormatter.formatStopwatchFull(lap.totalMs, arabic), p, 13.5f, color = p.muted), ClockUi.lp(0, WRAP_CONTENT, 1f))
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
        val elapsed = StopwatchEngine.elapsedAt(state, System.currentTimeMillis())
        val arabic = ClockPrefs.useArabicNumerals(this)
        swMainText?.text = NumeralFormatter.formatStopwatchMain(elapsed, arabic)
        swCentisText?.text = NumeralFormatter.formatStopwatchCentis(elapsed, arabic)
        swRing?.fraction = if (elapsed == 0L) 1f else ((elapsed % 60_000L) / 60_000f)
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_ALARMS = 0
        const val TAB_WORLD = 1
        const val TAB_TIMER = 2
        const val TAB_STOPWATCH = 3
    }
}
