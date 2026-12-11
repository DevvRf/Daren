package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.util.Locale
import kotlin.math.min

/** Compact CPU-load dial used by the Core Engine deck. */
class HudCpuGaugeView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private var usagePercent: Float? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#202B38")
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6EBF2")
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7C8799")
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }

    init { setAccent(GameSuiteTheme.color(context)) }

    fun setUsage(value: Float?) {
        val next = value?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)
        if (usagePercent == next) return
        usagePercent = next
        invalidate()
    }

    fun setAccent(color: Int) {
        arcPaint.color = color
        glowPaint.color = Color.argb(55, Color.red(color), Color.green(color), Color.blue(color))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height * 0.52f
        val radius = min(width * 0.34f, height * 0.40f).coerceAtLeast(16f * density)
        val stroke = (radius * 0.13f).coerceIn(4f * density, 9f * density)
        val bounds = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        trackPaint.strokeWidth = stroke
        glowPaint.strokeWidth = stroke * 2.4f
        arcPaint.strokeWidth = stroke
        canvas.drawArc(bounds, 135f, 270f, false, trackPaint)

        usagePercent?.let { value ->
            val sweep = 270f * value / 100f
            if (sweep > 0f) {
                canvas.drawArc(bounds, 135f, sweep, false, glowPaint)
                canvas.drawArc(bounds, 135f, sweep, false, arcPaint)
            }
        }

        valuePaint.textSize = (radius * 0.68f).coerceIn(20f * density, 35f * density)
        val value = usagePercent?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—"
        val valueBaseline = cy + valuePaint.textSize * 0.28f
        canvas.drawText(value, cx, valueBaseline, valuePaint)

        labelPaint.textSize = 7.8f * density
        canvas.drawText("BEBAN CPU", cx, valueBaseline + 12f * density, labelPaint)
    }
}
