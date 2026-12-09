package com.gamespace.app

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.min

/** Standalone editor instance for one independently stored touch profile. */
class TouchFeatureAdvancedOverlay(
    context: android.content.Context,
    private val feature: TouchFeatureKind,
    initial: TouchProfileSettings,
    private val onDismiss: () -> Unit,
    private val onSave: (TouchProfileSettings) -> Unit
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val accent = GameSuiteTheme.color(context)
    private val white = Color.rgb(244, 247, 252)
    private val muted = Color.rgb(151, 161, 176)
    private val surface = Color.rgb(11, 15, 23)
    private val card = Color.rgb(19, 25, 36)
    private var draft = initial.normalized()
    private var preview: TouchZonePreviewView? = null
    private var positionLabel: TextView? = null

    private fun dp(value: Int) = (value * density + 0.5f).toInt()
    private fun rounded(fill: Int, stroke: Int = Color.TRANSPARENT, radius: Int = 14) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }
    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = true
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
    private fun withAlpha(color: Int, alpha: Int) = Color.argb(
        alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color)
    )
    private fun syncPreview() { preview?.update(draft) }

    init {
        isClickable = true
        isFocusable = false
        setBackgroundColor(Color.argb(205, 3, 5, 10))
        render()
    }

    private fun render() {
        removeAllViews()
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(25, 32, 45), surface)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(2), accent)
            }
            elevation = dp(26).toFloat()
        }
        addView(shell, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(12), dp(10), dp(12), dp(10))
        })

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(label("GAME SUITE  /  ADVANCED TOOLS", 9f, accent, true))
        heading.addView(label(feature.title, 20f, white, true).apply { setPadding(0, dp(3), 0, dp(2)) })
        heading.addView(label(feature.subtitle, 10f, muted))
        top.addView(heading, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        top.addView(label("×", 28f, white, true).apply {
            gravity = Gravity.CENTER
            background = rounded(card, Color.rgb(62, 72, 88), 12)
            setPadding(dp(13), dp(2), dp(13), dp(2))
            isClickable = true
            isFocusable = true
            contentDescription = "Close editor"
            setOnClickListener { onDismiss() }
        })
        shell.addView(top, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }

        val stateCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(10), dp(10))
            background = rounded(card, withAlpha(accent, 125))
        }
        val stateText = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        stateText.addView(label("FEATURE POWER", 9f, accent, true))
        stateText.addView(label("Enable this profile independently", 11f, white, true))
        stateCard.addView(stateText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        stateCard.addView(Switch(context).apply {
            showText = false
            isChecked = draft.enabled
            thumbTintList = ColorStateList.valueOf(if (draft.enabled) accent else muted)
            trackTintList = ColorStateList.valueOf(if (draft.enabled) withAlpha(accent, 150) else withAlpha(muted, 95))
            setOnCheckedChangeListener { _, checked ->
                draft = draft.copy(enabled = checked)
                syncPreview()
            }
        }, LinearLayout.LayoutParams(dp(50), dp(34)))
        body.addView(stateCard)

        body.addView(label("BUBBLE EDIT MODE", 10f, accent, true).apply {
            setPadding(dp(2), dp(14), 0, dp(5))
        })
        body.addView(label(
            "Geser lingkaran untuk mengatur posisi area sentuh. Profil ini tidak mengubah posisi fitur lain.",
            10f, muted
        ).apply { setPadding(dp(2), 0, 0, dp(8)) })

        preview = TouchZonePreviewView(context, draft, accent, density) { x, y ->
            draft = draft.copy(centerX = x, centerY = y).normalized()
            positionLabel?.text = positionText()
        }
        body.addView(preview, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(210)))

        body.addView(label("PROFILE PARAMETERS", 10f, accent, true).apply {
            setPadding(dp(2), dp(14), 0, dp(8))
        })
        addSlider(body, "STRENGTH", 99, draft.strength - 1, { "${it + 1}%" }) {
            draft = draft.copy(strength = it + 1); syncPreview()
        }
        addSlider(body, "CIRCLE SIZE", 140, draft.size - 80, { "${it + 80} dp" }) {
            draft = draft.copy(size = it + 80); syncPreview()
        }
        addSlider(body, "OPACITY", 20, draft.opacity / 5, { "${it * 5}%" }) {
            draft = draft.copy(opacity = it * 5); syncPreview()
        }
        if (feature == TouchFeatureKind.STABLE_AIM) {
            addSlider(body, "START DELAY", 50, draft.delayMs / 10, { "${it * 10} ms" }) {
                draft = draft.copy(delayMs = it * 10); syncPreview()
            }
        }

        positionLabel = label(positionText(), 9f, muted, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(9), dp(4), dp(8))
        }
        body.addView(positionLabel)
        scroll.addView(body)
        shell.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        footer.addView(actionButton("CANCEL", false) { onDismiss() },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(7) })
        footer.addView(actionButton("SAVE PROFILE", true) { onSave(draft.normalized()) },
            LinearLayout.LayoutParams(0, dp(44), 1f))
        shell.addView(footer)
    }

    private fun positionText() =
        "BUBBLE POSITION  ·  X ${(draft.centerX * 100).toInt()}%  /  Y ${(draft.centerY * 100).toInt()}%"

    private fun addSlider(
        parent: LinearLayout,
        title: String,
        maximum: Int,
        initial: Int,
        display: (Int) -> String,
        changed: (Int) -> Unit
    ) {
        val section = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), dp(8), dp(11), dp(7))
            background = rounded(card, Color.rgb(48, 58, 75), 12)
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val value = label(display(initial), 11f, accent, true)
        row.addView(label(title, 10f, white, true), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(value)
        section.addView(row)
        section.addView(SeekBar(context).apply {
            max = maximum
            progress = initial.coerceIn(0, maximum)
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(accent, 75))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    value.text = display(progress)
                    if (fromUser) changed(progress)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))
        parent.addView(section, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(7)
        })
    }

    private fun actionButton(title: String, primary: Boolean, action: () -> Unit) =
        TextView(context).apply {
            text = title
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(if (primary) Color.BLACK else white)
            background = rounded(if (primary) accent else card, if (primary) accent else Color.rgb(67, 77, 94), 12)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private class TouchZonePreviewView(
        context: android.content.Context,
        initial: TouchProfileSettings,
        private val accent: Int,
        private val density: Float,
        private val onPositionChanged: (Float, Float) -> Unit
    ) : View(context) {
        private var profile = initial.normalized()
        private var dragging = false
        private var offsetX = 0f
        private var offsetY = 0f
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        fun update(value: TouchProfileSettings) {
            profile = value.normalized()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            fill.shader = LinearGradient(0f, 0f, w, h, Color.rgb(21, 31, 44), Color.rgb(7, 11, 18), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(RectF(0f, 0f, w, h), 16f * density, 16f * density, fill)
            fill.shader = null
            line.style = Paint.Style.STROKE
            line.strokeWidth = density
            line.color = Color.argb(28, 220, 230, 245)
            for (i in 1..5) {
                val x = w * i / 6f
                val y = h * i / 6f
                canvas.drawLine(x, 0f, x, h, line)
                canvas.drawLine(0f, y, w, y, line)
            }
            val cx = profile.centerX * w
            val cy = profile.centerY * h
            val radius = min(profile.size * density / 2f, min(w, h) * .43f)
            fill.color = Color.argb((profile.opacity * 0.55f).toInt().coerceIn(0, 255), Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawCircle(cx, cy, radius, fill)
            line.color = accent
            line.strokeWidth = 2f * density
            canvas.drawCircle(cx, cy, radius, line)
            line.strokeWidth = density
            line.color = Color.WHITE
            canvas.drawLine(cx - 14f * density, cy, cx + 14f * density, cy, line)
            canvas.drawLine(cx, cy - 14f * density, cx, cy + 14f * density, line)
            fill.color = accent
            canvas.drawCircle(cx, cy, 5f * density, fill)
            text.color = Color.WHITE
            canvas.drawText(if (profile.enabled) "PROFILE ON" else "PROFILE OFF", 12f * density, 20f * density, text)
            text.color = Color.argb(190, 235, 240, 250)
            canvas.drawText("MOVE ZONE", 12f * density, h - 10f * density, text)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val cx = profile.centerX * width.coerceAtLeast(1)
            val cy = profile.centerY * height.coerceAtLeast(1)
            val radius = min(profile.size * density / 2f, min(width, height) * .43f)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (hypot(event.x - cx, event.y - cy) > radius + 24f * density) return false
                    dragging = true
                    offsetX = cx - event.x
                    offsetY = cy - event.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return false
                    val x = ((event.x + offsetX) / width.coerceAtLeast(1)).coerceIn(0.02f, 0.98f)
                    val y = ((event.y + offsetY) / height.coerceAtLeast(1)).coerceIn(0.02f, 0.98f)
                    profile = profile.copy(centerX = x, centerY = y)
                    onPositionChanged(x, y)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDragging = dragging
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return wasDragging
                }
            }
            return dragging
        }
    }
}
