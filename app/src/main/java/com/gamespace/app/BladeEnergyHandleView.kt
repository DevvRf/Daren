package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * Compact Blade Energy edge handle. The touch target stays larger than the visible blade,
 * while the rendered mark uses layered glass, bevel, hot core and restrained crimson bloom.
 */
class BladeEnergyHandleView(
    context: Context,
    private val edge: String
) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density

    private val shell = Path()
    private val bevel = Path()
    private val core = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(0.8f)
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(1.25f)
    }
    private val facetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(0.65f)
        color = Color.argb(155, 255, 190, 199)
    }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var breathe = 0.42f
    private var idleAnimator: ValueAnimator? = null

    init {
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startIdlePulse()
    }

    override fun onDetachedFromWindow() {
        idleAnimator?.cancel()
        idleAnimator = null
        super.onDetachedFromWindow()
    }

    private fun startIdlePulse() {
        if (idleAnimator?.isRunning == true) return
        idleAnimator = ValueAnimator.ofFloat(0.34f, 0.72f).apply {
            duration = 2_350L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                breathe = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val fromRight = edge != "left"
        val inward = if (fromRight) -1f else 1f
        val cx = if (fromRight) w - dp(5.2f) else dp(5.2f)
        val top = dp(8f)
        val bottom = h - dp(8f)
        val cy = (top + bottom) * 0.5f
        val bladeHalfHeight = min(dp(40f), (bottom - top) * 0.44f)
        val neck = dp(3.05f)
        val flare = dp(5.15f)
        val point = dp(7.8f)
        val yTop = cy - bladeHalfHeight
        val yBottom = cy + bladeHalfHeight

        shell.reset()
        shell.moveTo(cx, yTop)
        shell.lineTo(cx + inward * neck, yTop + dp(7f))
        shell.lineTo(cx + inward * neck, cy - dp(9f))
        shell.lineTo(cx + inward * flare, cy)
        shell.lineTo(cx + inward * neck, cy + dp(9f))
        shell.lineTo(cx + inward * neck, yBottom - dp(7f))
        shell.lineTo(cx, yBottom)
        shell.lineTo(cx - inward * neck, yBottom - dp(7f))
        shell.lineTo(cx - inward * neck, cy + dp(8f))
        shell.lineTo(cx - inward * point, cy)
        shell.lineTo(cx - inward * neck, cy - dp(8f))
        shell.lineTo(cx - inward * neck, yTop + dp(7f))
        shell.close()

        val intensity = if (isPressed) 1f else breathe
        // Wide bloom is drawn first, under the glass body.
        glowPaint.strokeWidth = dp(if (isPressed) 9.5f else 7.5f)
        glowPaint.color = Color.argb((34 + intensity * 56).toInt(), 255, 18, 58)
        canvas.drawPath(shell, glowPaint)
        glowPaint.strokeWidth = dp(4.1f)
        glowPaint.color = Color.argb((82 + intensity * 82).toInt(), 255, 28, 67)
        canvas.drawPath(shell, glowPaint)

        fillPaint.shader = LinearGradient(
            cx - inward * dp(6f), cy,
            cx + inward * dp(6f), cy,
            intArrayOf(
                Color.argb(235, 17, 9, 15),
                Color.argb(248, 70, 5, 19),
                Color.argb(248, 132, 8, 31),
                Color.argb(238, 19, 8, 16)
            ),
            floatArrayOf(0f, 0.34f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(shell, fillPaint)
        fillPaint.shader = null

        rimPaint.color = Color.argb((150 + intensity * 90).toInt().coerceIn(0, 255), 255, 40, 76)
        canvas.drawPath(shell, rimPaint)

        // A narrow glass reflection runs along the outward bevel.
        bevel.reset()
        bevel.moveTo(cx - inward * dp(2.2f), yTop + dp(8f))
        bevel.lineTo(cx - inward * dp(2.2f), yBottom - dp(8f))
        facetPaint.color = Color.argb((92 + intensity * 80).toInt().coerceIn(0, 255), 255, 191, 203)
        canvas.drawPath(bevel, facetPaint)

        // Bright centre filament and a soft optical pulse.
        core.reset()
        core.moveTo(cx + inward * dp(0.3f), yTop + dp(17f))
        core.lineTo(cx + inward * dp(0.3f), yBottom - dp(17f))
        corePaint.shader = LinearGradient(
            cx, yTop + dp(17f), cx, yBottom - dp(17f),
            intArrayOf(
                Color.argb(80, 255, 36, 76),
                Color.argb((190 + intensity * 65).toInt().coerceIn(0, 255), 255, 111, 135),
                Color.WHITE,
                Color.argb(210, 255, 34, 75)
            ),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(core, corePaint)
        corePaint.shader = null

        pulsePaint.shader = RadialGradient(
            cx + inward * dp(1.5f), cy, dp(if (isPressed) 10f else 7f),
            intArrayOf(Color.argb((42 + intensity * 55).toInt(), 255, 44, 83), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx + inward * dp(1.5f), cy, dp(if (isPressed) 10f else 7f), pulsePaint)
        pulsePaint.shader = null

        // The small inward-facing blade notch is the visual affordance for the handle.
        val arrow = Path().apply {
            moveTo(cx + inward * dp(1.4f), cy - dp(3.4f))
            lineTo(cx + inward * dp(5.6f), cy)
            lineTo(cx + inward * dp(1.4f), cy + dp(3.4f))
        }
        fillPaint.color = Color.argb((170 + intensity * 85).toInt().coerceIn(0, 255), 255, 54, 91)
        canvas.drawPath(arrow, fillPaint)

        // Three micro-cut facets distinguish the blade from an ordinary glowing pill.
        val tickPaint = facetPaint
        tickPaint.color = Color.argb((70 + intensity * 80).toInt().coerceIn(0, 255), 255, 115, 133)
        for (i in 0..2) {
            val yy = yTop + dp(17f + i * 4.2f)
            canvas.drawLine(
                cx - inward * dp(1.6f), yy,
                cx - inward * dp(0.3f), yy - dp(1.7f),
                tickPaint
            )
        }
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()
    }
}
