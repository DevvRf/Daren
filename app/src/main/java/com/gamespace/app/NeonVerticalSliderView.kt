package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View

/** Lightweight vertical slider used by the flagship Floating Panel side controls. */
class NeonVerticalSliderView(
    context: Context,
    accent: Int,
    initialValue: Int,
    private val maximum: Int,
    private val onValueChanged: (Int) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private var accentColor = accent
    private var currentValue = initialValue.coerceIn(0, maximum.coerceAtLeast(1))
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF29252D.toInt()
        style = Paint.Style.FILL
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.15f * density
        color = android.graphics.Color.WHITE
        alpha = 105
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f * density
        color = 0xFFCBD2DF.toInt()
        alpha = 65
    }

    init {
        isClickable = true
        isFocusable = false
    }

    fun setAccent(color: Int) {
        accentColor = color
        progressPaint.color = color
        glowPaint.color = color
        invalidate()
    }

    fun setValue(value: Int, notify: Boolean = false) {
        val next = value.coerceIn(0, maximum.coerceAtLeast(1))
        if (next == currentValue) return
        currentValue = next
        invalidate()
        if (notify) onValueChanged(currentValue)
    }

    fun value(): Int = currentValue

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerX = width / 2f
        val trackWidth = 7f * density
        val top = 6f * density
        val bottom = (height - 6f * density).coerceAtLeast(top + 1f)
        val fraction = currentValue.toFloat() / maximum.coerceAtLeast(1)
        val progressTop = bottom - (bottom - top) * fraction

        val track = RectF(centerX - trackWidth / 2f, top, centerX + trackWidth / 2f, bottom)
        canvas.drawRoundRect(track, trackWidth, trackWidth, trackPaint)
        val progress = RectF(centerX - trackWidth / 2f, progressTop, centerX + trackWidth / 2f, bottom)
        progressPaint.shader = LinearGradient(
            0f, progressTop, 0f, bottom,
            intArrayOf(blend(accentColor, android.graphics.Color.WHITE, 0.28f), accentColor,
                blend(accentColor, 0xFF710D32.toInt(), 0.22f)),
            null, Shader.TileMode.CLAMP
        )
        glowPaint.alpha = 54
        val softProgress = RectF(progress).apply { inset(-3.2f * density, -1.5f * density) }
        canvas.drawRoundRect(softProgress, trackWidth, trackWidth, glowPaint)
        glowPaint.alpha = 255
        canvas.drawRoundRect(progress, trackWidth, trackWidth, progressPaint)
        progressPaint.shader = null
        canvas.drawRoundRect(progress, trackWidth, trackWidth, edgePaint)
        for (tick in 1..4) {
            val y = top + (bottom - top) * tick / 5f
            canvas.drawLine(centerX - 7f * density, y, centerX + 7f * density, y, tickPaint)
        }
        glowPaint.alpha = 60
        canvas.drawCircle(centerX, progressTop, 10f * density, glowPaint)
        glowPaint.alpha = 255
        canvas.drawCircle(centerX, progressTop, 6.4f * density, thumbPaint)
        canvas.drawCircle(centerX, progressTop, 3.2f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor })
    }

    private fun blend(from: Int, to: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val a = (android.graphics.Color.alpha(from) * (1f - f) + android.graphics.Color.alpha(to) * f).toInt()
        val r = (android.graphics.Color.red(from) * (1f - f) + android.graphics.Color.red(to) * f).toInt()
        val g = (android.graphics.Color.green(from) * (1f - f) + android.graphics.Color.green(to) * f).toInt()
        val b = (android.graphics.Color.blue(from) * (1f - f) + android.graphics.Color.blue(to) * f).toInt()
        return android.graphics.Color.argb(a, r, g, b)
    }

    private fun updateFromTouch(y: Float) {
        val top = 6f * density
        val bottom = (height - 6f * density).coerceAtLeast(top + 1f)
        val fraction = (1f - ((y - top) / (bottom - top))).coerceIn(0f, 1f)
        setValue((fraction * maximum.coerceAtLeast(1)).toInt(), notify = true)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromTouch(event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                updateFromTouch(event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                updateFromTouch(event.y)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
