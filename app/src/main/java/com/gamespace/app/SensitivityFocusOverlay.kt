package com.gamespace.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.hypot

/** Focus editor: a plain movable indicator and a separately draggable Opacity/Size panel. */
class SensitivityFocusOverlay(
    context: Context,
    initial: SensitivitySettings,
    private val onFinish: (SensitivitySettings?) -> Unit
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val accent = GameSuiteTheme.color(context)
    private val onAccent = if ((Color.red(accent) * 299 + Color.green(accent) * 587 + Color.blue(accent) * 114) / 1000 > 150) Color.rgb(12, 14, 18) else Color.WHITE
    private val surface = mix(Color.rgb(8, 10, 16), accent, 0.17f)
    private val surfaceRaised = mix(Color.rgb(13, 16, 24), accent, 0.23f)
    private val textPrimary = Color.rgb(245, 247, 252)
    private val textMuted = mix(Color.rgb(158, 166, 180), accent, 0.20f)
    private var draft = initial.normalized()
    private lateinit var bubble: FocusBubbleView
    private lateinit var opacityValue: TextView
    private lateinit var sizeValue: TextView
    private lateinit var controlsPanel: LinearLayout

    init {
        isClickable = true
        setBackgroundColor(Color.argb(158, Color.red(surface), Color.green(surface), Color.blue(surface)))
        build()
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun mix(base: Int, overlay: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(base) * (1f - t) + Color.red(overlay) * t).toInt(),
            (Color.green(base) * (1f - t) + Color.green(overlay) * t).toInt(),
            (Color.blue(base) * (1f - t) + Color.blue(overlay) * t).toInt()
        )
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(
        alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color)
    )

    private fun panelBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(16).toFloat()
        setColor(surfaceRaised)
        setStroke(dp(1), withAlpha(accent, 220))
    }

    private fun build() {
        removeAllViews()
        bubble = FocusBubbleView(context, draft, accent).apply {
            onGeometryChanged = { x, y -> draft = draft.copy(focusCx = x, focusCy = y) }
        }
        addView(bubble, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        controlsPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = panelBackground()
            elevation = dp(14).toFloat()
        }
        val controlWidth = minOf(dp(276), (resources.displayMetrics.widthPixels * .78f).toInt())
        val params = LayoutParams(controlWidth, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(12), dp(14))
        }
        addView(controlsPanel, params)

        // This header is the only drag handle for the settings panel. The focus bubble
        // remains untouched while the panel is moved around the screen.
        val dragHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(1), dp(2), dp(9))
            isClickable = true
            contentDescription = "Geser panel pengaturan Opacity dan Size"
        }
        val titleBlock = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(TextView(context).apply {
            text = "AREA FOKUS"
            textSize = 12f
            setTextColor(textPrimary)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        })
        titleBlock.addView(TextView(context).apply {
            text = "Opacity & Size"
            textSize = 10f
            setTextColor(textMuted)
        })
        dragHeader.addView(titleBlock, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        dragHeader.addView(TextView(context).apply {
            text = "⠿  GESER"
            textSize = 10f
            setTextColor(accent)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(7), dp(9), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(withAlpha(accent, 34))
                setStroke(dp(1), withAlpha(accent, 125))
            }
        })
        controlsPanel.addView(dragHeader, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))
        installPanelDrag(dragHeader)

        val opacityHeader = headerRow("Opacity", "${(draft.focusOpacity * 100).toInt()}%")
        opacityValue = opacityHeader.second
        controlsPanel.addView(opacityHeader.first)
        val opacitySeek = slider(100, (draft.focusOpacity * 100).toInt()) { progress ->
            draft = draft.copy(focusOpacity = progress.coerceIn(10, 100) / 100f)
            opacityValue.text = "${(draft.focusOpacity * 100).toInt()}%"
            bubble.updateSettings(draft)
        }
        controlsPanel.addView(opacitySeek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val maxSize = (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * .48f).toInt().coerceAtLeast(40)
        val sizeHeader = headerRow("Size", "${draft.focusRadius}px")
        sizeValue = sizeHeader.second
        controlsPanel.addView(sizeHeader.first)
        val sizeSeek = slider(maxSize, draft.focusRadius.coerceIn(20, maxSize)) { progress ->
            draft = draft.copy(focusRadius = progress.coerceIn(20, maxSize))
            sizeValue.text = "${draft.focusRadius}px"
            bubble.updateSettings(draft)
        }
        controlsPanel.addView(sizeSeek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(action("BATAL", false) { onFinish(null) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(6) })
        actions.addView(action("SIMPAN", true) {
            draft = draft.copy(
                focusCx = bubble.centerXValue.toInt(),
                focusCy = bubble.centerYValue.toInt(),
                focusRadius = bubble.radiusValue.toInt(),
                focusOpacity = bubble.opacityValue
            ).normalized()
            onFinish(draft)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        controlsPanel.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(7) })
    }

    private fun installPanelDrag(handle: View) {
        var startRawX = 0f
        var startRawY = 0f
        var startLeft = 0f
        var startTop = 0f
        var moved = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startLeft = controlsPanel.left.toFloat()
                    startTop = controlsPanel.top.toFloat()
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startRawX
                    val dy = event.rawY - startRawY
                    if (!moved && hypot(dx, dy) >= dp(3)) moved = true
                    if (moved && width > 0 && height > 0) {
                        val maxLeft = (width - controlsPanel.width).coerceAtLeast(0)
                        val maxTop = (height - controlsPanel.height).coerceAtLeast(0)
                        val nextLeft = (startLeft + dx).toInt().coerceIn(0, maxLeft)
                        val nextTop = (startTop + dy).toInt().coerceIn(0, maxTop)
                        val lp = controlsPanel.layoutParams as LayoutParams
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.leftMargin = nextLeft
                        lp.topMargin = nextTop
                        lp.rightMargin = 0
                        lp.bottomMargin = 0
                        controlsPanel.layoutParams = lp
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun headerRow(title: String, value: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val left = TextView(context).apply {
            text = title
            textSize = 11f
            setTextColor(textPrimary)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val right = TextView(context).apply {
            text = value
            textSize = 11f
            setTextColor(accent)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.END
        }
        row.addView(left, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(right)
        return row to right
    }

    private fun slider(max: Int, start: Int, changed: (Int) -> Unit): SeekBar = SeekBar(context).apply {
        this.max = max.coerceAtLeast(1)
        progress = start.coerceIn(0, this.max)
        progressTintList = ColorStateList.valueOf(accent)
        thumbTintList = ColorStateList.valueOf(onAccent)
        progressBackgroundTintList = ColorStateList.valueOf(withAlpha(accent, 75))
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (fromUser) changed(value)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
    }

    private fun action(title: String, primary: Boolean, callback: () -> Unit): TextView = TextView(context).apply {
        text = title
        textSize = 10f
        gravity = Gravity.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(if (primary) onAccent else textPrimary)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(9).toFloat()
            setColor(if (primary) accent else surface)
            setStroke(dp(1), if (primary) accent else withAlpha(accent, 140))
        }
        isClickable = true
        setOnClickListener { callback() }
    }

    /** Only the circle itself can start a drag. Touching elsewhere never teleports it. */
    private class FocusBubbleView(context: Context, settings: SensitivitySettings, accent: Int) : View(context) {
        private val density = resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
        }
        private var centerX = settings.focusCx.toFloat()
        private var centerY = settings.focusCy.toFloat()
        private var radius = settings.focusRadius.toFloat()
        private var opacity = settings.focusOpacity
        private var dragging = false
        private var offsetX = 0f
        private var offsetY = 0f
        var onGeometryChanged: ((Int, Int) -> Unit)? = null
        val centerXValue: Float get() = centerX
        val centerYValue: Float get() = centerY
        val radiusValue: Float get() = radius
        val opacityValue: Float get() = opacity

        init {
            isClickable = true
            updateSettings(settings)
        }

        fun updateSettings(settings: SensitivitySettings) {
            radius = settings.focusRadius.toFloat()
            opacity = settings.focusOpacity.coerceIn(0.10f, 1f)
            clampCenterIfMeasured()
            fill.alpha = (255f * opacity * .14f).toInt().coerceIn(1, 255)
            stroke.alpha = (255f * opacity).toInt().coerceIn(20, 255)
            invalidate()
        }

        private fun clampCenterIfMeasured() {
            if (width <= 0 || height <= 0) return
            centerX = centerX.coerceIn(radius, (width - radius).coerceAtLeast(radius))
            centerY = centerY.coerceIn(radius, (height - radius).coerceAtLeast(radius))
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            clampCenterIfMeasured()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // The focus bubble itself has no icon, label, or handle; the panel drag handle is separate.
            canvas.drawCircle(centerX, centerY, radius, fill)
            canvas.drawCircle(centerX, centerY, radius, stroke)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val distance = hypot(event.x - centerX, event.y - centerY)
                    dragging = distance <= radius + 18f * density
                    if (dragging) {
                        offsetX = centerX - event.x
                        offsetY = centerY - event.y
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        centerX = (event.x + offsetX).coerceIn(radius, (width - radius).coerceAtLeast(radius))
                        centerY = (event.y + offsetY).coerceIn(radius, (height - radius).coerceAtLeast(radius))
                        onGeometryChanged?.invoke(centerX.toInt(), centerY.toInt())
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDragging = dragging
                    dragging = false
                    if (wasDragging) performClick()
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
