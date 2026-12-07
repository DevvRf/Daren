package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Full-screen Drag editor. The zone preview is the only draggable target; it is not the runtime input control. */
class DragEditOverlay(
    context: Context,
    initial: DragSettings,
    private val onSave: (DragSettings) -> Unit,
    private val onCancel: () -> Unit
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val accent = GameSuiteTheme.color(context)
    private val textPrimary = Color.rgb(242, 246, 255)
    private val textMuted = Color.rgb(151, 164, 186)
    private val panelColor = Color.rgb(8, 13, 24)
    private var draft = initial.normalized()
    private lateinit var preview: ZonePreview
    private lateinit var positionValue: TextView
    private lateinit var strengthValue: TextView
    private lateinit var sizeValue: TextView
    private lateinit var opacityValue: TextView

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()
    private fun speedForStrength(level: Int): Int = 100 + level.coerceIn(1, 100) * 17

    init {
        isClickable = true
        isFocusable = false
        setBackgroundColor(Color.argb(142, 2, 5, 13))
        preview = ZonePreview(context, draft, accent, density) { x, y ->
            draft = draft.copy(centerX = x, centerY = y).normalized()
            updatePositionLabel()
        }
        addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        buildEditorPanel()
    }

    private fun rounded(fill: Int, stroke: Int, radiusDp: Int = 15): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = true
        }

    private fun buildEditorPanel() {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(13), dp(12), dp(13), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(15, 24, 39), panelColor, Color.rgb(5, 9, 17))
            ).apply {
                cornerRadius = dp(19).toFloat()
                setStroke(dp(1), Color.argb(205, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            elevation = dp(22).toFloat()
        }
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val panelWidth = min(dp(292), (screenWidth - dp(24)).coerceAtLeast(dp(220)))
        val panelHeight = min(dp(520), (screenHeight - dp(32)).coerceAtLeast(dp(360)))
        addView(panel, LayoutParams(panelWidth, panelHeight, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(12)
            topMargin = dp(14)
        })

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBlock = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(label("DRAG ENGINE", 15f, accent, true).apply { letterSpacing = .12f })
        titleBlock.addView(label("EDIT MODE  ·  CONFIGURATION", 8.5f, textMuted, true).apply {
            setPadding(0, dp(2), 0, 0)
            letterSpacing = .08f
        })
        header.addView(titleBlock, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(label("×", 25f, textPrimary, true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.argb(34, 255, 255, 255), Color.argb(100, 255, 255, 255), 30)
            setOnClickListener { onCancel() }
        }, LinearLayout.LayoutParams(dp(38), dp(34)))
        panel.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))

        val badge = label("◉  DRAG THE RING TO YOUR IN-GAME BUTTON", 8.5f, textMuted, true).apply {
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = rounded(Color.argb(30, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.argb(75, Color.red(accent), Color.green(accent), Color.blue(accent)), 9)
        }
        panel.addView(badge, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(9)
            bottomMargin = dp(9)
        })

        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            setPadding(0, 0, dp(3), 0)
        }
        val controls = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        controls.addView(label("ENGINE PARAMETERS", 9f, accent, true).apply {
            letterSpacing = .12f
            setPadding(dp(2), dp(2), 0, dp(5))
        })

        val strength = addSlider(
            controls,
            "STRENGTH · UPWARD SPEED",
            draft.strength - 1,
            99,
            "${draft.strength} · ~${speedForStrength(draft.strength)} px/s"
        ) { value ->
            draft = draft.copy(strength = value + 1).normalized()
            strengthValue.text = "${draft.strength} · ~${speedForStrength(draft.strength)} px/s"
            preview.updateSettings(draft)
        }
        strengthValue = strength.second

        val size = addSlider(controls, "ZONE SIZE", draft.sizeDp - 80, 420, "${draft.sizeDp} dp") { value ->
            draft = draft.copy(sizeDp = value + 80).normalized()
            sizeValue.text = "${draft.sizeDp} dp"
            preview.updateSettings(draft)
        }
        sizeValue = size.second

        val opacity = addSlider(controls, "VISUAL OPACITY", draft.opacityPercent, 100, "${draft.opacityPercent}%") { value ->
            draft = draft.copy(opacityPercent = value).normalized()
            opacityValue.text = "${draft.opacityPercent}%"
            preview.updateSettings(draft)
        }
        opacityValue = opacity.second

        controls.addView(label("ZONE POSITION", 9f, accent, true).apply {
            letterSpacing = .12f
            setPadding(dp(2), dp(9), 0, dp(3))
        })
        positionValue = label("X ${(draft.centerX * 100).toInt()}%   ·   Y ${(draft.centerY * 100).toInt()}%", 10f, textPrimary, true).apply {
            setPadding(dp(2), 0, 0, dp(7))
        }
        controls.addView(positionValue)
        controls.addView(label(
            "Strength controls the independent upward contact. The ring is a visual-only marker; touch passes through when the editor is closed.",
            9f, textMuted
        ).apply { setPadding(dp(2), dp(5), dp(2), dp(8)) })
        scroll.addView(controls)
        panel.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(actionButton("CANCEL", false) { onCancel() }, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
            rightMargin = dp(6)
        })
        actions.addView(actionButton("SAVE CONFIG", true) { onSave(draft.normalized()) }, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
            leftMargin = dp(6)
        })
        panel.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply {
            topMargin = dp(10)
        })

        panel.addView(label(
            if (draft.enabled) "RUNTIME STATUS · ON  — toggle in Quick Tools" else "RUNTIME STATUS · OFF  — toggle in Quick Tools",
            8f, textMuted, true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        })
    }

    private fun addSlider(
        parent: LinearLayout,
        title: String,
        initial: Int,
        maxValue: Int,
        initialText: String,
        onChanged: (Int) -> Unit
    ): Pair<SeekBar, TextView> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(5), dp(2), 0)
        }
        row.addView(label(title, 8.5f, textMuted, true), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val value = label(initialText, 10f, textPrimary, true).apply { gravity = Gravity.END }
        row.addView(value)
        parent.addView(row)
        val seek = SeekBar(context).apply {
            max = maxValue.coerceAtLeast(1)
            progress = initial.coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent)))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChanged(progress)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        parent.addView(seek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(35)))
        return seek to value
    }

    private fun actionButton(title: String, primary: Boolean, action: () -> Unit): TextView =
        label(title, 10f, if (primary) Color.WHITE else textPrimary, true).apply {
            gravity = Gravity.CENTER
            background = if (primary) rounded(
                Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)),
                accent, 10
            ) else rounded(Color.argb(26, 255, 255, 255), Color.argb(100, 255, 255, 255), 10)
            setOnClickListener { action() }
        }

    private fun updatePositionLabel() {
        if (::positionValue.isInitialized) {
            positionValue.text = "X ${(draft.centerX * 100).toInt()}%   ·   Y ${(draft.centerY * 100).toInt()}%"
        }
        if (::preview.isInitialized) preview.updateSettings(draft)
    }

    private class ZonePreview(
        context: Context,
        initial: DragSettings,
        private val accent: Int,
        private val density: Float,
        private val onMoved: (Float, Float) -> Unit
    ) : View(context) {
        private var settings = initial.normalized()
        private var dragging = false
        private var offsetX = 0f
        private var offsetY = 0f
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(20, 125, 170, 220)
            strokeWidth = max(1f, density * .55f)
        }
        private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(52, 185, 205, 235) }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * density }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * density }
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textSize = 8f * density
        }

        fun updateSettings(value: DragSettings) {
            settings = value.normalized()
            invalidate()
        }

        private fun centerX() = settings.centerX * width.coerceAtLeast(1)
        private fun centerY() = settings.centerY * height.coerceAtLeast(1)
        private fun radius(): Float {
            val minimum = 16f * density
            return (settings.sizeDp * density / 2f).coerceIn(minimum, max(minimum, max(width, height).toFloat()))
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val step = (42f * density).coerceAtLeast(18f)
            var x = 0f
            while (x < width) {
                canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
                x += step
            }
            var y = 0f
            while (y < height) {
                canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
                y += step
            }
            for (i in 0 until 48) {
                val sx = ((i * 83 + 29) % width.coerceAtLeast(1)).toFloat()
                val sy = ((i * 137 + 47) % height.coerceAtLeast(1)).toFloat()
                val r = if (i % 7 == 0) 1.5f * density else .8f * density
                canvas.drawCircle(sx, sy, r, starPaint)
            }

            val cx = centerX()
            val cy = centerY()
            val r = radius()
            val alpha = (settings.opacityPercent * 255f / 100f).toInt().coerceIn(0, 255)
            fillPaint.color = Color.argb((alpha * .12f).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
            ringPaint.color = Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent))
            innerPaint.color = Color.argb((alpha * .62f).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
            arrowPaint.color = Color.argb(alpha, 245, 248, 255)
            textPaint.color = Color.argb(alpha, 245, 248, 255)

            canvas.drawCircle(cx, cy, r, fillPaint)
            canvas.drawCircle(cx, cy, r, ringPaint)
            canvas.drawCircle(cx, cy, r * .70f, innerPaint)
            canvas.drawCircle(cx, cy, r * .10f, innerPaint)
            val tick = (r * .20f).coerceAtLeast(5f * density)
            canvas.drawLine(cx - tick, cy, cx - tick * .55f, cy, innerPaint)
            canvas.drawLine(cx + tick * .55f, cy, cx + tick, cy, innerPaint)
            canvas.drawLine(cx, cy - tick, cx, cy - tick * .55f, innerPaint)
            canvas.drawLine(cx, cy + tick * .55f, cx, cy + tick, innerPaint)
            canvas.drawLine(cx, cy - r * .30f, cx, cy - r * .06f, arrowPaint)
            canvas.drawLine(cx, cy - r * .30f, cx - r * .10f, cy - r * .18f, arrowPaint)
            canvas.drawLine(cx, cy - r * .30f, cx + r * .10f, cy - r * .18f, arrowPaint)
            canvas.drawText("DRAG ZONE", cx, cy + r * .48f, textPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val distance = hypot(event.x - centerX(), event.y - centerY())
                    dragging = distance <= radius() + 22f * density
                    if (dragging) {
                        offsetX = centerX() - event.x
                        offsetY = centerY() - event.y
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging && width > 0 && height > 0) {
                        val cx = (event.x + offsetX).coerceIn(1f, width.toFloat() - 1f)
                        val cy = (event.y + offsetY).coerceIn(1f, height.toFloat() - 1f)
                        onMoved((cx / width).coerceIn(.02f, .98f), (cy / height).coerceIn(.02f, .98f))
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    return true
                }
            }
            return true
        }
    }
}
