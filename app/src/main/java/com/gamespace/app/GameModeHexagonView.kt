package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Six-axis profile signature with an animated black/white energy core. */
class GameModeHexagonView(context: Context, initialMode: GameModeProfileController.Mode) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plasmaGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val plasmaCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val plasmaOrbitRects = Array(3) { RectF() }
    private val fourDPath = Path()
    private val fourDPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var phase = 0f
    private var displayedMode = initialMode
    private var activationProgress = 0f
    private var activationAnimator: ValueAnimator? = null
    private var transition = 1f
    private var fromValues = valuesFor(initialMode)
    private var toValues = valuesFor(initialMode)
    private var fromColor = colorFor(initialMode)
    private var toColor = colorFor(initialMode)
    private var rotationAnimator: ValueAnimator? = null
    private var morphAnimator: ValueAnimator? = null
    private var applying = false
    private var energyReveal = 1f
    private var revealAnimator: ValueAnimator? = null

    private fun valuesFor(value: GameModeProfileController.Mode): FloatArray = when (value) {
        GameModeProfileController.Mode.PERFORMANCE -> floatArrayOf(.94f, .88f, .98f, .91f, 1.00f, .93f)
        GameModeProfileController.Mode.BALANCED -> floatArrayOf(.72f, .70f, .68f, .72f, .70f, .69f)
        GameModeProfileController.Mode.BATTERY_SAVER -> floatArrayOf(.48f, .54f, .46f, .52f, .49f, .45f)
    }

    private fun colorFor(value: GameModeProfileController.Mode): Int = when (value) {
        GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(239, 244, 252) // silver-white
        GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255)    // blue plasma
        GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(57, 255, 106) // green plasma
    }

    fun setDormant() {
        applying = true
        revealAnimator?.cancel()
        revealAnimator = null
        energyReveal = 0f
        rotationAnimator?.cancel()
        rotationAnimator = null
        phase = 0f
        activationAnimator?.cancel()
        activationAnimator = null
        activationProgress = 0f
        invalidate()
    }

    fun activateSmooth() {
        applying = false
        revealAnimator?.cancel()
        energyReveal = 0f
        if (displayedMode != GameModeProfileController.Mode.PERFORMANCE) startRotationLoop()
        revealAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (displayedMode == GameModeProfileController.Mode.PERFORMANCE) 760L else 2_050L
            interpolator = android.view.animation.DecelerateInterpolator(1.25f)
            addUpdateListener {
                energyReveal = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    energyReveal = 1f
                    revealAnimator = null
                    invalidate()
                }
            })
            start()
        }
    }

    fun setMode(next: GameModeProfileController.Mode, animate: Boolean) {
        val previousMode = displayedMode
        if (next != displayedMode) {
            activationAnimator?.cancel()
            activationAnimator = null
            activationProgress = 0f
            displayedMode = next
        }
        if (next == GameModeProfileController.Mode.PERFORMANCE) {
            // Singularity is deliberately static outside its short apply cue.
            rotationAnimator?.cancel()
            rotationAnimator = null
            phase = 0f
        } else if (isAttachedToWindow && !applying) {
            startRotationLoop()
        }
        fromValues = FloatArray(6) { i -> fromValues[i] + (toValues[i] - fromValues[i]) * transition }
        fromColor = blendColor(fromColor, toColor, transition)
        toValues = valuesFor(next)
        toColor = colorFor(next)
        morphAnimator?.cancel()
        if (animate) {
            transition = 0f
            morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (next == GameModeProfileController.Mode.PERFORMANCE ||
                    previousMode == GameModeProfileController.Mode.PERFORMANCE) 420L else 820L
                interpolator = android.view.animation.DecelerateInterpolator(1.35f)
                addUpdateListener {
                    transition = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            transition = 1f
            invalidate()
        }
    }

    /** Runs only after Android confirms that the Singularity profile was applied. */
    fun playSingularityActivation() {
        if (displayedMode != GameModeProfileController.Mode.PERFORMANCE) return
        activationAnimator?.cancel()
        activationProgress = 0f
        activationAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 850L
            interpolator = android.view.animation.DecelerateInterpolator(1.45f)
            addUpdateListener {
                activationProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    activationProgress = 0f
                    activationAnimator = null
                    invalidate()
                }
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    if (activationAnimator === animation) activationAnimator = null
                }
            })
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!applying && displayedMode != GameModeProfileController.Mode.PERFORMANCE) startRotationLoop()
    }

    private fun startRotationLoop() {
        if (applying || displayedMode == GameModeProfileController.Mode.PERFORMANCE ||
            rotationAnimator?.isRunning == true) return
        rotationAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 5200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        rotationAnimator?.cancel()
        rotationAnimator = null
        morphAnimator?.cancel()
        activationAnimator?.cancel()
        activationAnimator = null
        revealAnimator?.cancel()
        revealAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width * .43f, height * .46f).coerceAtLeast(8f)
        val accent = blendColor(fromColor, toColor, transition)
        val values = FloatArray(6) { i -> fromValues[i] + (toValues[i] - fromValues[i]) * transition }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * density
        val singularity = displayedMode == GameModeProfileController.Mode.PERFORMANCE
        for (ring in 1..3) {
            paint.color = withAlpha(accent, if (singularity) 58 + ring * 7 else 45)
            paint.strokeWidth = (if (singularity) 1.15f else 1f) * density
            drawHex(canvas, cx, cy, radius * ring / 3f, paint)
        }
        if (singularity) {
            // Dedicated Singularity frame: layered hard edges, a counter-rotating inner
            // frame and six luminous corner anchors. All rotations are phase-continuous.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.0f * density
            paint.color = Color.argb(176, 238, 244, 255)
            drawHex(canvas, cx, cy, radius * 1.015f, paint)
            canvas.save()
            canvas.rotate(-phase * 2f, cx, cy)
            paint.strokeWidth = 2.0f * density
            paint.color = Color.argb(112, 171, 190, 215)
            drawHex(canvas, cx, cy, radius * 0.79f, paint)
            canvas.restore()
            paint.style = Paint.Style.FILL
            for (i in 0 until 6) {
                val angle = -PI / 2.0 + i * PI / 3.0
                val x = cx + cos(angle).toFloat() * radius
                val y = cy + sin(angle).toFloat() * radius
                paint.color = Color.argb(54, 245, 249, 255)
                canvas.drawCircle(x, y, 5.2f * density, paint)
                paint.color = Color.argb(235, 245, 249, 255)
                canvas.drawCircle(x, y, 1.8f * density, paint)
            }
        }
        for (i in 0 until 6) {
            val angle = -PI / 2.0 + i * PI / 3.0
            paint.color = withAlpha(accent, 74)
            canvas.drawLine(cx, cy, cx + cos(angle).toFloat() * radius, cy + sin(angle).toFloat() * radius, paint)
        }
        val shape = Path()
        for (i in 0 until 6) {
            val angle = -PI / 2.0 + i * PI / 3.0
            val phaseRadians = Math.toRadians(phase.toDouble())
            val wobble = 1f + .025f * sin(phaseRadians * 3.0 + i * 1.7).toFloat()
            val r = radius * values[i].coerceIn(.25f, 1f) * wobble
            val x = cx + cos(angle).toFloat() * r
            val y = cy + sin(angle).toFloat() * r
            if (i == 0) shape.moveTo(x, y) else shape.lineTo(x, y)
        }
        shape.close()
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(accent, 34)
        canvas.drawPath(shape, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (singularity) 2.5f else 1.5f) * density
        paint.color = withAlpha(accent, 218)
        canvas.drawPath(shape, paint)
        paint.style = Paint.Style.FILL
        paint.color = accent
        for (i in 0 until 6) {
            val angle = -PI / 2.0 + i * PI / 3.0
            val r = radius * values[i].coerceIn(.25f, 1f)
            canvas.drawCircle(cx + cos(angle).toFloat() * r, cy + sin(angle).toFloat() * r, 2.1f * density, paint)
        }
        drawEnergyCore(canvas, cx, cy, radius * .255f, accent)
    }

    private fun drawEnergyCore(canvas: Canvas, cx: Float, cy: Float, r: Float, accent: Int) {
        // Dormant state is intentionally still and dark, with no glowing orbit.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx - r * 0.22f, cy - r * 0.28f, r * 1.5f,
            intArrayOf(0xFF353B45.toInt(), 0xFF171B23.toInt(), Color.BLACK),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 1.12f, paint)
        paint.shader = null
        if (applying || energyReveal <= 0.001f) return

        // First illuminate the sphere. The old mode-specific rendering is kept intact.
        val coreAlpha = ((energyReveal / 0.40f).coerceIn(0f, 1f) * 255f).toInt()
        val bounds = RectF(cx - r * 5.5f, cy - r * 5.5f, cx + r * 5.5f, cy + r * 5.5f)
        val layer = canvas.saveLayerAlpha(bounds, coreAlpha)
        drawEnergyCoreActive(canvas, cx, cy, r, accent)
        canvas.restoreToCount(layer)

        // Then draw the mode-colored orbital ring.
        val ringProgress = ((energyReveal - 0.23f) / 0.33f).coerceIn(0f, 1f)
        if (ringProgress > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (0.85f + ringProgress * 0.55f) * density
            paint.color = withAlpha(accent, (220f * ringProgress).toInt())
            val orbit = RectF(cx - r * 2.2f, cy - r * 0.95f, cx + r * 2.2f, cy + r * 0.95f)
            canvas.save()
            canvas.rotate(phase * 0.55f, cx, cy)
            canvas.drawArc(orbit, 16f, 142f, false, paint)
            canvas.restore()
        }

        // Finally release the moving plasma layer for all three profiles.
        val plasmaProgress = ((energyReveal - 0.56f) / 0.44f).coerceIn(0f, 1f)
        if (plasmaProgress > 0f) {
            val plasmaLayer = canvas.saveLayerAlpha(bounds, (255f * plasmaProgress).toInt())
            when (displayedMode) {
                GameModeProfileController.Mode.PERFORMANCE -> drawSingularityRings(canvas, cx, cy, r)
                GameModeProfileController.Mode.BALANCED -> drawBalancedPlasma(canvas, cx, cy, r)
                GameModeProfileController.Mode.BATTERY_SAVER -> drawSaverPlasma(canvas, cx, cy, r)
            }
            canvas.restoreToCount(plasmaLayer)
        }
    }

    private fun drawEnergyCoreActive(canvas: Canvas, cx: Float, cy: Float, r: Float, accent: Int) {
        val singularity = displayedMode == GameModeProfileController.Mode.PERFORMANCE
        val orbColor = when (displayedMode) {
            GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(245, 248, 255)
            GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255)
            GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(57, 255, 106)
        }

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, r * 2.55f,
            intArrayOf(withAlpha(orbColor, if (singularity) 78 else 58), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 2.55f, paint)
        paint.shader = null

        if (singularity) {
            canvas.save()
            canvas.rotate(phase * 2f, cx, cy)
            paint.shader = RadialGradient(
                cx - r * 0.34f, cy - r * 0.42f, r * 1.58f,
                intArrayOf(Color.WHITE, 0xFFE6EAF1.toInt(), 0xFF87909E.toInt(), 0xFF252A34.toInt(), Color.BLACK),
                floatArrayOf(0f, 0.19f, 0.43f, 0.73f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.7f * density
            paint.color = Color.argb(188, 246, 249, 255)
            val corona = RectF(cx - r * 1.62f, cy - r * 0.76f, cx + r * 1.62f, cy + r * 0.76f)
            canvas.drawArc(corona, 192f, 156f, false, paint)
            paint.color = Color.argb(92, 24, 28, 36)
            canvas.drawArc(corona, 12f, 150f, false, paint)
            canvas.restore()

            val orbit = RectF(cx - r * 2.05f, cy - r * 0.92f, cx + r * 2.05f, cy + r * 0.92f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.25f * density
            paint.color = Color.argb(190, 239, 244, 252)
            canvas.save()
            canvas.rotate(phase, cx, cy)
            canvas.drawArc(orbit, 18f, 108f, false, paint)
            paint.color = Color.argb(110, 92, 101, 117)
            canvas.drawArc(orbit, 198f, 108f, false, paint)
            canvas.restore()

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            val particleAngle = Math.toRadians(phase.toDouble())
            canvas.drawCircle(
                cx + kotlin.math.cos(particleAngle).toFloat() * r * 2.04f,
                cy + kotlin.math.sin(particleAngle).toFloat() * r * 0.92f,
                1.55f * density, paint
            )
            paint.color = Color.argb(210, 16, 19, 26)
            canvas.drawCircle(cx - r * 0.42f, cy + r * 0.54f, 1.3f * density, paint)

            // One short, two-ring pulse replaces the old 22-ray / multi-filament burst.
            if (activationProgress > 0f) {
                val progress = activationProgress.coerceIn(0f, 1f)
                val fade = (1f - progress).coerceIn(0f, 1f)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 3.1f * density
                paint.color = Color.argb((220f * fade).toInt(), 247, 250, 255)
                canvas.drawCircle(cx, cy, r * (1.45f + progress * 1.35f), paint)
                paint.strokeWidth = 2.1f * density
                paint.color = Color.argb((150f * fade).toInt(), 185, 198, 217)
                canvas.drawCircle(cx, cy, r * (1.9f + progress * 1.7f), paint)
            }
            return
        }

        val highlightX = cx - r * 0.34f
        val highlightY = cy - r * 0.42f
        val dark = Color.rgb(
            (Color.red(orbColor) * 0.20f).toInt(),
            (Color.green(orbColor) * 0.20f).toInt(),
            (Color.blue(orbColor) * 0.20f).toInt()
        )
        paint.shader = RadialGradient(
            highlightX, highlightY, r * 1.62f,
            intArrayOf(Color.WHITE, orbColor, dark, Color.BLACK),
            floatArrayOf(0f, 0.28f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(highlightX, highlightY, 1.65f * density, paint)
    }

    /** Blue plasma halo and a few particles orbiting the Balanced core. */
    /** Static, thick silver rails: no particle swarm or continuously rotating 4D filaments. */
    private fun drawSingularityRings(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val orbit = RectF(cx - r * 2.05f, cy - r * 0.88f, cx + r * 2.05f, cy + r * 0.88f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 3.1f * density
        paint.color = Color.argb(225, 241, 246, 255)
        canvas.drawOval(orbit, paint)
        val inner = RectF(cx - r * 1.52f, cy - r * 0.65f, cx + r * 1.52f, cy + r * 0.65f)
        paint.strokeWidth = 2.2f * density
        paint.color = Color.argb(145, 173, 187, 207)
        canvas.drawArc(inner, 195f, 150f, false, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(cx - r * 2.02f, cy - r * 0.12f, 1.8f * density, paint)
        canvas.drawCircle(cx + r * 2.02f, cy + r * 0.12f, 1.8f * density, paint)
    }

    private fun drawBalancedPlasma(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val blue = Color.rgb(49, 200, 255)
        val orbit = RectF(cx - r * 1.9f, cy - r * 0.86f, cx + r * 1.9f, cy + r * 0.86f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.05f * density
        paint.color = Color.argb(150, 49, 200, 255)
        canvas.save()
        canvas.rotate(phase, cx, cy)
        canvas.drawArc(orbit, 18f, 112f, false, paint)
        paint.color = Color.argb(82, 125, 224, 255)
        canvas.drawArc(orbit, 204f, 54f, false, paint)
        canvas.restore()
        val radians = Math.toRadians(phase.toDouble())
        for (index in 0 until 4) {
            val angle = radians + index * (Math.PI / 2.0)
            val px = cx + cos(angle).toFloat() * r * 1.9f
            val py = cy + sin(angle).toFloat() * r * 0.86f
            val tailAngle = angle - 0.16
            plasmaGlowPaint.color = Color.argb(72, 49, 200, 255)
            plasmaGlowPaint.strokeWidth = 2.2f * density
            canvas.drawLine(
                px - cos(tailAngle).toFloat() * 4.2f * density,
                py - sin(tailAngle).toFloat() * 2.5f * density,
                px, py, plasmaGlowPaint
            )
            plasmaCorePaint.color = Color.argb(210, Color.red(blue), Color.green(blue), Color.blue(blue))
            canvas.drawCircle(px, py, 1.05f * density, plasmaCorePaint)
        }
    }

    /** One green plasma loop and one moving spark for the Saver core. */
    private fun drawSaverPlasma(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val green = Color.rgb(57, 255, 106)
        val orbit = RectF(cx - r * 1.82f, cy - r * 0.72f, cx + r * 1.82f, cy + r * 0.72f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.15f * density
        paint.color = Color.argb(175, 57, 255, 106)
        canvas.save()
        canvas.rotate(phase, cx, cy)
        canvas.drawArc(orbit, 24f, 300f, false, paint)
        canvas.restore()
        val angle = Math.toRadians(phase.toDouble())
        val px = cx + cos(angle).toFloat() * r * 1.82f
        val py = cy + sin(angle).toFloat() * r * 0.72f
        plasmaGlowPaint.color = Color.argb(90, 57, 255, 106)
        plasmaGlowPaint.strokeWidth = 3f * density
        canvas.drawLine(
            px - cos(angle - 0.14).toFloat() * 4.6f * density,
            py - sin(angle - 0.14).toFloat() * 2f * density,
            px, py, plasmaGlowPaint
        )
        plasmaCorePaint.color = green
        canvas.drawCircle(px, py, 1.25f * density, plasmaCorePaint)
    }

    private fun drawPlasmaOrbit(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val radians = Math.toRadians(phase.toDouble())
        for (ringIndex in 0..2) {
            val count = when (ringIndex) { 0 -> 8; 1 -> 7; else -> 9 }
            val baseRadius = when (ringIndex) { 0 -> 1.72f; 1 -> 2.28f; else -> 2.82f }
            val speed = ringIndex + 1
            for (index in 0 until count) {
                val angle = radians * speed + index * (Math.PI * 2.0 / count) + ringIndex * 0.31
                val pulse = 1f + 0.045f * sin(radians * speed + index * 1.37).toFloat()
                val orbitX = r * baseRadius * pulse
                val orbitY = r * (baseRadius * (0.43f + ringIndex * 0.055f)) * pulse
                val x = cx + cos(angle).toFloat() * orbitX
                val y = cy + sin(angle).toFloat() * orbitY
                val particleRadius = (0.85f + (index % 3) * 0.28f) * density
                val alpha = 120 + ((index * 17 + ringIndex * 29) % 110)
                plasmaGlowPaint.color = Color.argb((alpha * 0.34f).toInt(), 226, 238, 255)
                plasmaGlowPaint.strokeWidth = particleRadius * 3.4f
                val tail = angle - 0.13
                canvas.drawLine(
                    x - cos(tail).toFloat() * particleRadius * (2.2f + ringIndex),
                    y - sin(tail).toFloat() * particleRadius * (2.2f + ringIndex),
                    x, y, plasmaGlowPaint
                )
                plasmaCorePaint.color = Color.argb(alpha.coerceIn(0, 255), 240, 246, 255)
                canvas.drawCircle(x, y, particleRadius, plasmaCorePaint)
                plasmaCorePaint.color = Color.argb((alpha * 0.32f).toInt(), 255, 255, 255)
                canvas.drawCircle(x, y, particleRadius * 2.25f, plasmaCorePaint)
            }
        }
        drawFourDimensionalPlasma(canvas, cx, cy, r)

        // Reused orbit bounds and integer angular speeds keep the phase wrap seamless
        // without allocating Paint/RectF/list objects on every frame.
        for (index in 0..2) {
            plasmaGlowPaint.color = Color.argb(42 + index * 12, 223, 233, 248)
            plasmaGlowPaint.strokeWidth = 0.85f * density
            val horizontal = r * (2.0f + index * 0.34f)
            val vertical = r * (0.68f + index * 0.10f)
            val orbit = plasmaOrbitRects[index].apply {
                set(cx - horizontal, cy - vertical, cx + horizontal, cy + vertical)
            }
            canvas.save()
            canvas.rotate(phase * (index + 1), cx, cy)
            canvas.drawArc(orbit, 28f + index * 37f, 78f + index * 19f, false, plasmaGlowPaint)
            canvas.restore()
        }
    }

    /**
     * Four projected 4D torus filaments around the silver energy core.
     * Every angular rate is an integer multiple of the master phase, so 360° -> 0°
     * returns to the same frame without a visible reset or a reverse-direction bounce.
     */
    private fun drawFourDimensionalPlasma(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val master = Math.toRadians(phase.toDouble())
        for (strand in 0 until 4) {
            fourDPath.reset()
            val steps = 112
            for (step in 0..steps) {
                val t = step * (Math.PI * 2.0 / steps)
                val u = t + master * (strand + 1)
                val v = t * 2.0 + master * (strand + 2) + strand * 0.42
                val x = kotlin.math.cos(u) * kotlin.math.cos(v)
                val y = kotlin.math.sin(u) * kotlin.math.cos(v)
                val z = kotlin.math.sin(v)
                val w = kotlin.math.sin(t * 3.0 + master * (strand + 3) + strand * 0.61)

                // Rotate in X-W and Y-Z planes before perspective-projecting the 4D point.
                val xwAngle = master * (strand + 1)
                val yzAngle = master * (strand + 2)
                val projectedX = x * kotlin.math.cos(xwAngle) - w * kotlin.math.sin(xwAngle)
                val projectedW = x * kotlin.math.sin(xwAngle) + w * kotlin.math.cos(xwAngle)
                val projectedY = y * kotlin.math.cos(yzAngle) - z * kotlin.math.sin(yzAngle)
                val projectedZ = y * kotlin.math.sin(yzAngle) + z * kotlin.math.cos(yzAngle)
                val perspective = 2.85 / (2.85 - projectedW * 0.62)
                val px = cx + (projectedX * 0.82 + projectedZ * 0.20) * r * perspective
                val py = cy + (projectedY * 0.73 - projectedZ * 0.18) * r * perspective
                if (step == 0) fourDPath.moveTo(px.toFloat(), py.toFloat())
                else fourDPath.lineTo(px.toFloat(), py.toFloat())
            }
            fourDPath.close()
            fourDPaint.color = if (strand % 2 == 0) {
                Color.argb(105 + strand * 20, 244, 248, 255)
            } else {
                Color.argb(82 + strand * 18, 183, 197, 218)
            }
            fourDPaint.strokeWidth = (0.8f + strand * 0.18f) * density
            canvas.drawPath(fourDPath, fourDPaint)
        }
    }

    private fun drawHex(canvas: Canvas, cx: Float, cy: Float, radius: Float, target: Paint) {
        val path = Path()
        for (i in 0 until 6) {
            val angle = -PI / 2.0 + i * PI / 3.0
            val x = cx + cos(angle).toFloat() * radius
            val y = cy + sin(angle).toFloat() * radius
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, target)
    }

    private fun blendColor(a: Int, b: Int, f0: Float): Int {
        val f = f0.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
        )
    }
    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
