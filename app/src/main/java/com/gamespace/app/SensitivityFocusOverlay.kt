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

/** Focus editor: a plain movable indicator plus only Opacity and Size controls. */
class SensitivityFocusOverlay(
    context: Context,
    initial: SensitivitySettings,
    private val onFinish: (SensitivitySettings?) -> Unit
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private var draft = initial.normalized()
    private lateinit var bubble: FocusBubbleView
    private lateinit var opacityValue: TextView
    private lateinit var sizeValue: TextView
    private lateinit var opacitySeek: SeekBar
    private lateinit var sizeSeek: SeekBar

    init {
        isClickable = true
        setBackgroundColor(0x77030B13)
        build()
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun build() {
        removeAllViews()
        bubble = FocusBubbleView(context, draft).apply {
            onGeometryChanged = { x, y -> draft = draft.copy(focusCx = x, focusCy = y) }
        }
        addView(bubble, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(0xEE0A2035.toInt())
                setStroke(dp(1), 0xFF69D7FA.toInt())
            }
            elevation = dp(12).toFloat()
        }
        val controlWidth = minOf(dp(264), (resources.displayMetrics.widthPixels * .72f).toInt())
        val params = LayoutParams(controlWidth, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(12), dp(14))
        }
        addView(controls, params)

        val opacityHeader = headerRow("Opacity", "${(draft.focusOpacity * 100).toInt()}%")
        opacityValue = opacityHeader.second
        controls.addView(opacityHeader.first)
        opacitySeek = slider(100, (draft.focusOpacity * 100).toInt()) { progress ->
            draft = draft.copy(focusOpacity = (progress.coerceIn(10, 100) / 100f))
            opacityValue.text = "${(draft.focusOpacity * 100).toInt()}%"
            bubble.updateSettings(draft)
        }
        controls.addView(opacitySeek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))

        val maxSize = (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * .48f).toInt().coerceAtLeast(40)
        val sizeHeader = headerRow("Size", "${draft.focusRadius}px")
        sizeValue = sizeHeader.second
        controls.addView(sizeHeader.first)
        sizeSeek = slider(maxSize, draft.focusRadius.coerceIn(20, maxSize)) { progress ->
            draft = draft.copy(focusRadius = progress.coerceIn(20, maxSize))
            sizeValue.text = "${draft.focusRadius}px"
            bubble.updateSettings(draft)
        }
        controls.addView(sizeSeek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(action("BATAL", false) { onFinish(null) }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(6) })
        actions.addView(action("SIMPAN", true) {
            draft = draft.copy(
                focusCx = bubble.centerXValue.toInt(),
                focusCy = bubble.centerYValue.toInt(),
                focusRadius = bubble.radiusValue.toInt(),
                focusOpacity = bubble.opacityValue
            ).normalized()
            onFinish(draft)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        controls.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(5) })
    }

    private fun headerRow(title: String, value: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val left = TextView(context).apply {
            text = title
            textSize = 11f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val right = TextView(context).apply {
            text = value
            textSize = 11f
            setTextColor(0xFF7CE1FF.toInt())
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
        progressTintList = ColorStateList.valueOf(0xFF7CE1FF.toInt())
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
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
        setTextColor(if (primary) 0xFF042033.toInt() else Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(if (primary) 0xFF7CE1FF.toInt() else 0xFF15364F.toInt())
            setStroke(dp(1), if (primary) 0xFF7CE1FF.toInt() else 0xFF558BA6.toInt())
        }
        isClickable = true
        setOnClickListener { callback() }
    }

    /** Only the circle itself can start a drag. Touching an empty screen position never teleports it. */
    private class FocusBubbleView(context: Context, settings: SensitivitySettings) : View(context) {
        private val density = resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x227CE1FF }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF7CE1FF.toInt()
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
            // The focus bubble is intentionally plain: one circle, no icon, label, or handle.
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
                    dragging = false
                    performClick()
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
