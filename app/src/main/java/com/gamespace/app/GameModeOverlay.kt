package com.gamespace.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Full-screen in-game profile picker. Selecting a card applies it immediately. */
class GameModeOverlay(
    context: Context,
    initialMode: GameModeProfileController.Mode,
    private val accent: Int,
    private val onDismiss: () -> Unit,
    private val onModeSelected: (GameModeProfileController.Mode) -> Unit
) : FrameLayout(context) {
    private var activeMode = initialMode
    private var pendingMode: GameModeProfileController.Mode? = null
    private var statusText: TextView? = null
    private var cardContainer: LinearLayout? = null
    private var radar: GameModeRadarView? = null
    private var detailsText: TextView? = null

    init {
        setBackgroundColor(Color.argb(249, 6, 8, 14))
        isClickable = true
        build()
    }

    fun setApplying(mode: GameModeProfileController.Mode) {
        pendingMode = mode
        statusText?.text = "APPLYING  ·  ${mode.title.uppercase()}"
        detailsText?.text = "Menerapkan tweak sistem melalui Shizuku dan memeriksa nilai aktual…"
        renderCards()
        radar?.setMode(mode)
    }

    fun setResult(mode: GameModeProfileController.Mode, result: GameModeProfileController.ApplyResult) {
        pendingMode = null
        if (result.success) activeMode = mode
        statusText?.text = if (result.success) "ACTIVE  ·  ${activeMode.title.uppercase()}" else "NOT APPLIED"
        detailsText?.text = buildString {
            append(result.message)
            if (result.applied.isNotEmpty()) {
                append("\\n\\n")
                append(result.applied.joinToString("\\n") { "✓ $it" })
            }
            if (result.warnings.isNotEmpty()) {
                append("\\n\\n")
                append(result.warnings.joinToString("\\n") { "• $it" })
            }
        }
        renderCards()
        radar?.setMode(if (result.success) mode else activeMode)
    }

    private fun build() {
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(18), dp(16), dp(18), dp(22))
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        scroll.addView(body)
        addView(scroll, LayoutParams(-1, -1))

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = TextView(context).apply {
            text = "‹"
            textSize = 32f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = outlineDrawable(0xFF111722.toInt(), 0.65f)
            isClickable = true
            isFocusable = true
            contentDescription = "Close Game Modes"
            setOnClickListener { onDismiss() }
        }
        top.addView(back, LinearLayout.LayoutParams(dp(46), dp(44)))
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), 0, 0, 0)
        }
        heading.addView(TextView(context).apply {
            text = "GAME MODES"
            textSize = 18f
            letterSpacing = 0.13f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        heading.addView(TextView(context).apply {
            text = "INSTANT SYSTEM PROFILES"
            textSize = 9f
            letterSpacing = 0.16f
            setTextColor(0xFF8994A8.toInt())
        })
        top.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(context).apply {
            text = "LIVE"
            textSize = 9f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(accent)
            background = outlineDrawable(alphaColor(accent, 26), 0.9f)
            setPadding(dp(12), dp(7), dp(12), dp(7))
        })
        body.addView(top, LinearLayout.LayoutParams(-1, dp(54)))

        body.addView(TextView(context).apply {
            text = "PICK YOUR SESSION PROFILE"
            textSize = 10f
            letterSpacing = 0.15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(12) })

        cardContainer = LinearLayout(context).apply {
            orientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        body.addView(cardContainer, LinearLayout.LayoutParams(-1, -2))
        renderCards()

        val radarCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = outlineDrawable(0xFF0D121C.toInt(), 0.48f)
        }
        radarCard.addView(TextView(context).apply {
            text = "PROFILE SIGNATURE"
            textSize = 10f
            letterSpacing = 0.15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        radarCard.addView(TextView(context).apply {
            text = "Relative profile priority · not live device telemetry"
            textSize = 9f
            setTextColor(0xFF8792A6.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        radar = GameModeRadarView(context, accent, activeMode)
        val radarHeight = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 196 else 238
        radarCard.addView(radar, LinearLayout.LayoutParams(-1, dp(radarHeight)).apply { topMargin = dp(2) })
        body.addView(radarCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        statusText = TextView(context).apply {
            text = "ACTIVE  ·  ${activeMode.title.uppercase()}"
            textSize = 9f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(9), dp(3), 0)
        }
        body.addView(statusText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        detailsText = TextView(context).apply {
            text = "Balanced adalah mode default. Pilih mode lain untuk menerapkan seluruh tweak instan secara otomatis."
            textSize = 10f
            setTextColor(0xFF9CA8BA.toInt())
            setPadding(dp(3), dp(5), dp(3), dp(8))
        }
        body.addView(detailsText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })

        body.addView(TextView(context).apply {
            text = "Tidak ada downscale, FPS cap, compile, atau tweak yang menunggu restart di panel ini."
            textSize = 9f
            setTextColor(0xFF667286.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
    }

    private fun renderCards() {
        val container = cardContainer ?: return
        container.removeAllViews()
        val isRow = container.orientation == LinearLayout.HORIZONTAL
        val modes = listOf(
            GameModeProfileController.Mode.PERFORMANCE,
            GameModeProfileController.Mode.BALANCED,
            GameModeProfileController.Mode.BATTERY_SAVER
        )
        modes.forEachIndexed { index, mode ->
            val selected = mode == activeMode
            val pending = mode == pendingMode
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = outlineDrawable(
                    if (selected) alphaColor(accent, 24) else 0xFF0D121B.toInt(),
                    if (selected) 1f else 00.36f
                )
                isClickable = pendingMode == null && !selected
                isFocusable = true
                alpha = if (pendingMode != null && !pending) 0.55f else 1f
                setOnClickListener {
                    if (pendingMode == null && !selected) {
                        setApplying(mode)
                        onModeSelected(mode)
                    }
                }
            }
            card.addView(TextView(context).apply {
                text = when {
                    pending -> "APPLYING"
                    selected -> "● ACTIVE"
                    else -> "SELECT"
                }
                textSize = 8f
                letterSpacing = 0.11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (selected || pending) accent else 0xFF7E8A9E.toInt())
            })
            card.addView(TextView(context).apply {
                text = mode.title.uppercase()
                textSize = if (isRow) 12f else 13f
                letterSpacing = 0.07f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(0, dp(5), 0, dp(2))
            })
            card.addView(TextView(context).apply {
                text = mode.subtitle
                textSize = 9f
                setTextColor(0xFF8D99AC.toInt())
                maxLines = 2
            })
            val layout = if (isRow) LinearLayout.LayoutParams(0, dp(116), 1f) else LinearLayout.LayoutParams(-1, dp(84))
            if (isRow) layout.marginEnd = if (index == modes.lastIndex) 0 else dp(8)
            else layout.bottomMargin = if (index == modes.lastIndex) 0 else dp(7)
            container.addView(card, layout)
        }
    }

    private fun outlineDrawable(fill: Int, emphasis: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(13).toFloat()
            setColor(fill)
            setStroke(dp(if (emphasis > 0.8f) 1.3f else 0.8f), alphaColor(accent, if (emphasis > 0.8f) 180 else 72))
        }

    private fun alphaColor(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}

private class GameModeRadarView(
    context: Context,
    private val accent: Int,
    initialMode: GameModeProfileController.Mode
) : View(context) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = 0xFF68758A.toInt()
        alpha = 70
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = 0xFF738096.toInt()
        alpha = 74
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = alphaColor(accent, 36)
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeJoin = Paint.Join.ROUND
        color = accent
        setShadowLayer(dp(7f), 0f, 0f, accent)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accent
        setShadowLayer(dp(6f), 0f, 0f, accent)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(9f)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        color = 0xFFB9C4D4.toInt()
    }
    private var mode = initialMode

    fun setMode(value: GameModeProfileController.Mode) {
        mode = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f - dp(2f)
        val radius = min(width * 0.29f, height * 00.34f).coerceAtLeast(dp(42f))
        val values = when (mode) {
            GameModeProfileController.Mode.PERFORMANCE -> floatArrayOf(0.96f, 0.91f, 0.89f, 0.62f, 0.82f, 0.34f)
            GameModeProfileController.Mode.BALANCED -> floatArrayOf(0.68f, 0.64f, 0.64f, 0.72f, 0.66f, 0.68f)
            GameModeProfileController.Mode.BATTERY_SAVER -> floatArrayOf(0.34f, 0.36f, 0.38f, 0.91f, 0.91f, 0.96f)
        }
        for (level in 1..4) drawPolygon(canvas, cx, cy, radius * level / 4f, gridPaint)

        val names = arrayOf("FPS", "CPU", "GPU", "HEAT", "RAM", "BATTERY")
        for (index in 0 until 6) {
            val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
            val x = cx + radius * cos(angle)
            val y = cy + radius * sin(angle)
            canvas.drawLine(cx, cy, x, y, axisPaint)
            val lx = cx + (radius + dp(18f)) * cos(angle)
            val ly = cy + (radius + dp(18f)) * sin(angle) + dp(3f)
            canvas.drawText(names[index], lx, ly, labelPaint)
        }

        val path = Path()
        for (index in 0 until 6) {
            val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
            val x = cx + radius * values[index] * cos(angle)
            val y = cy + radius * values[index] * sin(angle)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, shapePaint)
        canvas.drawPath(path, outlinePaint)
        for (index in 0 until 6) {
            val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
            canvas.drawCircle(
                cx + radius * values[index] * cos(angle),
                cy + radius * values[index] * sin(angle),
                dp(2.5f),
                dotPaint
            )
        }
    }

    private fun drawPolygon(canvas: Canvas, cx: Float, cy: Float, radius: Float, stroke: Paint) {
        val path = Path()
        for (index in 0 until 6) {
            val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
            val x = cx + radius * cos(angle)
            val y = cy + radius * sin(angle)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, stroke)
    }

    private fun alphaColor(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
