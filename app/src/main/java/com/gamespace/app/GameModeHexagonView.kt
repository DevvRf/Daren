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
    private var phase = 0f
    private var transition = 1f
    private var fromValues = valuesFor(initialMode)
    private var toValues = valuesFor(initialMode)
    private var fromColor = colorFor(initialMode)
    private var toColor = colorFor(initialMode)
    private var rotationAnimator: ValueAnimator? = null
    private var morphAnimator: ValueAnimator? = null

    private fun valuesFor(value: GameModeProfileController.Mode): FloatArray = when (value) {
        GameModeProfileController.Mode.PERFORMANCE -> floatArrayOf(.94f, .88f, .98f, .91f, 1.00f, .93f)
        GameModeProfileController.Mode.BALANCED -> floatArrayOf(.72f, .70f, .68f, .72f, .70f, .69f)
        GameModeProfileController.Mode.BATTERY_SAVER -> floatArrayOf(.48f, .54f, .46f, .52f, .49f, .45f)
    }

    private fun colorFor(value: GameModeProfileController.Mode): Int = when (value) {
        GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(239, 244, 252)
        GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255)
        GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(102, 230, 153)
    }

    fun setMode(next: GameModeProfileController.Mode, animate: Boolean) {
        fromValues = FloatArray(6) { i -> fromValues[i] + (toValues[i] - fromValues[i]) * transition }
        fromColor = blendColor(fromColor, toColor, transition)
        toValues = valuesFor(next)
        toColor = colorFor(next)
        morphAnimator?.cancel()
        if (animate) {
            transition = 0f
            morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 820L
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

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (rotationAnimator?.isRunning == true) return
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
        for (ring in 1..3) {
            paint.color = withAlpha(accent, 45)
            drawHex(canvas, cx, cy, radius * ring / 3f, paint)
        }
        for (i in 0 until 6) {
            val angle = -PI / 2.0 + i * PI / 3.0
            paint.color = withAlpha(accent, 74)
            canvas.drawLine(cx, cy, cx + cos(angle).toFloat() * radius, cy + sin(angle).toFloat() * radius, paint)
        }
        val shape = Path()
        for (i in 0 until 6) {
            val angle = -PI / 2.0 + i * PI / 3.0
            val wobble = 1f + .025f * sin(phase * .035f + i * 1.7f)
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
        paint.strokeWidth = 1.5f * density
        paint.color = withAlpha(accent, 218)
        canvas.drawPath(shape, paint)
        paint.style = Paint.Style.FILL
        paint.color = accent
        for (i in 0 until 6) {
            val angle = -PI / 2.0 + i * PI / 3.0
            val r = radius * values[i].coerceIn(.25f, 1f)
            canvas.drawCircle(cx + cos(angle).toFloat() * r, cy + sin(angle).toFloat() * r, 2.1f * density, paint)
        }
        drawEnergyCore(canvas, cx, cy, radius * .205f, accent)
    }

    private fun drawEnergyCore(canvas: Canvas, cx: Float, cy: Float, r: Float, accent: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx - r * .20f, cy - r * .24f, r * 1.3f,
            intArrayOf(Color.WHITE, 0xFFBFC7D4.toInt(), 0xFF343B49.toInt(), Color.BLACK),
            floatArrayOf(0f, .24f, .62f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
        val orbit = RectF(cx - r * 1.75f, cy - r * 1.18f, cx + r * 1.75f, cy + r * 1.18f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * density
        paint.color = Color.argb(205, 244, 247, 255)
        canvas.save()
        canvas.rotate(phase, cx, cy)
        canvas.drawArc(orbit, 16f, 108f, false, paint)
        paint.color = Color.argb(190, 12, 15, 22)
        canvas.drawArc(orbit, 196f, 112f, false, paint)
        canvas.restore()
        paint.strokeWidth = 1f * density
        paint.color = withAlpha(accent, 220)
        val inner = RectF(cx - r * 1.36f, cy - r * 1.36f, cx + r * 1.36f, cy + r * 1.36f)
        canvas.save()
        canvas.rotate(-phase * 1.42f, cx, cy)
        canvas.drawArc(inner, 205f, 72f, false, paint)
        canvas.drawArc(inner, 25f, 52f, false, paint)
        canvas.restore()
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(cx - r * .46f, cy - r * .56f, 1.5f * density, paint)
        paint.color = Color.BLACK
        canvas.drawCircle(cx + r * .48f, cy + r * .40f, 1.8f * density, paint)
        paint.color = withAlpha(accent, 205)
        for (i in 0 until 6) {
            val angle = phase * .025f + i * (PI / 3.0)
            val orbitR = r * (1.46f + .12f * sin(phase * .055f + i))
            canvas.drawCircle(cx + cos(angle).toFloat() * orbitR, cy + sin(angle).toFloat() * orbitR, 1.3f * density, paint)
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
