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
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Library-only reactor overlay. The core begins dormant, charges once, then uses
 * periodic angular motion so the plasma loop returns to the same pose without a reset snap.
 */
internal class ArkCubePlasmaOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val filament = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var charge = 0f
    private var phase = 0f
    private var chargeAnimator: ValueAnimator? = null
    private var loopAnimator: ValueAnimator? = null

    fun resumeAnimation() {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            charge = 1f
            invalidate()
            return
        }
        if (charge < 1f && chargeAnimator == null) {
            chargeAnimator = ValueAnimator.ofFloat(charge, 1f).apply {
                startDelay = 1_450L
                duration = 2_650L
                interpolator = DecelerateInterpolator(1.35f)
                addUpdateListener {
                    charge = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        charge = 1f
                        chargeAnimator = null
                        invalidate()
                    }
                })
                start()
            }
        } else if (chargeAnimator?.isPaused == true) {
            chargeAnimator?.resume()
        }
        if (loopAnimator == null) {
            loopAnimator = ValueAnimator.ofFloat(phase, phase + 360f).apply {
                startDelay = 4_100L
                duration = 7_200L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = (it.animatedValue as Float) % 360f
                    invalidate()
                }
                start()
            }
        } else if (loopAnimator?.isPaused == true) {
            loopAnimator?.resume()
        }
    }

    fun pauseAnimation() {
        if (chargeAnimator?.isStarted == true && chargeAnimator?.isPaused == false) {
            chargeAnimator?.pause()
        }
        if (loopAnimator?.isStarted == true && loopAnimator?.isPaused == false) {
            loopAnimator?.pause()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resumeAnimation()
    }

    override fun onDetachedFromWindow() {
        chargeAnimator?.cancel()
        chargeAnimator = null
        loopAnimator?.cancel()
        loopAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Align the animated core to the orb already present in the supplied wallpaper.
        val cx = w * 0.735f
        val cy = h * 0.49f
        val r = min(w * 0.084f, h * 0.155f).coerceAtLeast(dp(24f))
        val active = charge.coerceIn(0f, 1f)

        // The red rails and neon in the wallpaper are optically powered down too.
        // This scrim sits below the app UI and fades away as the reactor charges.
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.argb(((1f - active) * 218f).toInt().coerceIn(0, 218), 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)

        // Dormant, unlit central sphere.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx - r * 0.26f, cy - r * 0.31f, r * 1.45f,
            intArrayOf(0xFF22262D.toInt(), 0xFF0B0D12.toInt(), Color.BLACK),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        if (active <= 0.001f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(0.8f)
            paint.color = 0x353F4148
            canvas.drawCircle(cx, cy, r * 1.03f, paint)
            return
        }

        val soft = (active * 255f).toInt().coerceIn(0, 255)
        paint.shader = RadialGradient(
            cx, cy, r * 2.25f,
            intArrayOf(
                Color.argb((soft * 0.32f).toInt(), 255, 20, 66),
                Color.argb((soft * 0.12f).toInt(), 255, 18, 48),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 2.25f, paint)
        paint.shader = null

        // Plasma body fills first; the red filaments and neon rings follow it.
        paint.shader = RadialGradient(
            cx - r * 0.30f, cy - r * 0.35f, r * 1.4f,
            intArrayOf(
                Color.argb(soft, 255, 96, 128),
                Color.argb(soft, 132, 8, 34),
                Color.argb(soft, 28, 2, 9),
                Color.BLACK
            ),
            floatArrayOf(0f, 0.25f, 0.72f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        val ringAlpha = ((active - 0.22f).coerceIn(0f, 1f) * 195f).toInt()
        if (ringAlpha > 0) {
            val oval = RectF(cx - r * 2.0f, cy - r * 0.86f, cx + r * 2.0f, cy + r * 0.86f)
            orbitPaint.color = Color.argb(ringAlpha, 255, 26, 72)
            orbitPaint.strokeWidth = dp(1.35f)
            canvas.save()
            canvas.rotate(phase, cx, cy)
            canvas.drawArc(oval, 18f, 126f, false, orbitPaint)
            orbitPaint.color = Color.argb((ringAlpha * 0.54f).toInt(), 255, 66, 104)
            canvas.drawArc(oval, 205f, 74f, false, orbitPaint)
            canvas.restore()
        }

        val plasmaAlpha = ((active - 0.48f).coerceIn(0f, 1f) * 230f).toInt()
        if (plasmaAlpha > 0) {
            val radians = Math.toRadians(phase.toDouble())
            for (strand in 0 until 3) {
                val path = Path()
                val steps = 54
                for (step in 0..steps) {
                    val t = step * (Math.PI * 2.0 / steps)
                    val angle = t + radians * (strand + 1)
                    val wobble = 1.0 + 0.13 * sin(t * (strand + 2) + radians * (strand + 1))
                    val x = cx + cos(angle).toFloat() * (r * (0.72f + strand * 0.16f) * wobble.toFloat())
                    val y = cy + sin(angle).toFloat() * (r * (0.58f + strand * 0.12f) * wobble.toFloat())
                    if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                filament.color = Color.argb((plasmaAlpha * (0.40f + strand * 0.11f)).toInt(), 255, 30, 78)
                filament.strokeWidth = dp(if (strand == 0) 1.6f else 0.95f)
                canvas.drawPath(path, filament)
            }

            // A bright orbital filament sweeps around the sphere on an exact 360° period.
            val sweep = RectF(cx - r * 2.1f, cy - r * 0.72f, cx + r * 2.1f, cy + r * 0.72f)
            orbitPaint.color = Color.argb(plasmaAlpha, 255, 34, 82)
            orbitPaint.strokeWidth = dp(1.65f)
            canvas.save()
            canvas.rotate(-phase * 0.65f, cx, cy)
            canvas.drawArc(sweep, (phase * 0.7f) % 360f, 112f, false, orbitPaint)
            canvas.restore()

            // Small moving sparks use integer phase multipliers, preserving a seamless loop.
            paint.style = Paint.Style.FILL
            for (index in 0 until 8) {
                val angle = radians * (index % 3 + 1) + index * (Math.PI / 4.0)
                val px = cx + cos(angle).toFloat() * r * (1.25f + (index % 2) * 0.12f)
                val py = cy + sin(angle).toFloat() * r * (0.75f + (index % 3) * 0.08f)
                paint.color = Color.argb(plasmaAlpha, 255, 76 + index * 12, 126 + index * 8)
                canvas.drawCircle(px, py, dp(0.75f + (index % 3) * 0.18f), paint)
            }
        }
    }

    private fun dp(value: Float): Float = value * density
}
