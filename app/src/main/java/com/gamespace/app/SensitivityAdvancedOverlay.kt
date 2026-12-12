package com.gamespace.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import kotlin.math.max

// Top-level color mixer is also available to the nested FocusPreviewView.
private fun mixSensitivityColors(base: Int, overlay: Int, amount: Float): Int {
    val t = amount.coerceIn(0f, 1f)
    return Color.rgb(
        (Color.red(base) * (1f - t) + Color.red(overlay) * t).toInt(),
        (Color.green(base) * (1f - t) + Color.green(overlay) * t).toInt(),
        (Color.blue(base) * (1f - t) + Color.blue(overlay) * t).toInt()
    )
}

/** Full-screen Sensitivity workspace with a live preview and dedicated response controls. */
class SensitivityAdvancedOverlay(
    context: Context,
    initial: SensitivitySettings,
    private val onDismiss: () -> Unit,
    private val onSave: (SensitivitySettings) -> Unit,
    private val onEditFocus: (SensitivitySettings) -> Unit
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private var draft = initial.normalized()
    private var touchPreviewView: FocusPreviewView? = null
    private var statusBadge: TextView? = null
    private val landscape = resources.displayMetrics.widthPixels >= resources.displayMetrics.heightPixels

    // Sensitivity follows the active Game Suite accent.
    private val cyan = GameSuiteTheme.color(context)
    private val onAccent = if ((Color.red(cyan) * 299 + Color.green(cyan) * 587 + Color.blue(cyan) * 114) / 1000 > 150) Color.rgb(12, 14, 18) else Color.WHITE
    private val white = Color.rgb(245, 247, 252)
    private val muted = mix(Color.rgb(155, 164, 178), cyan, 0.22f)
    private val panel = mix(Color.rgb(7, 9, 15), cyan, 0.14f)
    private val card = mix(Color.rgb(12, 15, 23), cyan, 0.20f)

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

    init {
        isClickable = true
        isFocusable = false
        setBackgroundColor(withAlpha(panel, 178))
        render()
    }

    fun updateDraft(settings: SensitivitySettings) {
        draft = settings.normalized()
        render()
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun rounded(fill: Int, stroke: Int, radius: Int = 12): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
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

    private fun render() {
        removeAllViews()
        val cardRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(mix(Color.rgb(23, 17, 25), cyan, .18f), mix(Color.rgb(7, 8, 13), cyan, .08f))
            ).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), withAlpha(cyan, 220))
            }
            elevation = dp(24).toFloat()
        }
        val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(14), dp(12), dp(14), dp(12))
        }
        addView(cardRoot, params)

        statusBadge = null
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), 0, dp(2), 0)
        }
        header.addView(ImageView(context).apply {
            setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Sensitivity"
        }, LinearLayout.LayoutParams(dp(32), dp(34)).apply { rightMargin = dp(10) })
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heading.addView(label("CUBEREACTOR  /  TOUCH CORE", 15f, white, true).apply {
            letterSpacing = 0.09f
        })
        heading.addView(label("PRECISION RESPONSE  /  GAME PROFILE", 8f, muted, true).apply {
            letterSpacing = 0.09f
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(heading, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        val badge = label(if (draft.enabled) "ACTIVE" else "OFF", 8f, if (draft.enabled) cyan else muted, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.10f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = rounded(withAlpha(cyan, 28), withAlpha(cyan, 150), 18)
        }
        statusBadge = badge
        header.addView(badge, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)).apply {
            rightMargin = dp(8)
        })
        val close = label("×", 25f, white, true).apply {
            gravity = Gravity.CENTER
            background = rounded(withAlpha(cyan, 26), withAlpha(cyan, 170), 11)
            isClickable = true
            isFocusable = true
            contentDescription = "Tutup Sensitivity"
            setOnClickListener { onDismiss() }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(38), dp(36)))
        cardRoot.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))

        val body: View = if (landscape) {
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val previewDeck = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(buildMiddleColumn(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                        bottomMargin = dp(8)
                    })
                    addView(buildLeftColumn(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }
                val tuningDeck = buildRightColumn()
                addView(previewDeck, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.02f).apply {
                    rightMargin = dp(8)
                })
                addView(tuningDeck, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.08f))
            }
        } else {
            ScrollView(context).apply {
                isFillViewport = false
                isVerticalScrollBarEnabled = true
                val stack = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(buildMiddleColumn(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
                    addView(buildLeftColumn(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
                    addView(buildRightColumn(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }
                addView(stack)
            }
        }
        cardRoot.addView(body, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(3)
        })
    }

    private fun column(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = rounded(withAlpha(card, 235), withAlpha(cyan, 90), 13)
    }

    private fun buildLeftColumn(): View {
        val box = column()
        box.addView(label("TOUCH PROFILE", 10f, cyan, true))
        box.addView(label("Kontrol respons sentuhan", 17f, white, true).apply {
            setPadding(0, dp(5), 0, dp(4))
        })
        box.addView(label(
            "Atur skala X/Y, akselerasi, dan smoothing untuk menyesuaikan respons sentuhan.",
            10f, muted
        ).apply { setPadding(0, 0, 0, dp(12)) })
        box.addView(toggleCard(
            "Aktifkan Sensitivitas",
            "Aktifkan pengaturan saat bermain",
            draft.enabled
        ) {
            draft = draft.copy(enabled = it)
            statusBadge?.text = if (it) "ACTIVE" else "OFF"
            statusBadge?.setTextColor(if (it) cyan else muted)
        })
        box.addView(toggleCard(
            "Akselerasi Sentuhan",
            "Sesuaikan respons berdasarkan kecepatan gerakan",
            draft.acceleration
        ) { draft = draft.copy(acceleration = it) }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        return box
    }

    private fun toggleCard(title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(6), dp(8))
            background = rounded(mix(card, cyan, 0.24f), withAlpha(cyan, 105), 10)
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 11f, white, true))
        texts.addView(label(subtitle, 9f, muted))
        row.addView(texts, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val control = Switch(context).apply {
            isChecked = checked
            showText = false
            thumbTintList = ColorStateList.valueOf(if (checked) cyan else muted)
            trackTintList = ColorStateList.valueOf(if (checked) withAlpha(cyan, 150) else withAlpha(muted, 105))
            setOnCheckedChangeListener { _, value -> onChanged(value) }
        }
        row.addView(control, LinearLayout.LayoutParams(dp(48), dp(34)))
        return row
    }

    private fun buildMiddleColumn(): View {
        val box = column()
        box.addView(label("AREA PREVIEW", 10f, cyan, true))
        val preview = FocusPreviewView(context, draft, cyan).apply {
            background = rounded(panel, withAlpha(cyan, 150), 12)
        }
        touchPreviewView = preview
        box.addView(preview, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, if (landscape) 1f else 0f).apply {
            if (!landscape) height = dp(130)
            topMargin = dp(8); bottomMargin = dp(8)
        })
        box.addView(label("AREA SENTUHAN", 9f, muted, true))
        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf("left" to "Kiri", "all" to "Semua", "right" to "Kanan", "focus" to "Fokus").forEach { (mode, title) ->
            val selected = draft.mode == mode
            val chip = label(title, 9f, if (selected) onAccent else white, true).apply {
                gravity = Gravity.CENTER
                background = rounded(if (selected) cyan else card, if (selected) cyan else withAlpha(cyan, 88), 7)
                isClickable = true
                setOnClickListener {
                    draft = draft.copy(mode = mode)
                    render()
                }
            }
            modeRow.addView(chip, LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(3) })
        }
        box.addView(modeRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(5) })
        box.addView(label(
            "AREA ${draft.mode.uppercase(Locale.ROOT)}  ·  Y ${format(draft.sy)}  ·  X ${format(draft.sx)}",
            9f, muted, true
        ).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(5)) })

        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("BATAL", false) { onDismiss() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(5) })
        actions.addView(actionButton("▣  SIMPAN", true) { onSave(draft.normalized()) }, LinearLayout.LayoutParams(0, dp(40), 1f))
        box.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(7) })
        return box
    }

    private fun buildRightColumn(): View {
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(label("SCALE CONTROL", 10f, cyan, true).apply { setPadding(0, 0, 0, dp(6)) })
        addScaleControl(content, "Y", "Sensitivity Y", draft.sy) { draft = draft.copy(sy = it) }
        addScaleControl(content, "X", "Sensitivity X", draft.sx) { draft = draft.copy(sx = it) }
        addSmoothingControl(content)
        val focusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8))
            background = rounded(mix(card, cyan, 0.24f), withAlpha(cyan, 105), 10)
            isClickable = true
            setOnClickListener { onEditFocus(draft.normalized()) }
        }
        val focusTexts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        focusTexts.addView(label("Focus Area", 12f, white, true))
        focusTexts.addView(label("Atur titik dan radius sentuhan", 9f, muted))
        focusRow.addView(focusTexts, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        focusRow.addView(label("›", 25f, cyan, true).apply { gravity = Gravity.CENTER })
        content.addView(focusRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })
        content.addView(label("Rentang skala 0,50×–5,00×  ·  smoothing 0–100%", 9f, muted).apply { setPadding(dp(2), dp(7), 0, 0) })

        if (!landscape) {
            return column().apply { addView(content) }
        }
        // Landscape has a fixed height; with the extra Smoothing control this column scrolls.
        return FrameLayout(context).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(withAlpha(card, 235), withAlpha(cyan, 90), 13)
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(content, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    /** Smoothing 0–100%: higher = steadier/slower-settling finger path. 0% leaves the touch path untouched. */
    private fun addSmoothingControl(parent: LinearLayout) {
        val section = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(6))
            background = rounded(mix(card, cyan, 0.12f), withAlpha(cyan, 90), 10)
        }
        fun text(v: Int) = if (v <= 0) "OFF" else "$v%"
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("≈  Smoothing", 11f, white, true), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val value = label(text(draft.smoothing), 18f, white, true).apply { gravity = Gravity.END }
        header.addView(value)
        section.addView(header)
        section.addView(label("Mengurangi perubahan posisi yang terlalu mendadak.", 9f, muted))
        val seek = SeekBar(context).apply {
            max = 100
            progress = draft.smoothing.coerceIn(0, 100)
            progressTintList = ColorStateList.valueOf(cyan)
            thumbTintList = ColorStateList.valueOf(onAccent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    value.text = text(progress)
                    draft = draft.copy(smoothing = progress)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        section.addView(seek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
        parent.addView(section, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(9)
        })
    }

    private fun addScaleControl(parent: LinearLayout, axis: String, title: String, initial: Float, update: (Float) -> Unit) {
        val section = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rounded(mix(card, cyan, 0.12f), withAlpha(cyan, 90), 10)
        }
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("$axis  $title", 11f, white, true), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val value = label(format(initial), 18f, white, true).apply { gravity = Gravity.END }
        header.addView(value)
        section.addView(header)

        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val minus = actionButton("−", false) { }
        val plus = actionButton("+", false) { }
        val seek = SeekBar(context).apply {
            max = 450
            progress = ((initial - 0.5f) * 100f).toInt().coerceIn(0, 450)
            progressTintList = ColorStateList.valueOf(cyan)
            thumbTintList = ColorStateList.valueOf(onAccent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val v = 0.5f + progress / 100f
                    value.text = format(v)
                    update(v)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        minus.setOnClickListener {
            seek.progress = (seek.progress - 1).coerceAtLeast(0)
            val v = 0.5f + seek.progress / 100f
            value.text = format(v); update(v)
        }
        plus.setOnClickListener {
            seek.progress = (seek.progress + 1).coerceAtMost(450)
            val v = 0.5f + seek.progress / 100f
            value.text = format(v); update(v)
        }
        controls.addView(minus, LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(4) })
        controls.addView(seek, LinearLayout.LayoutParams(0, dp(36), 1f))
        controls.addView(plus, LinearLayout.LayoutParams(dp(34), dp(34)).apply { leftMargin = dp(4) })
        section.addView(controls)
        parent.addView(section, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(9)
        })
    }

    private fun actionButton(title: String, primary: Boolean, action: () -> Unit): TextView =
        label(title, 11f, if (primary) onAccent else white, true).apply {
            gravity = Gravity.CENTER
            background = rounded(if (primary) cyan else card, if (primary) cyan else withAlpha(cyan, 155), 9)
            isClickable = true
            setOnClickListener { action() }
        }

    private fun format(value: Float): String = String.format(Locale.US, "%.2f×", value)

    private class FocusPreviewView(
        context: Context,
        private var settings: SensitivitySettings,
        private val accent: Int
    ) : View(context) {
        fun updateSettings(updated: SensitivitySettings) {
            settings = updated.normalized()
            invalidate()
        }

        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val groundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent)) }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(112, Color.red(accent), Color.green(accent), Color.blue(accent)); strokeWidth = 1.5f }
        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.STROKE; strokeWidth = 3f }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(58, Color.red(accent), Color.green(accent), Color.blue(accent)) }
        private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11f * resources.displayMetrics.density; typeface = Typeface.DEFAULT_BOLD }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat(); val h = height.toFloat()
            backgroundPaint.shader = LinearGradient(0f, 0f, 0f, h, mixSensitivityColors(Color.rgb(19, 24, 35), accent, 0.28f), mixSensitivityColors(Color.rgb(7, 9, 15), accent, 0.12f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, backgroundPaint)
            canvas.drawRect(0f, h * .70f, w, h, groundPaint)
            canvas.drawLine(0f, h * .70f, w, h * .70f, linePaint)
            canvas.drawLine(w * .18f, h * .70f, w * .18f, h, linePaint)
            canvas.drawLine(w * .82f, h * .70f, w * .82f, h, linePaint)
            canvas.drawText("AREA FOKUS", 10f * resources.displayMetrics.density, 19f * resources.displayMetrics.density, textPaint)
            val cx = settings.focusCx.toFloat() / settings.screenW.coerceAtLeast(1) * w
            val cy = settings.focusCy.toFloat() / settings.screenH.coerceAtLeast(1) * h
            val radius = settings.focusRadius.toFloat() / settings.screenW.coerceAtLeast(1) * w
            fun drawProfileZone(x: Float, y: Float, size: Int, opacity: Int, color: Int, caption: String) {
                if (opacity <= 0) return
                val density = resources.displayMetrics.density
                val px = x.coerceIn(0f, 1f) * w
                val py = y.coerceIn(0f, 1f) * h
                val zoneRadius = (size * density * 0.5f / settings.screenW.coerceAtLeast(1) * w)
                    .coerceIn(5f, minOf(w, h) * 0.48f)
                val zoneFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    this.color = Color.argb((opacity * 0.55f).toInt().coerceIn(0, 255),
                        Color.red(color), Color.green(color), Color.blue(color))
                }
                val zoneStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f * density
                    this.color = Color.argb(opacity.coerceIn(0, 255),
                        Color.red(color), Color.green(color), Color.blue(color))
                }
                canvas.drawCircle(px, py, zoneRadius, zoneFill)
                canvas.drawCircle(px, py, zoneRadius, zoneStroke)
                textPaint.color = color
                canvas.drawText(caption, px + zoneRadius + 4f * density, py, textPaint)
                textPaint.color = Color.WHITE
            }
            if (settings.mode == "focus") {
                canvas.drawCircle(cx.coerceIn(0f, w), cy.coerceIn(0f, h), radius.coerceAtMost(minOf(w, h) * .48f), fillPaint)
                canvas.drawCircle(cx.coerceIn(0f, w), cy.coerceIn(0f, h), radius.coerceAtMost(minOf(w, h) * .48f), circlePaint)
                canvas.drawCircle(cx.coerceIn(0f, w), cy.coerceIn(0f, h), 3.5f * resources.displayMetrics.density, markerPaint)
            } else {
                when (settings.mode) {
                    "left" -> canvas.drawRect(0f, 0f, w / 2f, h, fillPaint)
                    "right" -> canvas.drawRect(w / 2f, 0f, w, h, fillPaint)
                    else -> canvas.drawRect(0f, 0f, w, h, fillPaint)
                }
            }
        }
    }
}
