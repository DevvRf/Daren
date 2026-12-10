package com.gamespace.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.sin

/** Compact procedural vinyl disc: no bitmap, blur, shader loop or external artwork required. */
class VinylRecordView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF090B10.toInt() }
    private val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF50545E.toInt()
        alpha = 112
        strokeWidth = resources.displayMetrics.density * 0.7f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8C1833.toInt() }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.8f
        color = 0xFFFF526F.toInt()
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8D9D0.toInt() }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    private var accentColor: Int = 0xFFFF526F.toInt()
    private var spinAnimator: ObjectAnimator? = null

    var active: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (isAttachedToWindow) updateSpin()
            invalidate()
        }

    fun setAccentColor(color: Int) {
        accentColor = color
        accentPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val radius = side * 0.47f
        canvas.drawCircle(cx, cy, radius, discPaint)
        groovePaint.alpha = 74
        for (i in 0..9) {
            val ring = radius * (0.55f + i * 0.041f)
            canvas.drawCircle(cx, cy, ring, groovePaint)
        }
        canvas.drawCircle(cx, cy, radius * 0.98f, accentPaint)
        canvas.drawCircle(cx, cy, radius * 0.36f, labelPaint)
        innerRingPaint.color = accentColor
        innerRingPaint.alpha = 170
        innerRingPaint.strokeWidth = radius * 0.025f
        canvas.drawCircle(cx, cy, radius * 0.29f, innerRingPaint)
        canvas.drawCircle(cx, cy, radius * 0.055f, centerPaint)
        canvas.drawCircle(cx, cy, radius * 0.018f, discPaint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateSpin()
    }

    override fun onDetachedFromWindow() {
        spinAnimator?.cancel()
        spinAnimator = null
        rotation = 0f
        super.onDetachedFromWindow()
    }

    private fun updateSpin() {
        if (active) {
            if (spinAnimator?.isStarted == true) return
            spinAnimator = ObjectAnimator.ofFloat(this, "rotation", rotation, rotation + 360f).apply {
                duration = 22_000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
        } else {
            spinAnimator?.cancel()
            spinAnimator = null
            rotation = 0f
        }
    }
}

/** Low-cost decorative tone bars; redraws only while visible and playing. */
class MusicToneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF526F.toInt()
        style = Paint.Style.FILL
    }
    private var accentColor: Int = 0xFFFF526F.toInt()
    private var frameIntervalMs = 150L

    var active: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    fun setAccentColor(color: Int) {
        accentColor = color
        paint.color = color
        invalidate()
    }

    fun setFrameInterval(milliseconds: Long) {
        frameIntervalMs = milliseconds.coerceIn(100L, 300L)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bars = if (width < resources.displayMetrics.density * 100f) 5 else 9
        val gap = width * 0.035f
        val barWidth = ((width - gap * (bars - 1)) / bars).coerceAtLeast(1f)
        val now = android.os.SystemClock.uptimeMillis() / 410f
        for (index in 0 until bars) {
            val normalized = if (active) {
                (0.18f + 0.78f * ((sin((now + index * 0.92f).toDouble()) + 1.0) / 2.0)).toFloat()
            } else 0.16f + (index % 3) * 0.035f
            val barHeight = (height * normalized).coerceAtLeast(2f)
            val left = index * (barWidth + gap)
            val top = height - barHeight
            paint.alpha = if (active) 210 else 74
            canvas.drawRoundRect(RectF(left, top, left + barWidth, height.toFloat()), barWidth / 2f, barWidth / 2f, paint)
        }
        if (active && isAttachedToWindow) postInvalidateDelayed(frameIntervalMs)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (active) postInvalidateOnAnimation()
    }
}
