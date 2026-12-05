package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Decorative fly-by scene used only by AmbientSpaceActivity. It never intercepts touch. */
class AmbientSceneView constructor(
    context: Context,
) : View(context) {

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val shipPath = Path()
    private val alienBody = Path()
    private var alienHaloShader: Shader? = null
    private var cycle = 0f
    private var animator: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val radius = min(w.toFloat(), h.toFloat()) * 0.037f * 1.85f
        alienHaloShader = RadialGradient(
            0f, 0f, radius,
            intArrayOf(Color.argb(40, 113, 255, 176), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator != null || !animationsAllowed()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 27_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                cycle = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun animationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()) return false
        return runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // First a sleek spacecraft glides across the upper-middle field and fires short laser pulses.
        val shipStart = 0.045f
        val shipSpan = 0.43f
        val shipT = (cycle - shipStart) / shipSpan
        if (shipT in 0f..1f) {
            val x = -w * 0.16f + w * 1.34f * shipT
            val y = h * (0.285f + 0.018f * sin(shipT * PI.toFloat() * 2f))
            val scale = min(w, h) * 0.046f
            val fade = (min(shipT * 7f, (1f - shipT) * 7f)).coerceIn(0f, 1f)
            drawSpaceship(canvas, x, y, scale, fade)
            drawLaserPulses(canvas, x, y, scale, shipT)
        }

        // A small friendly alien drifts through a separate part of the scene later in the loop.
        val alienStart = 0.535f
        val alienSpan = 0.39f
        val alienT = (cycle - alienStart) / alienSpan
        if (alienT in 0f..1f) {
            val x = w * (1.12f - 1.25f * alienT)
            val y = h * (0.485f + 0.018f * sin(alienT * PI.toFloat() * 3f))
            val scale = min(w, h) * 0.037f
            val fade = (min(alienT * 8f, (1f - alienT) * 8f)).coerceIn(0f, 1f)
            drawAlien(canvas, x, y, scale, fade)
        }
    }

    private fun drawSpaceship(canvas: Canvas, x: Float, y: Float, s: Float, fade: Float) {
        val alpha = (fade * 255f).toInt().coerceIn(0, 255)
        if (alpha <= 0) return
        canvas.save()
        canvas.translate(x, y)

        // Soft engine trail, kept translucent so the shared space background remains visible.
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = s * 0.46f
        paint.color = Color.argb((alpha * 0.12f).toInt(), 82, 194, 255)
        canvas.drawLine(-s * 0.68f, 0f, -s * 1.72f, 0f, paint)
        paint.strokeWidth = s * 0.12f
        paint.color = Color.argb((alpha * 0.55f).toInt(), 110, 225, 255)
        canvas.drawLine(-s * 0.82f, 0f, -s * 1.48f, 0f, paint)

        // Hull silhouette: nose points right, wings sweep backward like a compact interceptor.
        shipPath.reset()
        shipPath.moveTo(s * 1.58f, 0f)
        shipPath.lineTo(s * 0.50f, -s * 0.27f)
        shipPath.lineTo(s * 0.22f, -s * 0.72f)
        shipPath.lineTo(-s * 0.18f, -s * 0.52f)
        shipPath.lineTo(-s * 0.42f, -s * 0.25f)
        shipPath.lineTo(-s * 1.02f, -s * 0.43f)
        shipPath.lineTo(-s * 0.77f, 0f)
        shipPath.lineTo(-s * 1.02f, s * 0.43f)
        shipPath.lineTo(-s * 0.42f, s * 0.25f)
        shipPath.lineTo(-s * 0.18f, s * 0.52f)
        shipPath.lineTo(s * 0.22f, s * 0.72f)
        shipPath.lineTo(s * 0.50f, s * 0.27f)
        shipPath.close()

        paint.style = Paint.Style.FILL
        paint.color = Color.argb((alpha * 0.90f).toInt(), 15, 31, 49)
        canvas.drawPath(shipPath, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 1.25f * density
        paint.color = Color.argb((alpha * 0.78f).toInt(), 116, 209, 244)
        canvas.drawPath(shipPath, paint)
        paint.strokeWidth = 0.55f * density
        paint.color = Color.argb((alpha * 0.62f).toInt(), 218, 245, 255)
        canvas.drawLine(-s * 0.66f, 0f, s * 1.34f, 0f, paint)

        // Cockpit and engine details.
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((alpha * 0.94f).toInt(), 69, 202, 245)
        canvas.drawOval(s * 0.15f, -s * 0.145f, s * 0.72f, s * 0.145f, paint)
        paint.color = Color.argb((alpha * 0.68f).toInt(), 203, 247, 255)
        canvas.drawCircle(s * 0.88f, 0f, s * 0.045f, paint)
        paint.color = Color.argb((alpha * 0.85f).toInt(), 255, 67, 105)
        canvas.drawCircle(-s * 0.78f, -s * 0.08f, s * 0.055f, paint)
        canvas.drawCircle(-s * 0.78f, s * 0.08f, s * 0.055f, paint)

        // A pair of small rear stabilizers.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f * density
        paint.color = Color.argb((alpha * 0.60f).toInt(), 119, 169, 196)
        canvas.drawLine(-s * 0.46f, -s * 0.25f, -s * 0.05f, -s * 0.38f, paint)
        canvas.drawLine(-s * 0.46f, s * 0.25f, -s * 0.05f, s * 0.38f, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeJoin = Paint.Join.MITER
        canvas.restore()
    }

    private fun drawLaserPulses(canvas: Canvas, x: Float, y: Float, s: Float, t: Float) {
        val windows = arrayOf(0.235f to 0.315f, 0.535f to 0.615f)
        windows.forEachIndexed { index, window ->
            if (t < window.first || t > window.second) return@forEachIndexed
            val pulse = ((t - window.first) / (window.second - window.first)).coerceIn(0f, 1f)
            val envelope = (sin(pulse * PI.toFloat())).coerceIn(0f, 1f)
            val startX = x + s * 1.34f
            val startY = y + s * (if (index == 0) 0.04f else -0.04f)
            val endX = startX + s * (5.2f + envelope * 2.1f)
            val endY = startY + s * (if (index == 0) 1.15f else 0.82f)

            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = (3.3f + envelope * 2.4f) * density
            paint.color = Color.argb((envelope * 70f).toInt(), 255, 35, 86)
            canvas.drawLine(startX, startY, endX, endY, paint)
            paint.strokeWidth = (0.9f + envelope * 0.65f) * density
            paint.color = Color.argb((envelope * 235f).toInt(), 183, 244, 255)
            canvas.drawLine(startX, startY, endX, endY, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb((envelope * 220f).toInt(), 255, 80, 125)
            canvas.drawCircle(endX, endY, (1.1f + envelope) * density, paint)
        }
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawAlien(canvas: Canvas, x: Float, y: Float, s: Float, fade: Float) {
        val alpha = (fade * 255f).toInt().coerceIn(0, 255)
        if (alpha <= 0) return
        canvas.save()
        canvas.translate(x, y)
        val bob = sin(cycle * PI.toFloat() * 8f) * s * 0.055f
        canvas.translate(0f, bob)

        // Gentle halo and two faint drifting particles.
        paint.style = Paint.Style.FILL
        paint.shader = alienHaloShader
        paint.color = Color.argb((alpha * 0.72f).toInt(), 255, 255, 255)
        canvas.drawCircle(0f, 0f, s * 1.85f, paint)
        paint.shader = null
        paint.color = Color.argb((alpha * 0.52f).toInt(), 145, 255, 194)
        canvas.drawCircle(-s * 1.20f, -s * 0.30f, s * 0.045f, paint)
        canvas.drawCircle(s * 1.12f, s * 0.35f, s * 0.035f, paint)

        // Tiny friendly alien: large head, short antennae and glossy oval eyes.
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 1.6f * density
        paint.color = Color.argb((alpha * 0.76f).toInt(), 110, 242, 170)
        canvas.drawLine(-s * 0.26f, -s * 0.48f, -s * 0.43f, -s * 0.91f, paint)
        canvas.drawLine(s * 0.26f, -s * 0.48f, s * 0.43f, -s * 0.91f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((alpha * 0.92f).toInt(), 105, 219, 145)
        canvas.drawCircle(-s * 0.43f, -s * 0.91f, s * 0.085f, paint)
        canvas.drawCircle(s * 0.43f, -s * 0.91f, s * 0.085f, paint)

        paint.color = Color.argb((alpha * 0.92f).toInt(), 74, 186, 125)
        alienBody.reset()
        alienBody.moveTo(-s * 0.43f, s * 0.43f)
        alienBody.quadTo(-s * 0.55f, s * 0.88f, -s * 0.15f, s * 0.92f)
        alienBody.lineTo(s * 0.15f, s * 0.92f)
        alienBody.quadTo(s * 0.55f, s * 0.88f, s * 0.43f, s * 0.43f)
        alienBody.quadTo(0f, s * 0.58f, -s * 0.43f, s * 0.43f)
        alienBody.close()
        canvas.drawPath(alienBody, paint)

        paint.color = Color.argb((alpha * 0.98f).toInt(), 105, 219, 145)
        canvas.drawOval(-s * 0.67f, -s * 0.62f, s * 0.67f, s * 0.57f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.75f * density
        paint.color = Color.argb((alpha * 0.72f).toInt(), 194, 255, 218)
        canvas.drawOval(-s * 0.67f, -s * 0.62f, s * 0.67f, s * 0.57f, paint)

        // Deep reflective eyes make the alien readable even at a small scale.
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((alpha * 0.96f).toInt(), 5, 22, 23)
        canvas.drawOval(-s * 0.48f, -s * 0.16f, -s * 0.12f, s * 0.34f, paint)
        canvas.drawOval(s * 0.12f, -s * 0.16f, s * 0.48f, s * 0.34f, paint)
        paint.color = Color.argb((alpha * 0.80f).toInt(), 221, 255, 236)
        canvas.drawCircle(-s * 0.32f, -s * 0.015f, s * 0.055f, paint)
        canvas.drawCircle(s * 0.28f, -s * 0.015f, s * 0.055f, paint)

        // A tiny calm smile and shoulder glints.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.9f * density
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.argb((alpha * 0.70f).toInt(), 28, 91, 63)
        canvas.drawArc(-s * 0.16f, s * 0.17f, s * 0.16f, s * 0.43f, 15f, 150f, false, paint)
        paint.strokeCap = Paint.Cap.BUTT
        canvas.restore()
    }
}
