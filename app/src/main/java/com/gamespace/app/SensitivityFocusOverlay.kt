package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/** Full-screen focus-zone editor. It only edits the zone geometry; it does not inspect the screen. */
class SensitivityFocusOverlay(
    context: Context,
    initial: SensitivitySettings,
    private val onFinish: (SensitivitySettings?) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val initialSettings = initial
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99040A12.toInt() }
    private val circleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3344D7FF }
    private val circleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF44D7FF.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * density }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 14f * density; isFakeBoldText = true }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD4E5F2.toInt(); textSize = 11f * density }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF17283A.toInt() }
    private val buttonText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 12f * density; isFakeBoldText = true }
    private var centerX = initial.focusCx.toFloat()
    private var centerY = initial.focusCy.toFloat()
    private var radius = initial.focusRadius.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var initialDistance = 0f
    private var initialRadius = radius
    private var pinching = false
    private var buttonPressed = 0

    init {
        isClickable = true
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        canvas.drawCircle(centerX, centerY, radius, circleFill)
        canvas.drawCircle(centerX, centerY, radius, circleStroke)
        canvas.drawCircle(centerX + radius * .707f, centerY + radius * .707f, 9f * density, handlePaint)
        canvas.drawText("FOCUS ZONE", 22f * density, 42f * density, textPaint)
        canvas.drawText("Geser lingkaran untuk memindahkan area · cubit dua jari untuk mengubah radius", 22f * density, 64f * density, subTextPaint)
        canvas.drawText("${centerX.toInt()} px, ${centerY.toInt()} px · radius ${radius.toInt()} px", 22f * density, 86f * density, subTextPaint)
        val top = height - 68f * density
        val left = RectF(width / 2f - 142f * density, top, width / 2f - 8f * density, top + 46f * density)
        val right = RectF(width / 2f + 8f * density, top, width / 2f + 142f * density, top + 46f * density)
        canvas.drawRoundRect(left, 12f * density, 12f * density, buttonPaint)
        canvas.drawRoundRect(right, 12f * density, 12f * density, buttonPaint)
        canvas.drawText("BATAL", left.centerX() - 20f * density, left.centerY() + 4f * density, buttonText)
        canvas.drawText("SELESAI", right.centerX() - 28f * density, right.centerY() + 4f * density, buttonText)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; buttonPressed = buttonAt(event.x, event.y); pinching = false
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    initialDistance = distance(event); initialRadius = radius; pinching = initialDistance > 1f
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pinching && event.pointerCount >= 2) {
                    radius = (initialRadius * (distance(event) / initialDistance)).coerceIn(24f * density, minOf(width, height) * .48f)
                } else if (buttonPressed == 0) {
                    centerX = event.x.coerceIn(radius, (width - radius).coerceAtLeast(radius))
                    centerY = event.y.coerceIn(radius, (height - radius).coerceAtLeast(radius))
                }
                invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                val button = buttonAt(event.x, event.y)
                if (buttonPressed != 0 && button == buttonPressed) {
                    if (button == 1) onFinish(null) else onFinish(initialSettings.copy(
                        focusCx = centerX.toInt(), focusCy = centerY.toInt(), focusRadius = radius.toInt(),
                        screenW = width.coerceAtLeast(1), screenH = height.coerceAtLeast(1)
                    ))
                }
                buttonPressed = 0; pinching = false; performClick(); return true
            }
            MotionEvent.ACTION_CANCEL -> { buttonPressed = 0; pinching = false; return true }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
    private fun buttonAt(x: Float, y: Float): Int {
        val top = height - 68f * density
        if (y !in top..(top + 46f * density)) return 0
        return when {
            x in (width / 2f - 142f * density)..(width / 2f - 8f * density) -> 1
            x in (width / 2f + 8f * density)..(width / 2f + 142f * density) -> 2
            else -> 0
        }
    }
    private fun distance(event: MotionEvent): Float = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)).toFloat()
}
