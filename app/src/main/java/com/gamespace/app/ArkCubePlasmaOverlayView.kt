package com.gamespace.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * ArkCube reactor boot effect.
 * Starts with a black wallpaper, charges the core for 5.2s, ignites neon from 6.9s,
 * and fully reveals the supplied background by 8s. The clock is shared between Activities.
 */
internal object ArkCubeBootSequence {
    private const val DURATION_MS = 8_000L
    private var startedAt = 0L
    private var completed = false

    @Synchronized
    fun progress(): Float {
        if (completed) return 1f
        val now = SystemClock.uptimeMillis()
        if (startedAt == 0L) startedAt = now
        val value = ((now - startedAt).toFloat() / DURATION_MS).coerceIn(0f, 1f)
        if (value >= 1f) completed = true
        return value
    }

    @Synchronized
    fun finish() { completed = true }
}

internal class ArkCubePlasmaOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val filament = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ignitionGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(5f)
    }
    private val ignitionLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(1.25f)
    }
    private var charge = 0f
    private var ignition = 0f
    private var phase = 0f
    private var bootAnimator: ValueAnimator? = null
    private var loopAnimator: ValueAnimator? = null

    fun resumeAnimation() {
        if (!animationsAreEnabled()) {
            ArkCubeBootSequence.finish()
            updateFromClock()
            return
        }
        updateFromClock()
        if (ignition < 1f && bootAnimator == null) {
            val remaining = ((1f - ArkCubeBootSequence.progress()) * 8_000L).toLong().coerceAtLeast(1L)
            bootAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = remaining
                interpolator = LinearInterpolator()
                addUpdateListener { updateFromClock() }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        updateFromClock()
                        bootAnimator = null
                    }
                })
                start()
            }
        } else if (bootAnimator?.isPaused == true) {
            bootAnimator?.resume()
        }
        ensureLoop()
        if (loopAnimator?.isPaused == true) loopAnimator?.resume()
    }

    fun pauseAnimation() {
        if (bootAnimator?.isStarted == true && bootAnimator?.isPaused == false) bootAnimator?.pause()
        if (loopAnimator?.isStarted == true && loopAnimator?.isPaused == false) loopAnimator?.pause()
    }

    private fun animationsAreEnabled(): Boolean =
        Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()

    private fun updateFromClock() {
        val p = ArkCubeBootSequence.progress()
        charge = (p / 0.90f).coerceIn(0f, 1f)        // reactor reaches peak at 7.2 seconds
        ignition = ((p - 0.90f) / 0.10f).coerceIn(0f, 1f) // neon starts at the peak, 7.2s to 8s
        ensureLoop()
        invalidate()
    }

    private fun ensureLoop() {
        if (charge < 0.995f || !animationsAreEnabled() || loopAnimator != null) return
        loopAnimator = ValueAnimator.ofFloat(phase, phase + 360f).apply {
            duration = 7_200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = (it.animatedValue as Float) % 360f
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resumeAnimation()
    }

    override fun onDetachedFromWindow() {
        bootAnimator?.cancel()
        bootAnimator = null
        loopAnimator?.cancel()
        loopAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.735f
        val cy = h * 0.49f
        val r = min(w * 0.084f, h * 0.155f).coerceAtLeast(dp(24f))
        val active = charge.coerceIn(0f, 1f)

        // Mask the static artwork first; the reveal itself is driven by the travelling neon paths.
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.argb(((1f - ignition) * 255f).toInt().coerceIn(0, 255), 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)
        drawNeonIgnition(canvas, w, h, ignition)

        // Dormant reactor core is visible from the first frame, then fills with red energy.
        paint.shader = RadialGradient(
            cx - r * 0.26f, cy - r * 0.31f, r * 1.45f,
            intArrayOf(0xFF252A31.toInt(), 0xFF0B0D12.toInt(), Color.BLACK),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
        if (active <= 0.001f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(0.8f)
            paint.color = 0x503F4148
            canvas.drawCircle(cx, cy, r * 1.03f, paint)
            return
        }

        val alpha = (active * 255f).toInt().coerceIn(0, 255)
        paint.shader = RadialGradient(
            cx, cy, r * 2.25f,
            intArrayOf(Color.argb((alpha * 0.38f).toInt(), 255, 20, 66),
                Color.argb((alpha * 0.15f).toInt(), 255, 18, 48), Color.TRANSPARENT),
            floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 2.25f, paint)
        paint.shader = RadialGradient(
            cx - r * 0.30f, cy - r * 0.35f, r * 1.4f,
            intArrayOf(Color.argb(alpha, 255, 112, 142), Color.argb(alpha, 152, 8, 38),
                Color.argb(alpha, 28, 2, 9), Color.BLACK),
            floatArrayOf(0f, 0.25f, 0.72f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        val ringAlpha = if (active >= 0.995f) 205 else 0
        if (ringAlpha > 0) {
            val oval = RectF(cx - r * 2f, cy - r * 0.86f, cx + r * 2f, cy + r * 0.86f)
            orbitPaint.color = Color.argb(ringAlpha, 255, 26, 72)
            orbitPaint.strokeWidth = dp(1.45f)
            canvas.save()
            canvas.rotate(phase, cx, cy)
            canvas.drawArc(oval, 18f, 126f, false, orbitPaint)
            orbitPaint.color = Color.argb((ringAlpha * 0.58f).toInt(), 255, 76, 116)
            canvas.drawArc(oval, 205f, 74f, false, orbitPaint)
            canvas.restore()
        }

        val plasmaAlpha = if (active >= 0.995f) 238 else 0
        if (plasmaAlpha > 0) {
            val radians = Math.toRadians(phase.toDouble())
            for (strand in 0 until 3) {
                val path = Path()
                for (step in 0..64) {
                    val t = step * (Math.PI * 2.0 / 64.0)
                    val angle = t + radians * (strand + 1)
                    val wobble = 1.0 + 0.13 * sin(t * (strand + 2) + radians * (strand + 1))
                    val x = cx + cos(angle).toFloat() * (r * (0.72f + strand * 0.16f) * wobble.toFloat())
                    val y = cy + sin(angle).toFloat() * (r * (0.58f + strand * 0.12f) * wobble.toFloat())
                    if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                filament.color = Color.argb((plasmaAlpha * (0.42f + strand * 0.11f)).toInt(), 255, 30, 78)
                filament.strokeWidth = dp(if (strand == 0) 1.7f else 1.05f)
                canvas.drawPath(path, filament)
            }
            val sweep = RectF(cx - r * 2.1f, cy - r * 0.72f, cx + r * 2.1f, cy + r * 0.72f)
            orbitPaint.color = Color.argb(plasmaAlpha, 255, 34, 82)
            orbitPaint.strokeWidth = dp(1.75f)
            canvas.save()
            canvas.rotate(-phase * 0.65f, cx, cy)
            canvas.drawArc(sweep, (phase * 0.7f) % 360f, 112f, false, orbitPaint)
            canvas.restore()
            paint.style = Paint.Style.FILL
            for (i in 0 until 10) {
                val angle = radians * (i % 3 + 1) + i * (Math.PI / 5.0)
                val px = cx + cos(angle).toFloat() * r * (1.25f + (i % 2) * 0.12f)
                val py = cy + sin(angle).toFloat() * r * (0.75f + (i % 3) * 0.08f)
                paint.color = Color.argb(plasmaAlpha, 255, 76 + i * 10, 126 + i * 7)
                canvas.drawCircle(px, py, dp(0.85f + (i % 3) * 0.18f), paint)
            }
        }
    }

    private fun drawNeonIgnition(canvas: Canvas, w: Float, h: Float, progress: Float) {
        if (progress <= 0f) return
        val routes = listOf(
            route(w, h, floatArrayOf(0.735f,0.49f,0.58f,0.49f,0.37f,0.49f,0.15f,0.49f,0f,0.49f)),
            route(w, h, floatArrayOf(0.735f,0.49f,0.91f,0.49f,1f,0.49f)),
            route(w, h, floatArrayOf(0.735f,0.49f,0.735f,0.31f,0.735f,0.14f,0.735f,0f)),
            route(w, h, floatArrayOf(0.735f,0.49f,0.735f,0.69f,0.735f,0.84f,0.735f,1f)),
            route(w, h, floatArrayOf(0.735f,0.49f,0.64f,0.41f,0.52f,0.31f,0.39f,0.25f,0.35f,0.25f)),
            route(w, h, floatArrayOf(0.735f,0.49f,0.64f,0.59f,0.53f,0.69f,0.41f,0.75f,0.38f,0.75f))
        )
        routes.forEachIndexed { index, path ->
            val measure = PathMeasure(path, false)
            val length = measure.length
            val stagger = index * 0.065f
            val head = ((progress * 1.25f - stagger) / (1f - stagger)).coerceIn(0f, 1f)
            if (head <= 0f || length <= 0f) return@forEachIndexed
            val travelled = length * head
            val visible = Path()
            measure.getSegment(0f, travelled, visible, true)
            val a = (head * 255f).toInt().coerceIn(0, 255)
            ignitionGlow.color = Color.argb((a * 0.62f).toInt(), 255, 18, 62)
            ignitionLine.color = Color.argb((a * 0.92f).toInt(), 255, 104, 130)
            canvas.drawPath(visible, ignitionGlow)
            canvas.drawPath(visible, ignitionLine)
            val pos = FloatArray(2)
            measure.getPosTan(travelled, pos, null)
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = Color.argb(a, 255, 120, 148)
            canvas.drawCircle(pos[0], pos[1], dp(2.1f), paint)
        }
    }

    private fun route(w: Float, h: Float, points: FloatArray): Path {
        val path = Path()
        if (points.size < 4) return path
        path.moveTo(points[0] * w, points[1] * h)
        var i = 2
        while (i + 1 < points.size) {
            path.lineTo(points[i] * w, points[i + 1] * h)
            i += 2
        }
        return path
    }

    private fun dp(value: Float): Float = value * density
}
