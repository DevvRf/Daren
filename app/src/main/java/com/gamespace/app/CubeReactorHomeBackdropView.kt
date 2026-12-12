package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** Low-cost animated portrait backdrop: reactor rings, perspective grid and sparse particles. */
class CubeReactorHomeBackdropView(context: Context) : View(context) {
    private data class Particle(val x: Float, val y: Float, val speed: Float, val radius: Float, val phase: Float)
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = dp(0.7f) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rings = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1f) }
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particles = List(28) {
        val random = Random(it * 137 + 29)
        Particle(random.nextFloat(), random.nextFloat(), 0.012f + random.nextFloat() * 0.03f,
            0.7f + random.nextFloat() * 1.4f, random.nextFloat() * 6.28f)
    }
    private var shader: Shader? = null
    private var started = SystemClock.uptimeMillis()
    private var running = false

    init { setLayerType(View.LAYER_TYPE_HARDWARE, null) }

    fun start() {
        if (running) return
        running = true
        started = SystemClock.uptimeMillis()
        invalidate()
    }

    fun stop() { running = false }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shader = RadialGradient(w * 0.52f, h * 0.29f, max(w, h) * 0.72f,
            intArrayOf(Color.rgb(40, 10, 26), Color.rgb(9, 13, 22), Color.rgb(3, 5, 10)),
            floatArrayOf(0f, 0.47f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (SystemClock.uptimeMillis() - started) / 1000f
        glow.shader = shader
        canvas.drawRect(0f, 0f, w, h, glow)
        glow.shader = null
        glow.shader = LinearGradient(0f, h * 0.45f, w, h,
            intArrayOf(Color.TRANSPARENT, Color.argb(27, 30, 94, 120), Color.argb(4, 20, 40, 65)),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, h * 0.42f, w, h, glow)
        glow.shader = null

        val offset = (t * dp(7f)) % dp(34f)
        grid.color = Color.argb(19, 118, 154, 184)
        for (i in -1..18) {
            val y = h * 0.54f + i * dp(34f) + offset
            if (y in 0f..h) canvas.drawLine(0f, y, w, y, grid)
        }
        for (i in -9..9) canvas.drawLine(w * 0.5f + i * dp(8f), h * 0.38f,
            w * 0.5f + i * dp(34f), h, grid)

        val cx = w * 0.5f
        val cy = h * 0.30f
        val pulse = (sin(t * 1.1f) + 1f) * 0.5f
        rings.color = Color.argb((27 + pulse * 24).toInt(), 238, 49, 91)
        canvas.drawCircle(cx, cy, dp(91f) + pulse * dp(8f), rings)
        rings.color = Color.argb(31, 104, 164, 199)
        canvas.drawCircle(cx, cy, dp(117f), rings)
        rings.color = Color.argb(18, 238, 62, 97)
        canvas.drawCircle(cx, cy, dp(143f) - pulse * dp(5f), rings)

        particles.forEach { p ->
            val travel = (t * p.speed + p.phase).rem(1f)
            val x = (p.x * w + sin(t * 0.5f + p.phase) * dp(8f)).coerceIn(0f, w)
            val rawY = p.y * h - travel * dp(30f)
            val y = if (rawY < 0f) rawY + h else rawY
            val alpha = (17 + (sin(t * 1.4f + p.phase) + 1f) * 28).toInt().coerceIn(12, 68)
            dots.color = if (p.phase.toInt() % 2 == 0) Color.argb(alpha, 245, 74, 108)
                else Color.argb(alpha, 89, 174, 216)
            canvas.drawCircle(x, y, dp(p.radius), dots)
        }
        if (running) postInvalidateDelayed(40L)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
