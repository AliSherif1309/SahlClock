package com.sahl.clock

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-platform Sahl UI Kit for Sahl Clock:
 * - Canonical Classic Sahl Palette: Dark (#0F1715 / #18221F / #1E8A70 / #E2C25B) & Light (#F7F5EE / #FFFFFF / #0B5D4B / #D4AF37)
 * - Offline Thmanyah font (res/font/thmanyah.xml)
 * - ZERO AlertDialog.Builder, ZERO stock Switch/SeekBar/ProgressBar/TimePicker
 * - Full edge-to-edge WindowInsets & RTL support
 */
object ClockUi {
    const val DARK_BG = 0xFF0F1715.toInt()
    const val DARK_SURFACE = 0xFF18221F.toInt()
    const val DARK_SURFACE_ALT = 0xFF1E2925.toInt()
    const val DARK_RING = 0xFF2A3531.toInt()
    const val GOLD = 0xFFE2C25B.toInt()
    const val GOLD_LIGHT = 0xFFD4AF37.toInt()
    const val EMERALD_ACCENT = 0xFF1E8A70.toInt()
    const val EMERALD_DARK = 0xFF0A2A23.toInt()
    const val EMERALD_DEEP = 0xFF0B5D4B.toInt()
    const val EMERALD_DEEP_DARK = 0xFF073D32.toInt()
    const val SWITCH_OFF_DARK = 0xFF2B3A35.toInt()
    const val SWITCH_OFF_LIGHT = 0xFFD5DCD9.toInt()

    @Volatile
    private var cachedFont: Typeface? = null

    fun font(ctx: Context): Typeface = cachedFont ?: runCatching {
        ctx.resources.getFont(R.font.thmanyah)
    }.getOrDefault(Typeface.DEFAULT).also { cachedFont = it }

    fun applyFont(view: View) {
        val tf = font(view.context)
        when (view) {
            is TextView -> {
                val style = view.typeface?.style ?: Typeface.NORMAL
                view.setTypeface(tf, style)
            }
            is ViewGroup -> {
                for (i in 0 until view.childCount) applyFont(view.getChildAt(i))
            }
        }
    }

    class Palette(val dark: Boolean) {
        val bg = if (dark) DARK_BG else 0xFFF7F5EE.toInt()
        val surface = if (dark) DARK_SURFACE else 0xFFFFFFFF.toInt()
        val surfaceAlt = if (dark) DARK_SURFACE_ALT else 0xFFF9F6EE.toInt()
        val ink = if (dark) 0xFFEDEBE4.toInt() else 0xFF1B2A26.toInt()
        val muted = if (dark) 0xFF9BA8A3.toInt() else 0xFF5E6B66.toInt()
        val ring = if (dark) DARK_RING else 0xFFDDD8CC.toInt()
        val gold = if (dark) GOLD else GOLD_LIGHT
        val emerald = if (dark) EMERALD_ACCENT else EMERALD_DEEP
        val emeraldDark = if (dark) EMERALD_DARK else EMERALD_DEEP_DARK
        val emeraldSoft = if (dark) 0xFF16342A.toInt() else 0xFFE2F2EA.toInt()
        val switchOff = if (dark) SWITCH_OFF_DARK else SWITCH_OFF_LIGHT
        val accent = emerald
        val accentOn = 0xFFFFFFFF.toInt()
        val red = if (dark) 0xFFEF7B7B.toInt() else 0xFFB23A3A.toInt()
        val redSoft = if (dark) 0xFF3A1D1D.toInt() else 0xFFF8E3E3.toInt()
        val fastest = if (dark) 0xFF5CE1B2.toInt() else 0xFF0B7A5C.toInt()
        val slowest = if (dark) 0xFFF0966B.toInt() else 0xFFB85224.toInt()
    }

    fun palette(ctx: Context): Palette = Palette(ClockPrefs.isDark(ctx))
    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
    fun dpF(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    /** Subtle clock-tick haptic feedback with safe fallback. */
    fun tickHaptic(view: View) {
        runCatching {
            val code = HapticFeedbackConstants.CLOCK_TICK
            if (!view.performHapticFeedback(code)) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
    }

    class Action(
        val label: String,
        val primary: Boolean = false,
        val danger: Boolean = false,
        val dismiss: Boolean = true,
        val onClick: () -> Unit = {},
    )

    class Option(
        val label: String,
        val icon: Int = 0,
        val selected: Boolean = false,
        val onClick: () -> Unit,
    )

    // ------------------------------------------------------------------ edge-to-edge

    fun edgeToEdge(a: Activity) {
        val w = a.window
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        @Suppress("DEPRECATION")
        run {
            w.statusBarColor = Color.TRANSPARENT
            w.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= 28) {
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
    }

    fun applySystemBarAppearance(a: Activity, p: Palette) {
        val light = !p.dark
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            a.window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            @Suppress("DEPRECATION")
            run {
                var f = a.window.decorView.systemUiVisibility
                val bits = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                f = if (light) f or bits else f and bits.inv()
                a.window.decorView.systemUiVisibility = f
            }
        }
    }

    fun applyInsets(view: View) {
        val l = view.paddingLeft
        val t = view.paddingTop
        val r = view.paddingRight
        val b = view.paddingBottom
        view.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.statusBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.navigationBars()
                )
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + maxOf(bars.bottom, ime.bottom))
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    l + insets.systemWindowInsetLeft,
                    t + insets.systemWindowInsetTop,
                    r + insets.systemWindowInsetRight,
                    b + insets.systemWindowInsetBottom,
                )
            }
            insets
        }
        view.requestApplyInsets()
    }

    // ------------------------------------------------------------------ drawables

    fun shape(fill: Int, radiusPx: Int, strokePx: Int = 0, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusPx.toFloat()
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    fun oval(fill: Int, strokePx: Int = 0, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    fun ripple(content: Drawable?, color: Int, radiusPx: Int): Drawable {
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = radiusPx.toFloat()
        }
        val rc = Color.argb(52, Color.red(color), Color.green(color), Color.blue(color))
        return RippleDrawable(ColorStateList.valueOf(rc), content, mask)
    }

    // ------------------------------------------------------------------ building blocks

    fun lp(
        w: Int = MATCH_PARENT,
        h: Int = WRAP_CONTENT,
        weight: Float = 0f,
        top: Int = 0,
        bottom: Int = 0,
        start: Int = 0,
        end: Int = 0,
    ) = LinearLayout.LayoutParams(w, h, weight).apply {
        topMargin = top
        bottomMargin = bottom
        marginStart = start
        marginEnd = end
    }

    fun label(
        ctx: Context,
        text: CharSequence,
        p: Palette,
        sizeSp: Float = 14f,
        bold: Boolean = false,
        color: Int = p.ink,
    ) = TextView(ctx).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        setTypeface(font(ctx), if (bold) Typeface.BOLD else Typeface.NORMAL)
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setLineSpacing(0f, 1.12f)
    }

    fun icon(ctx: Context, res: Int, tint: Int, sizeDp: Int = 22) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun iconButton(
        ctx: Context,
        res: Int,
        desc: String,
        p: Palette,
        tint: Int = p.ink,
        bgFill: Int = Color.TRANSPARENT,
        onClick: () -> Unit,
    ) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = desc
        val r = dp(ctx, 22)
        background = ripple(if (bgFill != Color.TRANSPARENT) oval(bgFill) else null, p.emerald, r)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44))
    }

    fun pillButton(
        ctx: Context,
        text: String,
        primary: Boolean,
        p: Palette,
        danger: Boolean = false,
        iconRes: Int = 0,
        onClick: () -> Unit,
    ): LinearLayout {
        val r = dp(ctx, 24)
        val fg = when {
            primary && danger -> Color.WHITE
            primary -> p.accentOn
            danger -> p.red
            else -> p.ink
        }
        val bg = when {
            primary && danger -> shape(p.red, r)
            primary -> shape(p.accent, r)
            danger -> shape(Color.TRANSPARENT, r, dp(ctx, 1), p.red)
            else -> shape(p.surfaceAlt, r, dp(ctx, 1), p.ring)
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(ctx, 46)
            setPadding(dp(ctx, 18), dp(ctx, 10), dp(ctx, 18), dp(ctx, 10))
            background = ripple(bg, if (primary) fg else p.emerald, r)
            isClickable = true
            isFocusable = true
            contentDescription = text
            setOnClickListener { onClick() }
            if (iconRes != 0) {
                addView(icon(ctx, iconRes, fg, 18).apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 6)
                })
            }
            addView(label(ctx, text, p, 14.5f, bold = true, color = fg).apply {
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                isSingleLine = true
            })
        }
    }

    fun chip(
        ctx: Context,
        text: String,
        p: Palette,
        selected: Boolean = false,
        iconRes: Int = 0,
        onClick: () -> Unit,
    ): LinearLayout {
        val r = dp(ctx, 18)
        val fg = if (selected) p.emerald else p.muted
        val bg = shape(
            if (selected) p.emeraldSoft else p.surfaceAlt,
            r,
            dp(ctx, 1),
            if (selected) p.emerald else p.ring,
        )
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 36)
            setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
            background = ripple(bg, p.emerald, r)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            if (iconRes != 0) {
                addView(icon(ctx, iconRes, fg, 16).apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 6)
                })
            }
            addView(label(ctx, text, p, 12.5f, bold = selected, color = if (selected) p.emerald else p.ink).apply {
                isSingleLine = true
            })
        }
    }

    fun field(ctx: Context, hint: String, p: Palette) = EditText(ctx).apply {
        this.hint = hint
        setHintTextColor(p.muted)
        setTextColor(p.ink)
        textSize = 15f
        setTypeface(font(ctx), Typeface.NORMAL)
        background = shape(p.surfaceAlt, dp(ctx, 14), dp(ctx, 1), p.ring)
        setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        isSingleLine = true
    }

    fun card(ctx: Context, p: Palette, padDp: Int = 16, goldBorder: Boolean = false) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val strokeColor = if (goldBorder) Color.argb(120, Color.red(p.gold), Color.green(p.gold), Color.blue(p.gold)) else p.ring
        background = shape(p.surface, dp(ctx, 20), dp(ctx, 1), strokeColor)
        setPadding(dp(ctx, padDp), dp(ctx, padDp), dp(ctx, padDp), dp(ctx, padDp))
    }

    // ------------------------------------------------------------------ custom controls (zero stock Switch/SeekBar)

    /** Custom capsule toggle replacing stock Switch. */
    class SahlToggle(
        ctx: Context,
        private val p: Palette,
        initial: Boolean,
        private val onChange: (Boolean) -> Unit,
    ) : FrameLayout(ctx) {
        var checked: Boolean = initial
            private set
        private val thumb = View(ctx)
        private val thumbSize = dp(ctx, 20)
        private val pad = dp(ctx, 4)

        init {
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 28))
            isClickable = true
            isFocusable = true
            addView(thumb, LayoutParams(thumbSize, thumbSize, Gravity.CENTER_VERTICAL))
            render()
            setOnClickListener {
                checked = !checked
                tickHaptic(this)
                render()
                onChange(checked)
            }
        }

        fun setCheckedSilent(value: Boolean) {
            if (checked != value) {
                checked = value
                render()
            }
        }

        private fun render() {
            background = shape(
                if (checked) p.emerald else p.switchOff,
                dp(context, 14),
                if (checked) dpF(context, 1.5f).roundToInt() else 0,
                if (checked) p.gold else Color.TRANSPARENT,
            )
            thumb.background = oval(Color.WHITE)
            val params = thumb.layoutParams as LayoutParams
            params.gravity = Gravity.CENTER_VERTICAL or (if (checked) Gravity.END else Gravity.START)
            params.marginStart = pad
            params.marginEnd = pad
            thumb.layoutParams = params
            contentDescription = if (checked) context.getString(R.string.on) else context.getString(R.string.off)
        }
    }

    /** Custom draggable capsule slider replacing stock SeekBar. */
    class SahlSlider(
        ctx: Context,
        private val p: Palette,
        private val minVal: Int,
        private val maxVal: Int,
        initial: Int,
        private val onChanged: (Int) -> Unit,
    ) : View(ctx) {
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val thumbRingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        var value: Int = initial.coerceIn(minVal, maxVal)
            private set

        init {
            minimumHeight = dp(ctx, 36)
            trackPaint.color = p.ring
            activePaint.color = p.emerald
            thumbPaint.color = p.emerald
            thumbRingPaint.color = Color.WHITE
            thumbRingPaint.style = Paint.Style.STROKE
            thumbRingPaint.strokeWidth = dpF(ctx, 2.5f)
        }

        private fun fraction(): Float =
            if (maxVal == minVal) 0f else (value - minVal).toFloat() / (maxVal - minVal).toFloat()

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val w = width.toFloat()
            val pad = dpF(context, 12f)
            val cy = h / 2f
            val trackH = dpF(context, 6f)
            val usable = (w - pad * 2f).coerceAtLeast(1f)
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val frac = fraction()
            val cx = if (rtl) w - pad - usable * frac else pad + usable * frac

            rect.set(pad, cy - trackH / 2f, w - pad, cy + trackH / 2f)
            canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, trackPaint)

            if (rtl) rect.set(cx, cy - trackH / 2f, w - pad, cy + trackH / 2f)
            else rect.set(pad, cy - trackH / 2f, cx, cy + trackH / 2f)
            canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, activePaint)

            val r = dpF(context, 10f)
            canvas.drawCircle(cx, cy, r, thumbPaint)
            canvas.drawCircle(cx, cy, r, thumbRingPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val pad = dpF(context, 12f)
                    val usable = (width - pad * 2f).coerceAtLeast(1f)
                    val raw = ((event.x - pad) / usable).coerceIn(0f, 1f)
                    val frac = if (layoutDirection == LAYOUT_DIRECTION_RTL) 1f - raw else raw
                    val next = (minVal + (maxVal - minVal) * frac).roundToInt().coerceIn(minVal, maxVal)
                    if (next != value) {
                        value = next
                        tickHaptic(this)
                        invalidate()
                        onChanged(value)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    /** Sleek capsule horizontal progress bar for inline timer cards. */
    class LinearProgressView(ctx: Context, private val p: Palette) : View(ctx) {
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.ring }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.emerald }
        private val rect = RectF()

        var fraction: Float = 1f
            set(v) {
                field = v.coerceIn(0f, 1f)
                invalidate()
            }

        var activeColor: Int = p.emerald
            set(v) {
                field = v
                fillPaint.color = v
                invalidate()
            }

        init {
            minimumHeight = dp(ctx, 6)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat().coerceAtLeast(1f)
            val r = h / 2f
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, trackPaint)
            if (fraction > 0f) {
                val fillW = (w * fraction).coerceAtLeast(h)
                val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
                if (rtl) rect.set(w - fillW, 0f, w, h)
                else rect.set(0f, 0f, fillW, h)
                canvas.drawRoundRect(rect, r, r, fillPaint)
            }
        }
    }

    /** Sleek circular progress arc for Timer & Stopwatch. */
    class RingProgressView(ctx: Context, private val p: Palette) : View(ctx) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = p.ring
            strokeCap = Paint.Cap.ROUND
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = p.emerald
            strokeCap = Paint.Cap.ROUND
        }
        private val rect = RectF()

        var fraction: Float = 1f
            set(v) {
                field = v.coerceIn(0f, 1f)
                invalidate()
            }

        var strokeDp: Float = 6f
            set(v) {
                field = v
                invalidate()
            }

        var activeColor: Int = p.emerald
            set(v) {
                field = v
                arcPaint.color = v
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val strokePx = dpF(context, strokeDp)
            bgPaint.strokeWidth = strokePx
            arcPaint.strokeWidth = strokePx
            val pad = strokePx / 2f + dpF(context, 4f)
            val size = min(width, height).toFloat()
            val left = (width - size) / 2f + pad
            val top = (height - size) / 2f + pad
            rect.set(left, top, left + size - pad * 2f, top + size - pad * 2f)
            canvas.drawArc(rect, 0f, 360f, false, bgPaint)
            if (fraction > 0f) {
                canvas.drawArc(rect, -90f, 360f * fraction, false, arcPaint)
            }
        }
    }

    /** Sleek circular 24-hour sleep duration arc for Bedtime & Wind-Down card. */
    class SleepArcView(ctx: Context, private val p: Palette) : View(ctx) {
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = p.ring
            strokeCap = Paint.Cap.ROUND
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = p.emerald
            strokeCap = Paint.Cap.ROUND
        }
        private val bedDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.emerald }
        private val wakeDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.gold }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.muted
            alpha = 140
            strokeCap = Paint.Cap.ROUND
        }
        private val rect = RectF()

        var config: BedtimeConfig = BedtimeConfig()
            set(value) {
                field = value
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val strokePx = dpF(context, 10f)
            trackPaint.strokeWidth = strokePx
            arcPaint.strokeWidth = strokePx
            tickPaint.strokeWidth = dpF(context, 1.5f)

            val pad = strokePx / 2f + dpF(context, 8f)
            val size = min(width, height).toFloat()
            val left = (width - size) / 2f + pad
            val top = (height - size) / 2f + pad
            val r = (size - pad * 2f) / 2f
            val cx = width / 2f
            val cy = height / 2f
            rect.set(left, top, left + r * 2f, top + r * 2f)

            canvas.drawArc(rect, 0f, 360f, false, trackPaint)

            // 4 cardinal 24h ticks (00:00, 06:00, 12:00, 18:00)
            for (i in 0 until 4) {
                val rad = Math.toRadians((i * 90 - 90).toDouble())
                val inner = r - dpF(context, 11f)
                val outer = r - dpF(context, 7f)
                canvas.drawLine(
                    (cx + cos(rad) * inner).toFloat(),
                    (cy + sin(rad) * inner).toFloat(),
                    (cx + cos(rad) * outer).toFloat(),
                    (cy + sin(rad) * outer).toFloat(),
                    tickPaint,
                )
            }

            val startAngle = BedtimeMath.clockAngle24h(config.bedHour, config.bedMinute)
            val sweep = BedtimeMath.sweepAngle24h(config)
            arcPaint.color = if (config.enabled) p.emerald else p.muted
            canvas.drawArc(rect, startAngle, sweep, false, arcPaint)

            // Bedtime & Wake dot endpoints
            val bedRad = Math.toRadians(startAngle.toDouble())
            val wakeRad = Math.toRadians((startAngle + sweep).toDouble())
            val dotR = dpF(context, 5.5f)
            canvas.drawCircle((cx + cos(bedRad) * r).toFloat(), (cy + sin(bedRad) * r).toFloat(), dotR, bedDotPaint)
            canvas.drawCircle((cx + cos(wakeRad) * r).toFloat(), (cy + sin(wakeRad) * r).toFloat(), dotR, wakeDotPaint)
        }
    }

    /** Crisp classic Sahl analog clock face with live hands and restrained gold micro-accents. */
    class AnalogClockView(ctx: Context, private val p: Palette) : View(ctx) {
        private val dialFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.surface }
        private val dialRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = p.emerald
        }
        private val tickMajor = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.emerald
            strokeCap = Paint.Cap.ROUND
        }
        private val tickMinor = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.muted
            alpha = 140
            strokeCap = Paint.Cap.ROUND
        }
        private val hourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.ink
            strokeCap = Paint.Cap.ROUND
        }
        private val minutePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.emerald
            strokeCap = Paint.Cap.ROUND
        }
        private val secondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.gold
            strokeCap = Paint.Cap.ROUND
        }
        private val pivotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.gold }

        var zoneId: TimeZone = TimeZone.getDefault()
            set(value) {
                field = value
                invalidate()
            }

        /** Optional overrides for OLED Nightstand analog mode. */
        fun applyColors(dialColor: Int, ringColor: Int, majorTick: Int, minorTick: Int, hourColor: Int, minuteColor: Int, secondColor: Int, pivotColor: Int) {
            dialFill.color = dialColor
            dialRing.color = ringColor
            tickMajor.color = majorTick
            tickMinor.color = minorTick
            hourPaint.color = hourColor
            minutePaint.color = minuteColor
            secondPaint.color = secondColor
            pivotPaint.color = pivotColor
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val size = min(width, height).toFloat()
            val cx = width / 2f
            val cy = height / 2f
            val r = size / 2f - dpF(context, 4f)

            dialRing.strokeWidth = dpF(context, 2.2f)
            canvas.drawCircle(cx, cy, r, dialFill)
            canvas.drawCircle(cx, cy, r, dialRing)

            tickMajor.strokeWidth = dpF(context, 2.2f)
            tickMinor.strokeWidth = dpF(context, 1.3f)
            for (i in 0 until 12) {
                val angle = Math.toRadians((i * 30 - 90).toDouble())
                val major = i % 3 == 0
                val inner = r - if (major) dpF(context, 12f) else dpF(context, 7f)
                val outer = r - dpF(context, 4f)
                val paint = if (major) tickMajor else tickMinor
                canvas.drawLine(
                    (cx + cos(angle) * inner).toFloat(),
                    (cy + sin(angle) * inner).toFloat(),
                    (cx + cos(angle) * outer).toFloat(),
                    (cy + sin(angle) * outer).toFloat(),
                    paint,
                )
            }

            val cal = Calendar.getInstance(zoneId)
            val sec = cal.get(Calendar.SECOND)
            val min = cal.get(Calendar.MINUTE)
            val hr = cal.get(Calendar.HOUR)

            val hrAngle = Math.toRadians(((hr + min / 60f) * 30f - 90f).toDouble())
            val minAngle = Math.toRadians(((min + sec / 60f) * 6f - 90f).toDouble())
            val secAngle = Math.toRadians((sec * 6f - 90f).toDouble())

            hourPaint.strokeWidth = dpF(context, 4.2f)
            canvas.drawLine(
                cx, cy,
                (cx + cos(hrAngle) * r * 0.50f).toFloat(),
                (cy + sin(hrAngle) * r * 0.50f).toFloat(),
                hourPaint,
            )

            minutePaint.strokeWidth = dpF(context, 2.8f)
            canvas.drawLine(
                cx, cy,
                (cx + cos(minAngle) * r * 0.72f).toFloat(),
                (cy + sin(minAngle) * r * 0.72f).toFloat(),
                minutePaint,
            )

            secondPaint.strokeWidth = dpF(context, 1.5f)
            canvas.drawLine(
                cx, cy,
                (cx + cos(secAngle) * r * 0.78f).toFloat(),
                (cy + sin(secAngle) * r * 0.78f).toFloat(),
                secondPaint,
            )

            canvas.drawCircle(cx, cy, dpF(context, 4.5f), pivotPaint)
        }
    }

    /** Custom single-value stepper column for our custom time & duration pickers. */
    fun stepperColumn(
        ctx: Context,
        title: String,
        p: Palette,
        getValue: () -> String,
        onUp: () -> Unit,
        onDown: () -> Unit,
    ): LinearLayout {
        val valueTv = label(ctx, getValue(), p, 30f, bold = true, color = p.ink).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            minWidth = dp(ctx, 64)
        }
        val upBtn = pillButton(ctx, "+", false, p) {
            onUp()
            valueTv.text = getValue()
        }.apply {
            minimumHeight = dp(ctx, 38)
            setPadding(dp(ctx, 18), dp(ctx, 4), dp(ctx, 18), dp(ctx, 4))
        }
        val downBtn = pillButton(ctx, "−", false, p) {
            onDown()
            valueTv.text = getValue()
        }.apply {
            minimumHeight = dp(ctx, 38)
            setPadding(dp(ctx, 18), dp(ctx, 4), dp(ctx, 18), dp(ctx, 4))
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(label(ctx, title, p, 11.5f, color = p.muted).apply {
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
            }, lp(bottom = dp(ctx, 6)))
            addView(upBtn, lp(WRAP_CONTENT, WRAP_CONTENT))
            addView(valueTv, lp(WRAP_CONTENT, WRAP_CONTENT, top = dp(ctx, 6), bottom = dp(ctx, 6)))
            addView(downBtn, lp(WRAP_CONTENT, WRAP_CONTENT))
        }
    }

    // ------------------------------------------------------------------ dialogs & sheets (zero AlertDialog.Builder)

    private class MaxHeightScrollView(ctx: Context, private val maxPx: Int) : ScrollView(ctx) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST))
        }
    }

    private fun baseDialog(activity: Activity): Dialog = Dialog(activity).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setBackgroundDrawable(shape(Color.TRANSPARENT, 0))
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    private fun showDialogView(dialog: Dialog, root: View, activity: Activity, bottom: Boolean) {
        root.layoutDirection = if (ClockPrefs.isArabic(activity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        applyFont(root)
        dialog.setContentView(root)
        dialog.window?.apply {
            val dm = activity.resources.displayMetrics
            val w = if (bottom) MATCH_PARENT else minOf((dm.widthPixels * 0.92f).toInt(), dp(activity, 460))
            setLayout(w, WRAP_CONTENT)
            setGravity(if (bottom) Gravity.BOTTOM else Gravity.CENTER)
        }
        if (!activity.isFinishing && !activity.isDestroyed) dialog.show()
    }

    private fun actionsRow(ctx: Context, dialog: Dialog, actions: List<Action>, p: Palette): View {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        actions.forEachIndexed { idx, act ->
            val btn = pillButton(ctx, act.label, act.primary, p, act.danger) {
                if (act.dismiss) dialog.dismiss()
                act.onClick()
            }
            row.addView(btn, lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) dp(ctx, 8) else 0))
        }
        return row
    }

    fun dialog(
        activity: Activity,
        title: String,
        message: CharSequence? = null,
        content: View? = null,
        actions: List<Action> = listOf(Action(activity.getString(R.string.ok), primary = true)),
    ): Dialog {
        val p = palette(activity)
        val dialog = baseDialog(activity)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 20), dp(activity, 20), dp(activity, 16))
            background = shape(p.surface, dp(activity, 24), dp(activity, 1), p.ring)
        }
        card.addView(label(activity, title, p, 19f, bold = true))
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (!message.isNullOrEmpty()) {
            body.addView(label(activity, message, p, 14f, color = p.muted).apply {
                setPadding(0, dp(activity, 8), 0, 0)
            })
        }
        if (content != null) body.addView(content, lp(top = dp(activity, 12)))
        val maxH = (activity.resources.displayMetrics.heightPixels * 0.62f).toInt()
        card.addView(MaxHeightScrollView(activity, maxH).apply { addView(body) }, lp())
        if (actions.isNotEmpty()) card.addView(actionsRow(activity, dialog, actions, p), lp(top = dp(activity, 16)))
        showDialogView(dialog, card, activity, false)
        return dialog
    }

    fun confirm(
        activity: Activity,
        title: String,
        message: CharSequence,
        confirmLabel: String,
        danger: Boolean = false,
        onConfirm: () -> Unit,
    ) = dialog(
        activity,
        title,
        message,
        actions = listOf(
            Action(activity.getString(R.string.cancel)),
            Action(confirmLabel, primary = true, danger = danger, onClick = onConfirm),
        ),
    )

    fun bottomSheet(
        activity: Activity,
        title: String,
        content: View,
        actions: List<Action> = emptyList(),
    ): Dialog {
        val p = palette(activity)
        val dialog = baseDialog(activity)
        val top = dp(activity, 26).toFloat()
        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 10), dp(activity, 18), dp(activity, 16))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadii = floatArrayOf(top, top, top, top, 0f, 0f, 0f, 0f)
                setStroke(dp(activity, 1), p.ring)
            }
        }
        sheet.addView(
            View(activity).apply { background = shape(p.ring, dp(activity, 3)) },
            LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(activity, 10)
            },
        )
        sheet.addView(label(activity, title, p, 18f, bold = true).apply {
            setPadding(dp(activity, 4), 0, dp(activity, 4), dp(activity, 8))
        })
        val maxH = (activity.resources.displayMetrics.heightPixels * 0.72f).toInt()
        sheet.addView(MaxHeightScrollView(activity, maxH).apply { addView(content) }, lp())
        if (actions.isNotEmpty()) sheet.addView(actionsRow(activity, dialog, actions, p), lp(top = dp(activity, 14)))
        val base = dp(activity, 16)
        sheet.setOnApplyWindowInsetsListener { v, insets ->
            val b = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, base + b)
            insets
        }
        showDialogView(dialog, sheet, activity, true)
        return dialog
    }

    fun sheetRow(
        ctx: Context,
        p: Palette,
        text: String,
        iconRes: Int = 0,
        trailing: String? = null,
        selected: Boolean? = null,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(ctx, 50)
        setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
        background = ripple(if (selected == true) shape(p.emeraldSoft, dp(ctx, 14)) else null, p.emerald, dp(ctx, 14))
        if (iconRes != 0) {
            addView(icon(ctx, iconRes, if (selected == true) p.emerald else p.muted).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 14)
            })
        }
        addView(label(ctx, text, p, 15f, bold = selected == true), lp(0, WRAP_CONTENT, 1f))
        if (!trailing.isNullOrEmpty()) {
            addView(label(ctx, trailing, p, 13f, color = p.muted))
        }
        if (selected != null) {
            addView(icon(ctx, if (selected) R.drawable.ic_radio_on else R.drawable.ic_radio_off, if (selected) p.emerald else p.muted, 20).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = dp(ctx, 10)
            })
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun optionsSheet(activity: Activity, title: String, options: List<Option>): Dialog {
        val p = palette(activity)
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        lateinit var d: Dialog
        options.forEach { o ->
            col.addView(sheetRow(activity, p, o.label, o.icon, selected = o.selected) {
                d.dismiss()
                o.onClick()
            })
        }
        d = bottomSheet(activity, title, col)
        return d
    }
}
