package com.gamespace.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import kotlin.math.min

/** Redline Focus workspace. Focus is the only supported area mode. */
class SensitivityAdvancedOverlay(
    context: Context,
    initial: SensitivitySettings,
    private val onDismiss: () -> Unit,
    private val onSave: (SensitivitySettings) -> Unit,
    private val onEditFocus: (SensitivitySettings) -> Unit
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private var draft = initial.normalized().copy(mode = "focus")
    private var preview: FocusPreview? = null
    private var status: TextView? = null
    private val red = Color.rgb(255, 42, 78)
    private val redHot = Color.rgb(255, 96, 122)
    private val white = Color.rgb(247, 244, 247)
    private val muted = Color.rgb(151, 132, 145)
    private val panel = Color.rgb(16, 8, 14)
    private val card = Color.rgb(24, 10, 18)
    private val backgroundColor = Color.rgb(7, 6, 11)

    init {
        isClickable = true
        setBackgroundColor(Color.argb(226, 4, 3, 7))
        render()
    }

    fun updateDraft(settings: SensitivitySettings) {
        draft = settings.normalized().copy(mode = "focus")
        render()
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()
    private fun alpha(color: Int, amount: Int) =
        Color.argb(amount.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun rounded(fill: Int, line: Int = alpha(red, 90), radius: Int = 13) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            setStroke(dp(1), line)
        }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }

    private fun render() {
        removeAllViews()
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(35, 8, 19), backgroundColor)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), alpha(red, 225))
            }
            elevation = dp(26).toFloat()
        }
        addView(shell, LayoutParams(-1, -1).apply {
            setMargins(dp(12), dp(12), dp(12), dp(12))
        })

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("CUBEREACTOR", 9f, redHot, true).apply { letterSpacing = 0.20f })
        brand.addView(label("REDLINE  /  FOCUS CORE", 16f, white, true).apply {
            letterSpacing = 0.04f
            setPadding(0, dp(3), 0, 0)
        })
        brand.addView(label("PRECISION TOUCH CONTROL  ·  X/Y LIMIT 2.00×", 7.5f, muted, true).apply {
            letterSpacing = 0.06f
            setPadding(0, dp(4), 0, 0)
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        status = label(if (draft.enabled) "CORE ON" else "CORE OFF", 8f, if (draft.enabled) redHot else muted, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rounded(alpha(red, 25), alpha(red, 155), 20)
        }
        header.addView(status)
        header.addView(label("×", 25f, white, true).apply {
            gravity = Gravity.CENTER
            background = rounded(card, alpha(red, 170), 10)
            isClickable = true
            contentDescription = "Tutup Sensitivity"
            setOnClickListener { onDismiss() }
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { leftMargin = dp(8) })
        shell.addView(header, LinearLayout.LayoutParams(-1, dp(54)))

        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val stack = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(8))
        }
        scroll.addView(stack)
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val previewCard = sectionCard()
        previewCard.addView(sectionHeading("FOCUS FIELD", "LIVE AREA PREVIEW"))
        val scope = FocusPreview(context, draft, redHot).apply {
            background = rounded(Color.rgb(8, 7, 12), alpha(red, 125), 12)
        }
        preview = scope
        previewCard.addView(scope, LinearLayout.LayoutParams(-1, dp(164)).apply { topMargin = dp(10) })
        previewCard.addView(label("Only the highlighted circle receives the Sensitivity profile.", 8.5f, muted).apply {
            setPadding(dp(2), dp(8), dp(2), 0)
        })
        stack.addView(previewCard, fullWidth())

        val enableCard = sectionCard()
        val enableRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val enableCopy = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        enableCopy.addView(label("SENSITIVITY CORE", 10f, white, true))
        enableCopy.addView(label("Apply Focus response during an active game session.", 8.5f, muted).apply {
            setPadding(0, dp(4), 0, 0)
        })
        enableRow.addView(enableCopy, LinearLayout.LayoutParams(0, -2, 1f))
        enableRow.addView(Switch(context).apply {
            showText = false
            isChecked = draft.enabled
            thumbTintList = ColorStateList.valueOf(if (draft.enabled) redHot else muted)
            trackTintList = ColorStateList.valueOf(if (draft.enabled) alpha(red, 165) else alpha(muted, 95))
            setOnCheckedChangeListener { _, checked ->
                draft = draft.copy(enabled = checked, mode = "focus")
                status?.text = if (checked) "CORE ON" else "CORE OFF"
                status?.setTextColor(if (checked) redHot else muted)
            }
        }, LinearLayout.LayoutParams(dp(52), dp(36)))
        enableCard.addView(enableRow)
        stack.addView(enableCard, fullWidth(9))

        val scaleCard = sectionCard()
        scaleCard.addView(sectionHeading("RESPONSE SCALE", "CONTROL PRECISION"))
        addScaleControl(scaleCard, "Y", "VERTICAL RESPONSE", draft.sy) {
            draft = draft.copy(sy = it, mode = "focus")
            preview?.invalidate()
        }
        addScaleControl(scaleCard, "X", "HORIZONTAL RESPONSE", draft.sx) {
            draft = draft.copy(sx = it, mode = "focus")
            preview?.invalidate()
        }
        scaleCard.addView(label("Range 0.50× – 2.00×  ·  step 0.01×", 8f, muted).apply {
            setPadding(dp(2), dp(3), 0, 0)
        })
        stack.addView(scaleCard, fullWidth(9))

        val responseCard = sectionCard()
        responseCard.addView(sectionHeading("RESPONSE FILTER", "OPTIONAL INPUT TUNING"))
        addSwitchRow(responseCard, "Touch Acceleration", "Adapt response to movement speed.", draft.acceleration) {
            draft = draft.copy(acceleration = it, mode = "focus")
        }
        addSmoothing(responseCard)
        stack.addView(responseCard, fullWidth(9))

        val focusCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(13), dp(12), dp(13))
            background = rounded(card, alpha(red, 180), 13)
            isClickable = true
            isFocusable = true
            setOnClickListener { onEditFocus(draft.normalized().copy(mode = "focus")) }
        }
        val focusCopy = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        focusCopy.addView(label("EDIT FOCUS AREA", 10f, white, true))
        focusCopy.addView(label("Move the circle and tune its size / opacity.", 8.5f, muted).apply {
            setPadding(0, dp(4), 0, 0)
        })
        focusCard.addView(focusCopy, LinearLayout.LayoutParams(0, -2, 1f))
        focusCard.addView(label("›", 24f, redHot, true))
        stack.addView(focusCard, fullWidth(9))

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        footer.addView(action("CANCEL", false) { onDismiss() },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(7) })
        footer.addView(action("SAVE CONFIGURATION", true) {
            onSave(draft.normalized().copy(mode = "focus"))
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        shell.addView(footer, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(9) })
    }

    private fun sectionCard() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = rounded(panel, alpha(red, 75), 15)
    }

    private fun sectionHeading(title: String, subtitle: String) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(label(title, 9f, redHot, true).apply { letterSpacing = 0.10f },
            LinearLayout.LayoutParams(0, -2, 1f))
        addView(label(subtitle, 7f, muted, true))
    }

    private fun fullWidth(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun addScaleControl(parent: LinearLayout, axis: String, title: String, initial: Float, changed: (Float) -> Unit) {
        val block = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(8))
            background = rounded(card, alpha(red, 75), 11)
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(label("$axis  /  $title", 8.5f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        val value = label(formatScale(initial), 19f, white, true)
        row.addView(value)
        block.addView(row)
        block.addView(SeekBar(context).apply {
            max = 150
            progress = ((initial.coerceIn(0.5f, 2f) - 0.5f) * 100f).toInt().coerceIn(0, 150)
            progressTintList = ColorStateList.valueOf(red)
            thumbTintList = ColorStateList.valueOf(redHot)
            progressBackgroundTintList = ColorStateList.valueOf(alpha(red, 70))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val v = (0.5f + progress.coerceIn(0, 150) / 100f).coerceIn(0.5f, 2f)
                    value.text = formatScale(v)
                    changed(v)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(3) })
        val ends = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        ends.addView(label("0.50×", 7.5f, muted), LinearLayout.LayoutParams(0, -2, 1f))
        ends.addView(label("2.00×", 7.5f, muted))
        block.addView(ends)
        parent.addView(block, fullWidth(8))
    }

    private fun addSwitchRow(parent: LinearLayout, title: String, hint: String, checked: Boolean, changed: (Boolean) -> Unit) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(9), dp(5), dp(9))
            background = rounded(card, alpha(red, 65), 10)
        }
        val copy = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(label(title, 9.5f, white, true))
        copy.addView(label(hint, 8f, muted).apply { setPadding(0, dp(3), 0, 0) })
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Switch(context).apply {
            showText = false
            isChecked = checked
            thumbTintList = ColorStateList.valueOf(if (checked) redHot else muted)
            trackTintList = ColorStateList.valueOf(if (checked) alpha(red, 165) else alpha(muted, 95))
            setOnCheckedChangeListener { _, value -> changed(value) }
        }, LinearLayout.LayoutParams(dp(50), dp(34)))
        parent.addView(row, fullWidth(9))
    }

    private fun addSmoothing(parent: LinearLayout) {
        val block = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(9), dp(9), dp(7))
            background = rounded(card, alpha(red, 65), 10)
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(label("Smoothing", 9.5f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        val value = label(if (draft.smoothing == 0) "OFF" else "${draft.smoothing}%", 13f, redHot, true)
        row.addView(value)
        block.addView(row)
        block.addView(label("Stabilize abrupt changes in the touch path.", 8f, muted).apply {
            setPadding(0, dp(3), 0, 0)
        })
        block.addView(SeekBar(context).apply {
            max = 100
            progress = draft.smoothing.coerceIn(0, 100)
            progressTintList = ColorStateList.valueOf(red)
            thumbTintList = ColorStateList.valueOf(redHot)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    draft = draft.copy(smoothing = progress, mode = "focus")
                    value.text = if (progress == 0) "OFF" else "${progress}%"
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }, LinearLayout.LayoutParams(-1, dp(36)))
        parent.addView(block, fullWidth(9))
    }

    private fun action(title: String, primary: Boolean, click: () -> Unit) =
        label(title, 9.5f, white, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            background = rounded(if (primary) Color.rgb(164, 13, 43) else card,
                if (primary) redHot else alpha(red, 145), 10)
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
        }

    private fun formatScale(value: Float) = String.format(Locale.US, "%.2f×", value.coerceIn(0.5f, 2f))

    private class FocusPreview(context: Context, private val settings: SensitivitySettings, accent: Int) : View(context) {
        private val density = resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 255, 47, 80)
            strokeWidth = density
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * density
        }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val center = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 132, 151)
            textSize = 8f * density
            typeface = Typeface.DEFAULT_BOLD
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            fill.shader = RadialGradient(w * .5f, h * .48f, min(w, h) * .78f,
                intArrayOf(Color.rgb(42, 8, 19), Color.rgb(8, 7, 12)), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
            val step = 24f * density
            var x = 0f
            while (x < w) { canvas.drawLine(x, 0f, x, h, grid); x += step }
            var y = 0f
            while (y < h) { canvas.drawLine(0f, y, w, y, grid); y += step }
            val cx = (settings.focusCx.toFloat() / settings.screenW.coerceAtLeast(1) * w).coerceIn(0f, w)
            val cy = (settings.focusCy.toFloat() / settings.screenH.coerceAtLeast(1) * h).coerceIn(0f, h)
            val radius = (settings.focusRadius.toFloat() / settings.screenW.coerceAtLeast(1) * w)
                .coerceIn(8f * density, min(w, h) * .42f)
            glow.shader = RadialGradient(cx, cy, radius * 1.55f,
                intArrayOf(Color.argb(70, 255, 30, 70), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, radius * 1.55f, glow)
            glow.shader = null
            fill.color = Color.argb((settings.focusOpacity * 42).toInt(), 255, 30, 68)
            canvas.drawCircle(cx, cy, radius, fill)
            ring.alpha = (settings.focusOpacity * 255).toInt().coerceIn(30, 255)
            canvas.drawCircle(cx, cy, radius, ring)
            canvas.drawCircle(cx, cy, 3f * density, center)
            canvas.drawText("FOCUS ZONE", 10f * density, 17f * density, caption)
        }
    }
}
