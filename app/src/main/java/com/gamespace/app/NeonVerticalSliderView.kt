package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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

    init {
        isClickable = true
        isFocusable = false
        setLayerType(LAYER_TYPE_SOFTWARE, null)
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
        glowPaint.setShadowLayer(10f * density, 0f, 0f, accentColor)
        canvas.drawRoundRect(progress, trackWidth, trackWidth, glowPaint)
        glowPaint.clearShadowLayer()
        canvas.drawRoundRect(progress, trackWidth, trackWidth, progressPaint)

        glowPaint.setShadowLayer(7f * density, 0f, 0f, accentColor)
        canvas.drawCircle(centerX, progressTop, 7f * density, glowPaint)
        glowPaint.clearShadowLayer()
        canvas.drawCircle(centerX, progressTop, 6f * density, thumbPaint)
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
