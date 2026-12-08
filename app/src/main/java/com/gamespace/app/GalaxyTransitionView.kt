package com.gamespace.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.animation.AccelerateInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** One-shot, Canvas-only hyperspace reveal. No bitmap layers, blur or continuous gameplay loop. */
class GalaxyTransitionView(context: Context) : View(context) {
    private data class Star(val angle: Float, val depth: Float, val length: Float, val width: Float, val alpha: Int)

    private val density = resources.displayMetrics.density
    private val stars: List<Star> = run {
        val random = Random(0x47535549)
        List(54) {
            Star(
                angle = random.nextFloat() * (Math.PI.toFloat() * 2f),
                depth = 0.16f + random.nextFloat() * 0.98f,
                length = 0.018f + random.nextFloat() * 0.075f,
                width = 0.55f + random.nextFloat() * 0.85f,
                alpha = 90 + random.nextInt(166)
            )
        }
    }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val hazePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var animator: ValueAnimator? = null
    private var progress = 0f
    private var onFinished: (() -> Unit)? = null

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = true
        isFocusable = true
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    fun start(onEnd: () -> Unit) {
        stop()
        onFinished = onEnd
        if (!ValueAnimator.areAnimatorsEnabled()) {
            progress = 1f
            invalidate()
            onFinished?.invoke()
            onFinished = null
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1080L
            interpolator = AccelerateInterpolator(1.2f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator === animation) animator = null
                    onFinished?.invoke()
                    onFinished = null
                }
                override fun onAnimationCancel(animation: Animator) {
                    if (animator === animation) animator = null
                    onFinished = null
                }
            })
            start()
        }
    }

    fun stop() {
        val current = animator
        animator = null
        current?.removeAllUpdateListeners()
        current?.cancel()
        onFinished = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val p = progress.coerceIn(0f, 1f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxRadius = max(w, h) * 0.78f
        val cover = when {
            p < 0.22f -> (p / 0.22f * 238f).toInt()
            p < 0.88f -> 238
            else -> (238f + (p - 0.88f) / 0.12f * 17f).toInt().coerceIn(238, 255)
        }
        hazePaint.alpha = cover
        canvas.drawColor(Color.TRANSPARENT)
        canvas.drawRect(0f, 0f, w, h, hazePaint)

        val starFade = when {
            p < 0.08f -> p / 0.08f
            p < 0.76f -> 1f
            else -> (1f - (p - 0.76f) / 0.24f).coerceIn(0f, 1f)
        }
        val warp = p * p
        stars.forEach { star ->
            val distance = maxRadius * star.depth * warp
            val x = cx + cos(star.angle) * distance
            val y = cy + sin(star.angle) * distance
            val tail = max(2f * density, maxRadius * star.length * warp)
            val x0 = cx + cos(star.angle) * max(0f, distance - tail)
            val y0 = cy + sin(star.angle) * max(0f, distance - tail)
            val alpha = (star.alpha * starFade).toInt().coerceIn(0, 255)
            starPaint.color = if (star.depth > 0.78f) Color.rgb(255, 84, 117) else Color.rgb(220, 236, 255)
            starPaint.alpha = alpha
            starPaint.strokeWidth = star.width * density * (0.8f + warp * 0.9f)
            canvas.drawLine(x0, y0, x, y, starPaint)
        }

        val ringProgress = ((p - 0.12f) / 0.62f).coerceIn(0f, 1f)
        if (ringProgress > 0f && p < 0.88f) {
            centerPaint.color = Color.rgb(255, 33, 79)
            centerPaint.alpha = ((1f - ringProgress) * 105f).toInt()
            centerPaint.strokeWidth = 1.1f * density
            val r = maxRadius * (0.04f + ringProgress * 0.15f)
            canvas.drawCircle(cx, cy, r, centerPaint)
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
