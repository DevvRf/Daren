package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Premium energy-core CPU gauge. Its animation is lifecycle-bound to the visible panel. */
class HudCpuGaugeView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private var usagePercent: Float? = null
    private var accentColor = Color.rgb(70, 210, 255)
    private var phaseDegrees = 0f
    private var energyAnimator: ValueAnimator? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#202B38")
    }
    private val outerTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#263747")
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeWidth = 1f * density
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#91A0B5")
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private val microPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7C8799")
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    init { setAccent(GameSuiteTheme.color(context)) }

    fun setUsage(value: Float?) {
        val next = value?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)
        if (usagePercent == next) return
        usagePercent = next
        invalidate()
    }

    fun setAccent(color: Int) {
        accentColor = color
        arcPaint.color = color
        glowPaint.color = Color.argb(78, Color.red(color), Color.green(color), Color.blue(color))
        tickPaint.color = Color.argb(135, Color.red(color), Color.green(color), Color.blue(color))
        invalidate()
    }

    private fun startEnergyLoop() {
        if (!isAttachedToWindow || energyAnimator?.isRunning == true) return
        energyAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 4_800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phaseDegrees = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopEnergyLoop() {
        energyAnimator?.cancel()
        energyAnimator = null
        phaseDegrees = 0f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startEnergyLoop()
    }

    override fun onDetachedFromWindow() {
        stopEnergyLoop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height * 0.48f
        val radius = min(width * 0.34f, height * 0.39f).coerceAtLeast(16f * density)
        val stroke = (radius * 0.105f).coerceIn(3.2f * density, 7f * density)
        val bounds = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        outerTrackPaint.strokeWidth = 1.1f * density
        trackPaint.strokeWidth = stroke
        glowPaint.strokeWidth = stroke * 2.5f
        arcPaint.strokeWidth = stroke
        canvas.drawArc(bounds, 135f, 270f, false, outerTrackPaint)
        canvas.drawArc(bounds, 135f, 270f, false, trackPaint)

        // Precision tick marks along the energy path.
        for (index in 0..30) {
            val angle = Math.toRadians(135.0 + index * 9.0)
            val major = index % 5 == 0
            val inner = radius + (if (major) 7f else 8.5f) * density
            val outer = radius + (if (major) 12.5f else 10.5f) * density
            tickPaint.alpha = if (major) 178 else 85
            canvas.drawLine(
                cx + cos(angle).toFloat() * inner,
                cy + sin(angle).toFloat() * inner,
                cx + cos(angle).toFloat() * outer,
                cy + sin(angle).toFloat() * outer,
                tickPaint
            )
        }

        val usage = usagePercent
        if (usage != null) {
            val sweep = 270f * usage / 100f
            if (sweep > 0f) {
                canvas.drawArc(bounds, 135f, sweep, false, glowPaint)
                arcPaint.shader = LinearGradient(
                    cx - radius, cy - radius, cx + radius, cy + radius,
                    intArrayOf(
                        Color.rgb(Color.red(accentColor) / 2, Color.green(accentColor) / 2, Color.blue(accentColor) / 2),
                        accentColor,
                        Color.rgb(244, 249, 255)
                    ),
                    floatArrayOf(0f, 0.74f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawArc(bounds, 135f, sweep, false, arcPaint)
                arcPaint.shader = null

                val cometAngle = Math.toRadians((135f + sweep * ((phaseDegrees % 125f) / 125f)).toDouble())
                val cometX = cx + cos(cometAngle).toFloat() * radius
                val cometY = cy + sin(cometAngle).toFloat() * radius
                particlePaint.color = Color.WHITE
                canvas.drawCircle(cometX, cometY, (stroke * 0.58f).coerceAtLeast(2.2f * density), particlePaint)
                particlePaint.color = accentColor
                particlePaint.alpha = 72
                canvas.drawCircle(cometX, cometY, (stroke * 1.45f).coerceAtLeast(4f * density), particlePaint)
                particlePaint.alpha = 255
            }
        }

        // Recessed reactor core with a small orbit ring; real telemetry remains explicit.
        val coreRadius = radius * 0.49f
        corePaint.shader = RadialGradient(
            cx - coreRadius * 0.24f, cy - coreRadius * 0.30f, coreRadius * 1.45f,
            intArrayOf(Color.WHITE, accentColor, Color.rgb(17, 27, 39), Color.rgb(7, 10, 16)),
            floatArrayOf(0f, 0.24f, 0.70f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, coreRadius, corePaint)
        corePaint.shader = null
        orbitPaint.color = Color.argb(150, 219, 239, 255)
        orbitPaint.strokeWidth = 1f * density
        val orbitBounds = RectF(cx - coreRadius * 1.48f, cy - coreRadius * 0.46f,
            cx + coreRadius * 1.48f, cy + coreRadius * 0.46f)
        canvas.save()
        canvas.rotate(phaseDegrees, cx, cy)
        canvas.drawArc(orbitBounds, 205f, 124f, false, orbitPaint)
        orbitPaint.alpha = 80
        canvas.drawArc(orbitBounds, 25f, 52f, false, orbitPaint)
        canvas.restore()
        orbitPaint.alpha = 255

        valuePaint.textSize = (radius * 0.62f).coerceIn(18f * density, 31f * density)
        valuePaint.setShadowLayer(5f * density, 0f, 0f, Color.argb(125,
            Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
        val value = usage?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—"
        canvas.drawText(value, cx, cy + valuePaint.textSize * 0.31f, valuePaint)
        valuePaint.clearShadowLayer()

        labelPaint.textSize = 7f * density
        canvas.drawText("CPU CORE LOAD", cx, cy + radius * 0.76f, labelPaint)
        microPaint.textSize = 5.8f * density
        microPaint.color = Color.argb(185, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        canvas.drawText(if (usage == null) "SENSOR WAIT" else "ENERGY TELEMETRY  /  LIVE",
            cx, height - 3f * density, microPaint)
    }
}
