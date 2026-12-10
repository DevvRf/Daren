package com.gamespace.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Lightweight graphite-first surface with selective neon line accents.
 * It deliberately avoids a continuous glowing outline or a solid neon fill.
 */
class GameSuiteLineDrawable(
    private val accentColor: Int,
    private val cornerRadiusPx: Float,
    private val fillColor: Int = Color.argb(226, 12, 13, 18),
    private val emphasis: Float = 1f
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(145, 126, 132, 145)
        strokeWidth = 0.8f
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    fun withAccent(color: Int): GameSuiteLineDrawable =
        GameSuiteLineDrawable(color, cornerRadiusPx, fillColor, emphasis)

    private var drawableAlpha = 255
    private var pressed = false
    private var enabled = true

    override fun draw(canvas: Canvas) {
        val bounds = RectF(bounds).apply { inset(0.7f, 0.7f) }
        if (bounds.width() <= 0f || bounds.height() <= 0f) return

        fillPaint.alpha = (Color.alpha(fillColor) * drawableAlpha / 255f).toInt()
        canvas.drawRoundRect(bounds, cornerRadiusPx, cornerRadiusPx, fillPaint)

        basePaint.alpha = (if (enabled) 142 else 58) * drawableAlpha / 255
        basePaint.strokeWidth = 0.75f
        canvas.drawRoundRect(bounds, cornerRadiusPx, cornerRadiusPx, basePaint)

        val outline = Path().apply {
            addRoundRect(bounds, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        }
        val measure = PathMeasure(outline, false)
        val length = measure.length
        if (length > 0f) {
            val scale = if (!enabled) 0.25f else if (pressed) 1.12f else 1f
            drawAccentSegment(canvas, measure, length, 0.025f, 0.155f, 1.35f, 0.23f, scale)
            drawAccentSegment(canvas, measure, length, 0.545f, 0.605f, 1.9f, 0.36f, scale)
        }
    }

    private fun drawAccentSegment(
        canvas: Canvas,
        measure: PathMeasure,
        totalLength: Float,
        start: Float,
        end: Float,
        width: Float,
        glowWidth: Float,
        stateScale: Float
    ) {
        val segment = Path()
        if (!measure.getSegment(totalLength * start, totalLength * end, segment, true)) return
        val accentAlpha = (if (pressed) 235 else 190) * emphasis.coerceIn(0.15f, 1.25f) * stateScale
        glowPaint.color = accentColor
        glowPaint.alpha = (accentAlpha * 0.34f * drawableAlpha / 255f).toInt().coerceIn(0, 132)
        glowPaint.strokeWidth = width + glowWidth * 2.7f
        canvas.drawPath(segment, glowPaint)

        linePaint.color = accentColor
        linePaint.alpha = (accentAlpha * drawableAlpha / 255f).toInt().coerceIn(0, 255)
        linePaint.strokeWidth = width * if (pressed) 1.2f else 0.82f
        canvas.drawPath(segment, linePaint)
    }

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        basePaint.colorFilter = colorFilter
        glowPaint.colorFilter = colorFilter
        linePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val nextPressed = state.contains(android.R.attr.state_pressed)
        val nextEnabled = state.contains(android.R.attr.state_enabled)
        if (pressed == nextPressed && enabled == nextEnabled) return false
        pressed = nextPressed
        enabled = nextEnabled
        invalidateSelf()
        return true
    }
}
