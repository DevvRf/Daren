package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Lightweight hardware-accelerated gear; continuous rotation uses a linear clock for even motion. */
class PerformanceGearView(context: Context) : View(context) {
    private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8CB8FF.toInt(); style = Paint.Style.FILL }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF101B2C.toInt(); style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var rotation = 0f
    private var animator: ValueAnimator? = null

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun startSmooth() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { rotation = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    fun stopSmooth() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * .39f
        glowPaint.shader = RadialGradient(cx, cy, radius * 1.65f,
            intArrayOf(0x553D82E8, 0x223D82E8, 0x003D82E8), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius * 1.65f, glowPaint)
        canvas.save()
        canvas.rotate(rotation, cx, cy)
        val path = Path()
        val teeth = 12
        for (i in 0 until teeth * 4) {
            val angle = (i * 2.0 * PI / (teeth * 4)).toFloat()
            val r = when (i % 4) { 0, 1 -> radius; else -> radius * .78f }
            val x = cx + cos(angle) * r
            val y = cy + sin(angle) * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, gearPaint)
        canvas.drawCircle(cx, cy, radius * .43f, innerPaint)
        canvas.drawCircle(cx, cy, radius * .23f, gearPaint)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        stopSmooth()
        super.onDetachedFromWindow()
    }
}
