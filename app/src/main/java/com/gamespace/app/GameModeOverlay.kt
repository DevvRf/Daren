package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
        radar?.setDormant()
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
        radar?.activateSmooth()
        if (result.success && wasPending && mode == GameModeProfileController.Mode.PERFORMANCE) {
            radar?.playSingularityActivation()
        } else if (!result.success && wasPending && mode == GameModeProfileController.Mode.PERFORMANCE) {
            SingularityActivationSfx.stop()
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
            text = "Gambaran prioritas tiap mode, bukan data sensor langsung."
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
                        if (mode == GameModeProfileController.Mode.PERFORMANCE) {
                            SingularityActivationSfx.play(context.applicationContext)
                        }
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
    private val singularityFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val energyCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val plasmaTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val plasmaParticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val burstPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val coreOrbitRect = RectF()
    private val plasmaOrbitRects = Array(3) { RectF() }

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
    private var applying = false
    private var revealProgress = 1f
    private var revealAnimator: ValueAnimator? = null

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
        GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(245, 248, 255)
        GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255)
        GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(73, 255, 132)
    }

    fun setMode(value: GameModeProfileController.Mode) {
        if (value == mode && displayedValues.contentEquals(valuesFor(value))) return
        val previousMode = mode
        mode = value
        if (value == GameModeProfileController.Mode.PERFORMANCE) {
            // Performance/Singularity stays still between explicit apply feedback.
            pulseAnimator?.cancel()
            pulseAnimator = null
            singularityAnimator?.cancel()
            singularityAnimator = null
            singularityProgress = 0f
            singularitySpin = 0f
            singularityLoop = false
        } else {
            singularityAnimator?.cancel()
            singularityAnimator = null
            singularityProgress = 0f
            singularitySpin = 0f
            singularityLoop = false
            if (isAttachedToWindow && !applying) startPulseLoop()
        }
        morphAnimator?.cancel()
        val startValues = displayedValues.copyOf()
        val targetValues = valuesFor(value)
        val startColor = displayedColor
        val targetColor = colorFor(value)
        morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (value == GameModeProfileController.Mode.PERFORMANCE ||
                previousMode == GameModeProfileController.Mode.PERFORMANCE) 460L else 980L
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

    fun setDormant() {
        applying = true
        revealAnimator?.cancel()
        revealAnimator = null
        revealProgress = 0f
        pulseAnimator?.cancel()
        pulseAnimator = null
        singularityAnimator?.cancel()
        singularityAnimator = null
        singularityProgress = 0f
        singularitySpin = 0f
        singularityLoop = false
        breath = 0f
        updateDynamicPaints()
        invalidate()
    }

    fun activateSmooth() {
        applying = false
        revealAnimator?.cancel()
        revealProgress = 0f
        if (mode != GameModeProfileController.Mode.PERFORMANCE) startPulseLoop()
        revealAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (mode == GameModeProfileController.Mode.PERFORMANCE) 760L else 2_050L
            interpolator = DecelerateInterpolator(1.25f)
            addUpdateListener {
                revealProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    revealProgress = 1f
                    revealAnimator = null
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
            duration = 850L
            interpolator = DecelerateInterpolator(1.45f)
            addUpdateListener {
                singularityProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    singularityProgress = 0f
                    singularitySpin = 0f
                    singularityLoop = false
                    singularityAnimator = null
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!applying && mode != GameModeProfileController.Mode.PERFORMANCE) startPulseLoop()
    }

    private fun startPulseLoop() {
        if (applying || mode == GameModeProfileController.Mode.PERFORMANCE ||
            pulseAnimator?.isRunning == true) return
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = DecelerateInterpolator(1.25f)
            addUpdateListener {
                breath = it.animatedValue as Float
                if (mode == GameModeProfileController.Mode.PERFORMANCE && (singularityLoop || singularityProgress > 0f)) {
                    singularitySpin = (singularitySpin + 2.2f + singularityProgress * 8.5f) % 360f
                } else if (mode != GameModeProfileController.Mode.PERFORMANCE) {
                    singularitySpin = (singularitySpin + 0.8f) % 360f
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
        revealAnimator?.cancel()
        revealAnimator = null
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

        val singularity = mode == GameModeProfileController.Mode.PERFORMANCE
        for (level in 1..4) {
            gridPaint.strokeWidth = dp(if (singularity) 1.05f else 1f)
            gridPaint.color = if (singularity) 0xFF8E9BAF.toInt() else 0xFF68758A.toInt()
            gridPaint.alpha = if (singularity) 78 else 66
            drawPolygon(canvas, cx, cy, radius * level / 4f, gridPaint)
        }
        if (singularity) {
            // The Singularity-only chassis has a bright outer rail and a slow,
            // counter-rotating inner rail. Other profiles keep the quiet radar frame.
            singularityFramePaint.color = Color.argb(205, 239, 245, 255)
            singularityFramePaint.strokeWidth = dp(3.0f)
            drawPolygon(canvas, cx, cy, radius * 1.015f, singularityFramePaint)
            singularityFramePaint.color = Color.argb(76, 188, 202, 222)
            singularityFramePaint.strokeWidth = dp(2.1f)
            canvas.save()
            canvas.rotate(-singularitySpin * 0.18f, cx, cy)
            drawPolygon(canvas, cx, cy, radius * 0.82f, singularityFramePaint)
            canvas.restore()
            for (index in 0 until 6) {
                val angle = -Math.PI.toFloat() / 2f + index * (Math.PI.toFloat() / 3f)
                val x = cx + radius * cos(angle)
                val y = cy + radius * sin(angle)
                nodeGlowPaint.color = Color.argb(72, 245, 249, 255)
                canvas.drawCircle(x, y, dp(4.8f), nodeGlowPaint)
                nodePaint.color = Color.rgb(246, 249, 255)
                canvas.drawCircle(x, y, dp(1.8f), nodePaint)
            }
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
        val singularity = mode == GameModeProfileController.Mode.PERFORMANCE
        val r = dp(if (singularity) 14.5f else 8.8f)

        // During APPLYING this is a dark, still metal sphere with all energy effects off.
        energyCorePaint.style = Paint.Style.FILL
        energyCorePaint.shader = android.graphics.RadialGradient(
            cx - r * 0.22f, cy - r * 0.30f, r * 1.5f,
            intArrayOf(0xFF343A44.toInt(), 0xFF191E27.toInt(), Color.BLACK),
            floatArrayOf(0f, 0.48f, 1f), android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, energyCorePaint)
        energyCorePaint.shader = null
        if (applying || revealProgress <= 0.001f) return

        // Stage 1 — illuminate the core body.
        val layerBounds = RectF(cx - r * 5.4f, cy - r * 5.4f, cx + r * 5.4f, cy + r * 5.4f)
        val coreAlpha = ((revealProgress / 0.38f).coerceIn(0f, 1f) * 255f).toInt()
        val coreLayer = canvas.saveLayerAlpha(layerBounds, coreAlpha)
        drawEnergyCoreActive(canvas, cx, cy)
        canvas.restoreToCount(coreLayer)

        // Stage 2 — the mode-colored orbital rails fade in after the sphere.
        val ringProgress = ((revealProgress - 0.24f) / 0.34f).coerceIn(0f, 1f)
        if (ringProgress > 0f) {
            orbitPaint.style = Paint.Style.STROKE
            orbitPaint.strokeWidth = singularity ? dp(2.7f) : dp(0.9f + ringProgress * 0.55f)
            orbitPaint.color = alphaColor(displayedColor, (210f * ringProgress).toInt())
            val oval = RectF(cx - r * 2.2f, cy - r * 1.05f, cx + r * 2.2f, cy + r * 1.05f)
            canvas.save()
            canvas.rotate(singularitySpin * 0.55f, cx, cy)
            canvas.drawArc(oval, 16f, 138f, false, orbitPaint)
            canvas.restore()
        }

        // Stage 3 — release the selected mode's plasma last, then keep it looping.
        val plasmaProgress = ((revealProgress - 0.56f) / 0.44f).coerceIn(0f, 1f)
        if (plasmaProgress > 0f) {
            val plasmaLayer = canvas.saveLayerAlpha(layerBounds, (255f * plasmaProgress).toInt())
            if (singularity) drawSingularityRails(canvas, cx, cy, r)
            else drawModePlasma(canvas, cx, cy, r)
            canvas.restoreToCount(plasmaLayer)
        }
    }

    /** Static silver-black orbit used by Singularity after its brief apply pulse. */
    private fun drawSingularityRails(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val outer = RectF(cx - r * 2.05f, cy - r * 0.90f, cx + r * 2.05f, cy + r * 0.90f)
        orbitPaint.style = Paint.Style.STROKE
        orbitPaint.strokeWidth = dp(3.0f)
        orbitPaint.strokeCap = Paint.Cap.ROUND
        orbitPaint.color = Color.argb(225, 243, 247, 255)
        canvas.drawOval(outer, orbitPaint)
        val inner = RectF(cx - r * 1.48f, cy - r * 0.62f, cx + r * 1.48f, cy + r * 0.62f)
        orbitPaint.strokeWidth = dp(2.1f)
        orbitPaint.color = Color.argb(155, 170, 185, 208)
        canvas.drawArc(inner, 198f, 144f, false, orbitPaint)
        nodePaint.color = Color.WHITE
        canvas.drawCircle(cx - r * 2.02f, cy, dp(2f), nodePaint)
        canvas.drawCircle(cx + r * 2.02f, cy, dp(2f), nodePaint)
    }

    private fun drawModePlasma(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val phaseRadians = Math.toRadians(singularitySpin.toDouble())
        for (ring in 0..2) {
            val count = 5 + ring * 2
            val radiusX = r * (1.65f + ring * 0.43f)
            val radiusY = r * (0.66f + ring * 0.12f)
            for (index in 0 until count) {
                val angle = phaseRadians * (ring + 1) + index * (Math.PI * 2.0 / count)
                val x = cx + kotlin.math.cos(angle).toFloat() * radiusX
                val y = cy + kotlin.math.sin(angle).toFloat() * radiusY
                val alpha = (132 + (index * 17 + ring * 23) % 112).coerceIn(0, 255)
                plasmaTrailPaint.color = alphaColor(displayedColor, (alpha * 0.38f).toInt())
                plasmaTrailPaint.strokeWidth = dp(1.35f)
                canvas.drawLine(
                    x - kotlin.math.cos(angle - 0.16).toFloat() * dp(4f),
                    y - kotlin.math.sin(angle - 0.16).toFloat() * dp(2.5f),
                    x, y, plasmaTrailPaint
                )
                plasmaParticlePaint.color = alphaColor(displayedColor, alpha)
                canvas.drawCircle(x, y, dp(0.9f + (index % 3) * 0.22f), plasmaParticlePaint)
            }
        }
    }

    private fun drawEnergyCoreActive(canvas: Canvas, cx: Float, cy: Float) {
        val singularity = mode == GameModeProfileController.Mode.PERFORMANCE
        val r = dp(if (singularity) 14.5f else 8.8f)
        val highlightX = cx - r * 0.25f
        val highlightY = cy - r * 0.3f
        energyCorePaint.shader = android.graphics.RadialGradient(
            highlightX, highlightY, r * 1.48f,
            intArrayOf(Color.WHITE, 0xFFE5EAF2.toInt(), 0xFF7A8494.toInt(), 0xFF202631.toInt(), Color.BLACK),
            floatArrayOf(0f, 0.20f, 0.48f, 0.76f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, energyCorePaint)
        energyCorePaint.shader = null

        if (!singularity || (singularityProgress <= 0f && !singularityLoop)) {
            orbitPaint.strokeWidth = dp(if (singularity) 2.7f else 0.85f)
            orbitPaint.color = if (singularity) 0xFFEAF0FA.toInt() else displayedColor
            orbitPaint.alpha = 100
            canvas.drawCircle(cx, cy, r * 1.34f, orbitPaint)
            return
        }

        // Short, low-cost activation pulse: two thick expanding rails, no ray burst.
        coreOrbitRect.set(cx - r * 2.05f, cy - r * 0.90f, cx + r * 2.05f, cy + r * 0.90f)
        orbitPaint.strokeWidth = dp(2.8f)
        orbitPaint.color = Color.WHITE
        orbitPaint.alpha = 225
        canvas.drawArc(coreOrbitRect, 14f, 132f, false, orbitPaint)
        orbitPaint.strokeWidth = dp(2.0f)
        orbitPaint.color = 0xFFAAB7CA.toInt()
        orbitPaint.alpha = 170
        canvas.drawArc(coreOrbitRect, 194f, 128f, false, orbitPaint)

        if (singularityProgress > 0f) {
            val progress = singularityProgress.coerceIn(0f, 1f)
            val fade = (1f - progress).coerceIn(0f, 1f)
            burstPaint.strokeWidth = dp(2.6f)
            burstPaint.color = Color.argb((220f * fade).toInt(), 247, 250, 255)
            canvas.drawCircle(cx, cy, r * (1.55f + progress * 1.5f), burstPaint)
            burstPaint.strokeWidth = dp(2f)
            burstPaint.color = Color.argb((145f * fade).toInt(), 180, 194, 215)
            canvas.drawCircle(cx, cy, r * (2.0f + progress * 1.8f), burstPaint)
        }
    }


    private fun drawPlasmaOrbit(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val phaseRadians = Math.toRadians(singularitySpin.toDouble())
        for (ringIndex in 0..2) {
            val count = when (ringIndex) { 0 -> 8; 1 -> 7; else -> 9 }
            val baseRadius = when (ringIndex) { 0 -> 1.72f; 1 -> 2.28f; else -> 2.82f }
            val speed = ringIndex + 1
            for (index in 0 until count) {
                val angle = phaseRadians * speed + index * (Math.PI * 2.0 / count) + ringIndex * 0.31
                val pulse = 1f + 0.045f * sin(phaseRadians * speed + index * 1.37).toFloat()
                val orbitX = r * baseRadius * pulse
                val orbitY = r * baseRadius * (0.43f + ringIndex * 0.055f) * pulse
                val x = cx + cos(angle).toFloat() * orbitX
                val y = cy + sin(angle).toFloat() * orbitY
                val particleRadius = dp(0.85f + (index % 3) * 0.22f)
                val alpha = 120 + ((index * 17 + ringIndex * 29) % 110)
                plasmaTrailPaint.color = alphaColor(displayedColor, (alpha * 0.34f).toInt())
                plasmaTrailPaint.strokeWidth = particleRadius * 3.4f
                val tail = angle - 0.13
                canvas.drawLine(
                    x - cos(tail).toFloat() * particleRadius * (2.2f + ringIndex),
                    y - sin(tail).toFloat() * particleRadius * (2.2f + ringIndex),
                    x, y, plasmaTrailPaint
                )
                plasmaParticlePaint.color = alphaColor(displayedColor, alpha)
                canvas.drawCircle(x, y, particleRadius, plasmaParticlePaint)
                plasmaParticlePaint.color = alphaColor(displayedColor, (alpha * 0.32f).toInt())
                canvas.drawCircle(x, y, particleRadius * 2.25f, plasmaParticlePaint)
            }
        }
        // Integer angular multipliers mean every particle returns to the same
        // pose at the 360° boundary: continuous motion, no visible restart snap.
        for (index in 0..2) {
            val horizontal = r * (2.0f + index * 0.34f)
            val vertical = r * (0.68f + index * 0.10f)
            val orbit = plasmaOrbitRects[index].apply {
                set(cx - horizontal, cy - vertical, cx + horizontal, cy + vertical)
            }
            plasmaTrailPaint.color = alphaColor(displayedColor, 42 + index * 12)
            plasmaTrailPaint.strokeWidth = dp(0.85f)
            canvas.save()
            canvas.rotate(singularitySpin * (index + 1), cx, cy)
            canvas.drawArc(orbit, 28f + index * 37f, 78f + index * 19f, false, plasmaTrailPaint)
            canvas.restore()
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


