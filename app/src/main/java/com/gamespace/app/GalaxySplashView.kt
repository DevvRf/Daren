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
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Full-screen crimson event-horizon animation for the six-second Game Suite boot sequence. */
class GalaxySplashView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private data class Star(val x: Float, val y: Float, val size: Float, val depth: Float, val phase: Float)
    private data class Dust(val angle: Float, val radius: Float, val speed: Float, val size: Float)
    private val random = Random(73021)
    private val stars = List(190) {
        Star(random.nextFloat(), random.nextFloat(), 0.45f + random.nextFloat() * 1.65f,
            0.25f + random.nextFloat() * 0.75f, random.nextFloat() * 6.28f)
    }
    private val dust = List(100) {
        Dust(random.nextFloat() * 6.28318f, 0.16f + random.nextFloat() * 0.8f,
            0.45f + random.nextFloat() * 1.5f, 0.7f + random.nextFloat() * 2.2f)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val diskRect = RectF()
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator != null || !ValueAnimator.areAnimatorsEnabled()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6000L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { if (progress < 1f) { progress = it.animatedValue as Float } }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = progress
        val cx = w * 0.69f
        val cy = h * 0.51f
        val base = min(w, h)
        val suck = ((p - 0.70f) / 0.30f).coerceIn(0f, 1f)
        val radius = base * (0.155f + suck * 0.055f)

        canvas.drawColor(Color.rgb(2, 2, 8))
        paint.shader = RadialGradient(cx, cy, base * 0.92f,
            intArrayOf(Color.rgb(39, 5, 20), Color.rgb(12, 3, 13), Color.rgb(2, 2, 8)),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint); paint.shader = null

        // Distant crimson nebula clouds.
        drawGlow(canvas, w * 0.28f, h * 0.22f, base * 0.52f, Color.rgb(105, 5, 35), 58)
        drawGlow(canvas, w * 0.86f, h * 0.82f, base * 0.42f, Color.rgb(95, 3, 28), 42)
        drawGlow(canvas, w * 0.46f, h * 0.78f, base * 0.30f, Color.rgb(52, 8, 39), 30)

        // Deep starfield and fast starfall streaks, all converging on the event horizon.
        for (star in stars) {
            val drift = (p * (0.018f + star.depth * 0.055f))
            var x = ((star.x + drift * (0.4f + star.y)) % 1f) * w
            var y = (star.y + p * star.depth * 0.08f) % 1f * h
            val dx = cx - x; val dy = cy - y
            val distance = kotlin.math.sqrt(dx * dx + dy * dy)
            val near = (1f - distance / (base * 0.82f)).coerceIn(0f, 1f)
            val pull = p * p * near * (0.28f + star.depth * 0.52f)
            x += dx * pull; y += dy * pull
            val twinkle = 0.48f + 0.52f * sin(star.phase + p * 17f)
            val alpha = (105f + twinkle * 145f).toInt().coerceIn(0, 250)
            paint.color = if (star.depth > 0.72f) Color.argb(alpha, 255, 160, 180) else Color.argb(alpha, 220, 215, 235)
            paint.strokeWidth = max(0.7f, star.size * density)
            if (p > 0.12f && distance < base * 0.70f) {
                val trail = (2f + p * 22f * star.depth) * density
                canvas.drawLine(x - dx / max(1f, distance) * trail, y - dy / max(1f, distance) * trail, x, y, paint)
            } else canvas.drawCircle(x, y, star.size * density, paint)
        }

        // Rotating, warped accretion disk.
        canvas.save()
        canvas.rotate(-13f + p * 34f, cx, cy)
        canvas.scale(1f, 0.43f, cx, cy)
        diskRect.set(cx - radius * 2.9f, cy - radius * 2.9f, cx + radius * 2.9f, cy + radius * 2.9f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = radius * 0.58f
        paint.shader = LinearGradient(diskRect.left, diskRect.top, diskRect.right, diskRect.bottom,
            intArrayOf(Color.TRANSPARENT, Color.rgb(105, 0, 25), Color.rgb(255, 22, 68), Color.rgb(255, 150, 170), Color.rgb(130, 0, 35), Color.TRANSPARENT),
            floatArrayOf(0f, 0.19f, 0.38f, 0.50f, 0.68f, 1f), Shader.TileMode.CLAMP)
        canvas.drawOval(diskRect, paint)
        paint.shader = null
        paint.strokeWidth = max(1.2f * density, radius * 0.07f)
        paint.color = Color.argb(180, 255, 45, 85)
        canvas.drawOval(diskRect, paint)
        canvas.restore()
        paint.style = Paint.Style.FILL

        // Dense orbiting debris spirals inward.
        for (particle in dust) {
            val angle = particle.angle + p * particle.speed * 8.2f
            val inward = (1f - p * (0.34f + particle.speed * 0.12f)).coerceAtLeast(0.12f)
            val r = base * particle.radius * inward
            val x = cx + cos(angle) * r * 1.48f
            val y = cy + sin(angle) * r * 0.62f
            paint.color = if (particle.size > 2f) Color.argb(210, 255, 65, 105) else Color.argb(150, 255, 175, 190)
            paint.strokeWidth = particle.size * density
            canvas.drawLine(x, y, x - cos(angle) * particle.size * 5f * density,
                y - sin(angle) * particle.size * 2.2f * density, paint)
        }

        // Event horizon and gravitational lens glow.
        drawGlow(canvas, cx, cy, radius * 2.5f, Color.rgb(255, 0, 48), (115 + p * 70).toInt())
        paint.shader = RadialGradient(cx, cy, radius * 1.22f,
            intArrayOf(Color.rgb(0, 0, 0), Color.rgb(0, 0, 2), Color.argb(0, 0, 0, 0)),
            floatArrayOf(0f, 0.78f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius * 1.22f, paint); paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * density
        paint.color = Color.argb(205, 255, 75, 112)
        canvas.drawCircle(cx, cy, radius * 1.12f, paint)
        paint.style = Paint.Style.FILL

        // Final plunge: a red gravitational tunnel expands to swallow the frame.
        if (suck > 0f) {
            paint.shader = RadialGradient(cx, cy, base * (0.18f + suck * 1.25f),
                intArrayOf(Color.BLACK, Color.argb((suck * 225).toInt(), 5, 0, 5), Color.TRANSPARENT),
                floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint); paint.shader = null
            paint.color = Color.argb((suck * 245).toInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, w, h, paint)
        }
    }

    private fun drawGlow(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int, alpha: Int) {
        paint.shader = RadialGradient(x, y, radius,
            intArrayOf(Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius, paint)
        paint.shader = null
    }
}
