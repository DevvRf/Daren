package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Adds a calm nebula atmosphere and subtle parallax stars only inside Ambient Space. */
class AmbientBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private data class Star(val x: Float, val y: Float, val radius: Float, val phase: Float, val speed: Float)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val path = Path()
    private val handler = Handler(Looper.getMainLooper())
    private val random = Random(0x5A17C0DE)
    private val stars = List(92) {
        Star(random.nextFloat(), random.nextFloat(), 0.35f + random.nextFloat() * 1.25f, random.nextFloat() * 6.28f, 0.18f + random.nextFloat() * 0.48f)
    }
    private var running = false
    private var startedAt = 0L
    private var nebulaLeft: Shader? = null
    private var nebulaRight: Shader? = null
    private var haloPlanet: Shader? = null

    private val frame = object : Runnable {
        override fun run() {
            if (!running || !isAttachedToWindow) return
            invalidate()
            handler.postDelayed(this, FRAME_MS)
        }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    fun pauseBackdrop() {
        running = false
        handler.removeCallbacks(frame)
    }

    fun resumeBackdrop() {
        if (running || !isAttachedToWindow || !animationsAllowed()) return
        if (startedAt == 0L) startedAt = SystemClock.uptimeMillis()
        running = true
        handler.removeCallbacks(frame)
        handler.post(frame)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resumeBackdrop()
    }

    override fun onDetachedFromWindow() {
        pauseBackdrop()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        nebulaLeft = RadialGradient(w * 0.18f, h * 0.72f, w * 0.62f,
            intArrayOf(0x263F83C7, 0x142E5BA3, 0x002E5BA3), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
        nebulaRight = RadialGradient(w * 0.83f, h * 0.26f, h * 0.78f,
            intArrayOf(0x1C5B70C8, 0x112D4E9A, 0x002D4E9A), floatArrayOf(0f, 0.54f, 1f), Shader.TileMode.CLAMP)
        haloPlanet = RadialGradient(w * 0.82f, h * 0.24f, h * 0.35f,
            intArrayOf(0x1A87C9F2, 0x0A72A3DB, 0x0072A3DB), floatArrayOf(0f, 0.66f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val elapsed = ((SystemClock.uptimeMillis() - startedAt).coerceAtLeast(0L) / 1000f)
        paint.style = Paint.Style.FILL
        paint.shader = nebulaLeft
        paint.color = Color.WHITE
        val driftX = sin(elapsed * 0.018f) * w * 0.012f
        val driftY = cos(elapsed * 0.014f) * h * 0.010f
        canvas.save()
        canvas.translate(driftX, driftY)
        canvas.drawRect(-w * 0.03f, -h * 0.03f, w * 1.03f, h * 1.03f, paint)
        canvas.restore()
        paint.shader = nebulaRight
        canvas.save()
        canvas.translate(-driftX * 0.72f, driftY * 0.55f)
        canvas.drawRect(-w * 0.03f, -h * 0.03f, w * 1.03f, h * 1.03f, paint)
        canvas.restore()
        paint.shader = haloPlanet
        canvas.save()
        canvas.translate(driftX * 0.35f, -driftY * 0.65f)
        canvas.drawRect(-w * 0.03f, -h * 0.03f, w * 1.03f, h * 1.03f, paint)
        canvas.restore()
        paint.shader = null

        // Faint dust lanes bend across the shared starfield; low alpha keeps existing planets visible.
        repeat(3) { index ->
            val offset = index * 0.19f
            val wave = sin(elapsed * 0.055f + offset * PI.toFloat())
            path.reset()
            path.moveTo(-w * 0.08f, h * (0.32f + offset))
            path.cubicTo(w * 0.24f, h * (0.04f + offset) + wave * h * 0.045f,
                w * 0.67f, h * (0.62f + offset) - wave * h * 0.035f,
                w * 1.08f, h * (0.33f + offset))
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = h * (0.0012f + index * 0.00035f)
            paint.color = when (index) {
                0 -> 0x164B9BD5
                1 -> 0x123F6CB9
                else -> 0x0E8B6BAE
            }
            canvas.drawPath(path, paint)
        }

        stars.forEach { star ->
            val drift = elapsed * star.speed
            val x = ((star.x + drift * 0.0018f) % 1f) * w
            val y = ((star.y + sin(elapsed * 0.035f + star.phase) * 0.0035f + 1f) % 1f) * h
            val twinkle = 0.48f + 0.34f * (sin(elapsed * star.speed + star.phase) * 0.5f + 0.5f)
            val alpha = (twinkle * if (star.radius > 1f) 0x88 else 0x67).toInt().coerceIn(0, 150)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(alpha, 188, 220, 255)
            canvas.drawCircle(x, y, star.radius * resources.displayMetrics.density, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun animationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !android.animation.ValueAnimator.areAnimatorsEnabled()) return false
        return runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }.getOrDefault(true)
    }

    companion object { private const val FRAME_MS = 40L }
}
