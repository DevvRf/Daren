package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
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

    private fun modeColor(mode: GameModeProfileController.Mode): Int = when (mode) {
        GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(255, 224, 64) // neon yellow
        GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255) // ice blue
        GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(73, 255, 132) // neon green
    }

    fun setApplying(mode: GameModeProfileController.Mode) {
        pendingMode = mode
        statusText?.text = "APPLYING  ·  ${mode.title.uppercase()}"
        statusText?.setTextColor(modeColor(mode))
        detailsText?.text = "Menerapkan tweak saat game tetap berjalan, lalu memeriksa hasil aktual melalui Shizuku…"
        renderCards()
        radar?.setMode(mode)
    }

    fun setResult(mode: GameModeProfileController.Mode, result: GameModeProfileController.ApplyResult) {
        val wasPending = pendingMode == mode
        pendingMode = null
        if (result.success) activeMode = mode
        val shownMode = if (result.success) mode else activeMode
        statusText?.text = if (result.success) "ACTIVE  ·  ${activeMode.title.uppercase()}" else "NOT APPLIED"
        statusText?.setTextColor(modeColor(shownMode))
        detailsText?.text = buildString {
            append(result.message)
            if (result.applied.isNotEmpty()) {
                append("\n\n")
                append(result.applied.joinToString("\n") { "✓ $it" })
            }
            if (result.warnings.isNotEmpty()) {
                append("\n\n")
                append(result.warnings.joinToString("\n") { "• $it" })
            }
        }
        renderCards()
        radar?.setMode(shownMode)
        if (result.success && wasPending && mode == GameModeProfileController.Mode.PERFORMANCE) {
            radar?.playSingularityActivation()
            SingularityActivationSfx.play()
        }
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
            background = outlineDrawable(0xFF111722.toInt(), accent, 0.65f)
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
            background = outlineDrawable(alphaColor(accent, 26), accent, 0.9f)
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
            background = outlineDrawable(0xFF0D121C.toInt(), accent, 0.48f)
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
        radar = GameModeRadarView(context, activeMode)
        val radarHeight = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 196 else 238
        radarCard.addView(radar, LinearLayout.LayoutParams(-1, dp(radarHeight)).apply { topMargin = dp(2) })
        body.addView(radarCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        statusText = TextView(context).apply {
            text = "ACTIVE  ·  ${activeMode.title.uppercase()}"
            textSize = 9f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(modeColor(activeMode))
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
            text = "Performance mengaktifkan optimasi Power HAL dan GameManager bila didukung. Game Mode tidak mengatur resolusi; downscale hanya tersedia di Game Tuner. Perubahan diterapkan saat game berjalan sejauh didukung Android/ROM."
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
            val color = modeColor(mode)
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = outlineDrawable(
                    if (selected || pending) alphaColor(color, 20) else 0xFF0D121B.toInt(),
                    if (selected || pending) color else accent,
                    if (selected || pending) 1f else 0.36f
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
                setTextColor(if (selected || pending) color else 0xFF7E8A9E.toInt())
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

    private fun outlineDrawable(fill: Int, strokeColor: Int, emphasis: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(13).toFloat()
            setColor(fill)
            setStroke(dp(if (emphasis > 0.8f) 1.3f else 0.8f), alphaColor(strokeColor, if (emphasis > 0.8f) 180 else 72))
        }

    private fun alphaColor(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}

/**
 * Six-axis mode signature. Geometry and neon tint morph together when profiles change.
 * A restrained breathing glow runs only while this view is attached to the overlay.
 */
private class GameModeRadarView(
    context: Context,
    initialMode: GameModeProfileController.Mode
) : View(context) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = 0xFF68758A.toInt()
        alpha = 66
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = 0xFF738096.toInt()
        alpha = 70
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val nodeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val centerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = 0xFFBFCBDA.toInt()
        alpha = 100
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(9f)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        color = 0xFFB9C4D4.toInt()
    }

    private var mode = initialMode
    private var displayedValues = valuesFor(initialMode)
    private var displayedColor = colorFor(initialMode)
    private var transitionRotation = 0f
    private var transitionScale = 1f
    private var breath = 0f
    private var morphAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null
    private var singularityAnimator: ValueAnimator? = null
    private var singularityProgress = 0f
    private var singularitySpin = 0f
    private var singularityLoop = false

    init {
        updateDynamicPaints()
        contentDescription = "Six-axis performance profile radar"
    }

    private fun valuesFor(value: GameModeProfileController.Mode): FloatArray = when (value) {
        GameModeProfileController.Mode.PERFORMANCE -> floatArrayOf(0.96f, 0.91f, 0.89f, 0.62f, 0.82f, 0.95f)
        GameModeProfileController.Mode.BALANCED -> floatArrayOf(0.68f, 0.66f, 0.65f, 0.70f, 0.68f, 0.70f)
        GameModeProfileController.Mode.BATTERY_SAVER -> floatArrayOf(0.38f, 0.42f, 0.38f, 0.96f, 0.82f, 0.80f)
    }

    private fun colorFor(value: GameModeProfileController.Mode): Int = when (value) {
        GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(255, 224, 64)
        GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255)
        GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(73, 255, 132)
    }

    fun setMode(value: GameModeProfileController.Mode) {
        if (value == mode && displayedValues.contentEquals(valuesFor(value))) return
        mode = value
        if (value != GameModeProfileController.Mode.PERFORMANCE) {
            singularityAnimator?.cancel()
            singularityAnimator = null
            singularityProgress = 0f
            singularitySpin = 0f
            singularityLoop = false
        }
        morphAnimator?.cancel()
        val startValues = displayedValues.copyOf()
        val targetValues = valuesFor(value)
        val startColor = displayedColor
        val targetColor = colorFor(value)
        morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 980L
            interpolator = DecelerateInterpolator(1.25f)
            addUpdateListener { animation ->
                val fraction = animation.animatedValue as Float
                val transitionWave = sin(fraction * Math.PI.toFloat()).coerceIn(0f, 1f)
                for (axis in displayedValues.indices) {
                    displayedValues[axis] = startValues[axis] + (targetValues[axis] - startValues[axis]) * fraction
                }
                displayedColor = blend(startColor, targetColor, fraction)
                transitionRotation = -7.5f * transitionWave
                transitionScale = 1f + 0.055f * transitionWave
                updateDynamicPaints()
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    transitionRotation = 0f
                    transitionScale = 1f
                    invalidate()
                }
            })
            start()
        }
    }

    fun playSingularityActivation() {
        if (mode != GameModeProfileController.Mode.PERFORMANCE) return
        singularityAnimator?.cancel()
        singularityProgress = 0f
        singularitySpin = 0f
        singularityLoop = false
        singularityAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4_000L
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                singularityProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    singularityProgress = 1f
                    singularityLoop = true
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = DecelerateInterpolator(1.25f)
            addUpdateListener {
                breath = it.animatedValue as Float
                if (mode == GameModeProfileController.Mode.PERFORMANCE && (singularityLoop || singularityProgress > 0f)) {
                    singularitySpin = (singularitySpin + 2.2f + singularityProgress * 8.5f) % 360f
                }
                updateDynamicPaints()
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        pulseAnimator?.cancel()
        morphAnimator?.cancel()
        singularityAnimator?.cancel()
        pulseAnimator = null
        morphAnimator = null
        singularityAnimator = null
        super.onDetachedFromWindow()
    }

    private fun updateDynamicPaints() {
        shapePaint.color = alphaColor(displayedColor, (17 + breath * 9).toInt())
        glowPaint.color = displayedColor
        glowPaint.alpha = (18 + breath * 12).toInt()
        glowPaint.strokeWidth = dp(6.2f + breath * 0.45f)
        outlinePaint.color = displayedColor
        outlinePaint.alpha = 218
        outlinePaint.strokeWidth = dp(1.85f + breath * 0.28f)
        nodeGlowPaint.color = alphaColor(displayedColor, (24 + breath * 18).toInt())
        nodePaint.color = displayedColor
        centerRingPaint.color = alphaColor(displayedColor, 120)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f - dp(2f)
        val radius = min(width * 0.285f, height * 0.335f).coerceAtLeast(dp(42f))

        for (level in 1..4) {
            drawPolygon(canvas, cx, cy, radius * level / 4f, gridPaint)
        }

        val names = arrayOf("FPS", "CPU", "GPU", "THERMAL", "NETWORK", "STABILITY")
        for (index in 0 until 6) {
            val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
            val x = cx + radius * cos(angle)
            val y = cy + radius * sin(angle)
            canvas.drawLine(cx, cy, x, y, axisPaint)
            val lx = cx + (radius + dp(18f)) * cos(angle)
            val ly = cy + (radius + dp(18f)) * sin(angle) + dp(3f)
            canvas.drawText(names[index], lx, ly, labelPaint)
        }

        val morphRadius = radius * transitionScale
        canvas.save()
        canvas.rotate(transitionRotation, cx, cy)
        val path = Path()
        for (index in 0 until 6) {
            val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
            val x = cx + morphRadius * displayedValues[index] * cos(angle)
            val y = cy + morphRadius * displayedValues[index] * sin(angle)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, shapePaint)
        canvas.drawPath(path, glowPaint)
        canvas.drawPath(path, outlinePaint)

        for (index in 0 until 6) {
            val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
            val x = cx + morphRadius * displayedValues[index] * cos(angle)
            val y = cy + morphRadius * displayedValues[index] * sin(angle)
            canvas.drawCircle(x, y, dp(5.1f), nodeGlowPaint)
            canvas.drawCircle(x, y, dp(2.15f), nodePaint)
        }

        canvas.restore()
        canvas.drawCircle(cx, cy, dp(3.2f), nodeGlowPaint)
        canvas.drawCircle(cx, cy, dp(1.5f), nodePaint)
        drawEnergyCore(canvas, cx, cy)
    }

    private fun drawEnergyCore(canvas: Canvas, cx: Float, cy: Float) {
        val r = dp(8.8f)
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = android.graphics.RadialGradient(
                cx - r * 0.25f, cy - r * 0.3f, r * 1.4f,
                intArrayOf(Color.WHITE, 0xFFD9DEE6.toInt(), 0xFF697382.toInt(), Color.BLACK),
                floatArrayOf(0f, 0.24f, 0.67f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, r, corePaint)
        corePaint.shader = null
        if (mode != GameModeProfileController.Mode.PERFORMANCE || (singularityProgress <= 0f && !singularityLoop)) {
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(0.85f)
                color = 0xFFC5CEDA.toInt()
                alpha = 100
            }
            canvas.drawCircle(cx, cy, r * 1.34f, ring)
            return
        }
        val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.15f)
            color = Color.WHITE
            alpha = 190
        }
        val orbit = android.graphics.RectF(cx - r * 2.2f, cy - r * 1.15f, cx + r * 2.2f, cy + r * 1.15f)
        canvas.save()
        canvas.rotate(singularitySpin, cx, cy)
        canvas.drawArc(orbit, 12f, 118f, false, orbitPaint)
        orbitPaint.alpha = 125
        canvas.drawArc(orbit, 194f, 104f, false, orbitPaint)
        canvas.restore()
        val particle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFE8EDF5.toInt()
        }
        for (index in 0 until 8) {
            val angle = Math.toRadians((singularitySpin * 0.72f + index * 45f).toDouble())
            val orbitRadius = r * (1.72f + 0.12f * kotlin.math.sin((singularitySpin * 0.025f + index).toDouble()).toFloat())
            canvas.drawCircle(
                cx + kotlin.math.cos(angle).toFloat() * orbitRadius,
                cy + kotlin.math.sin(angle).toFloat() * orbitRadius,
                dp(1.25f), particle
            )
        }
        if (!singularityLoop && singularityProgress >= 0.68f) {
            val burst = ((singularityProgress - 0.68f) / 0.32f).coerceIn(0f, 1f)
            val burstPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(1.5f + burst)
                color = Color.WHITE
                alpha = ((1f - burst) * 220).toInt()
            }
            canvas.drawCircle(cx, cy, r * (1.7f + burst * 5.2f), burstPaint)
            for (index in 0 until 18) {
                val angle = Math.toRadians((index * 20.0 + singularitySpin).toDouble())
                val innerRadius = r * (1.25f + burst)
                val outerRadius = r * (2.0f + burst * (2.0f + (index % 4) * 0.5f))
                canvas.drawLine(
                    cx + kotlin.math.cos(angle).toFloat() * innerRadius,
                    cy + kotlin.math.sin(angle).toFloat() * innerRadius,
                    cx + kotlin.math.cos(angle).toFloat() * outerRadius,
                    cy + kotlin.math.sin(angle).toFloat() * outerRadius,
                    burstPaint
                )
            }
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

    private fun blend(from: Int, to: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t).toInt(),
            (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
            (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
            (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt()
        )
    }

    private fun alphaColor(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

// Original four-second dark metallic tone; smooth fade envelope is baked into PCM.
private object SingularityActivationSfx {
    private const val RATE = 48_000
    private const val DURATION_MS = 4_000

    fun play() {
        Thread({
            var track: android.media.AudioTrack? = null
            try {
                val frames = RATE * DURATION_MS / 1_000
                val pcm = ShortArray(frames * 2)
                var seed = 0x13579BDF
                var noise = 0.0
                for (i in 0 until frames) {
                    val t = i.toDouble() / RATE
                    val p = (t / 4.0).coerceIn(0.0, 1.0)
                    val fadeIn = smooth((t / 0.42).coerceIn(0.0, 1.0))
                    val fadeOut = smooth(((4.0 - t) / 0.58).coerceIn(0.0, 1.0))
                    val sub = kotlin.math.sin(2.0 * Math.PI * (43.0 + 15.0 * p) * t) * 0.34
                    val body = kotlin.math.sin(2.0 * Math.PI * (71.0 + 38.0 * p) * t) * 0.19
                    val f = 390.0 + 720.0 * p + 24.0 * kotlin.math.sin(2.0 * Math.PI * 0.7 * t)
                    val metal = kotlin.math.sin(2.0 * Math.PI * f * t) * 0.075 +
                        kotlin.math.sin(2.0 * Math.PI * f * 1.503 * t) * 0.038
                    seed = seed * 1_103_515_245 + 12_345
                    val white = (((seed ushr 16) and 0x7fff) / 16384.0) - 1.0
                    noise = noise * 0.91 + white * 0.09
                    val impactWindow = if (t >= 2.82 && t <= 3.42) {
                        kotlin.math.sin(Math.PI * ((t - 2.82) / 0.60)).coerceAtLeast(0.0) * 0.12
                    } else 0.0
                    val impact = kotlin.math.sin(2.0 * Math.PI * (118.0 - 42.0 * p) * t) * impactWindow
                    val sample = ((sub + body + metal + noise * (0.045 + 0.12 * p) + impact) *
                        (0.30 + 0.70 * p) * fadeIn * fadeOut * 0.72).coerceIn(-0.92, 0.92)
                    val value = (sample * Short.MAX_VALUE).toInt().toShort()
                    pcm[i * 2] = value
                    pcm[i * 2 + 1] = value
                }
                val format = android.media.AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
                val attributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_GAME)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                track = android.media.AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()
                if (track.state == android.media.AudioTrack.STATE_INITIALIZED &&
                    track.write(pcm, 0, pcm.size) > 0
                ) {
                    track.setVolume(0.78f)
                    track.play()
                    Thread.sleep(DURATION_MS.toLong() + 180L)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Throwable) {
                // Optional sound must never interrupt applying a game profile.
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
            }
        }, "Singularity-Activation-SFX").apply { isDaemon = true }.start()
    }

    private fun smooth(x: Double): Double = x * x * (3.0 - 2.0 * x)
}
