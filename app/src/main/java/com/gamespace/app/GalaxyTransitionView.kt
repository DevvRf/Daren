package com.gamespace.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** Five-second, one-shot sci-fi power-wrap transition for opening a selected game's settings. */
class GalaxyTransitionView(context: Context, private val gameName: String = "") : View(context) {
    private data class Star(val angle: Float, val depth: Float, val length: Float, val width: Float, val alpha: Int)

    private val density = resources.displayMetrics.density
    private val stars: List<Star> = run {
        val random = Random(0x47535549)
        List(88) {
            Star(
                angle = random.nextFloat() * (Math.PI.toFloat() * 2f),
                depth = 0.12f + random.nextFloat() * 1.08f,
                length = 0.014f + random.nextFloat() * 0.082f,
                width = 0.55f + random.nextFloat() * 1.2f,
                alpha = 80 + random.nextInt(176)
            )
        }
    }
    private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(161, 223, 245)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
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
            duration = 5000L
            interpolator = LinearInterpolator()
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

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val p = progress.coerceIn(0f, 1f)
        val fadeIn = smooth(0f, 0.14f, p)
        val effectsOut = 1f - smooth(0.84f, 1f, p)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxRadius = max(w, h) * 0.86f
        val speed = smooth(0.08f, 0.92f, p)
        val power = smooth(0.12f, 0.66f, p)
        val pulse = (0.5f + 0.5f * sin(p * Math.PI.toFloat() * 8f)).toFloat()

        canvas.drawColor(Color.TRANSPARENT)
        // Keep the veil opaque through the last frame so the old Library screen cannot flash;
        // the visual elements fade away here, then Personal Game Settings fades in after launch.
        veilPaint.alpha = (248f * fadeIn).toInt().coerceIn(0, 248)
        canvas.drawRect(0f, 0f, w, h, veilPaint)

        // Hyperspace star trails accelerate outward, then dissolve cleanly into the destination.
        val warp = speed * speed * (0.65f + power * 1.3f)
        stars.forEach { star ->
            val distance = maxRadius * star.depth * warp
            val x = cx + cos(star.angle) * distance
            val y = cy + sin(star.angle) * distance
            val tail = max(2f * density, maxRadius * star.length * warp * (0.7f + power))
            val x0 = cx + cos(star.angle) * max(0f, distance - tail)
            val y0 = cy + sin(star.angle) * max(0f, distance - tail)
            val alpha = (star.alpha * fadeIn * effectsOut * (0.55f + 0.45f * power)).toInt().coerceIn(0, 255)
            starPaint.color = if (star.depth > 0.78f) Color.rgb(255, 50, 103) else Color.rgb(137, 222, 255)
            starPaint.alpha = alpha
            starPaint.strokeWidth = star.width * density * (0.75f + warp * 1.45f)
            canvas.drawLine(x0, y0, x, y, starPaint)
        }

        // Layered wrapping rings and orbit arcs provide the sense of a powered-up energy shell.
        val ringRadius = maxRadius * (0.055f + speed * 0.68f)
        for (index in 0..3) {
            val phase = (p * 1.45f + index * 0.235f) % 1f
            val radius = dp(22f) + maxRadius * phase * 0.78f
            ringPaint.color = if (index % 2 == 0) Color.rgb(255, 35, 88) else Color.rgb(51, 221, 255)
            ringPaint.alpha = (156f * (1f - phase) * fadeIn * effectsOut).toInt().coerceIn(0, 190)
            ringPaint.strokeWidth = (1.3f + 2.5f * power) * density
            val oval = RectF(cx - radius, cy - radius * 0.42f, cx + radius, cy + radius * 0.42f)
            canvas.save()
            val direction = if (index % 2 == 0) 1f else -1f
            canvas.rotate((p * 310f + index * 39f) * direction, cx, cy)
            canvas.drawArc(oval, 18f + index * 31f, 206f + power * 86f, false, ringPaint)
            canvas.restore()
        }

        // A bright core pulse peaks late in the wrap, followed by a smooth energy fade.
        val corePeak = kotlin.math.exp(-((p - 0.73f) / 0.105f).toDouble().let { it * it }).toFloat()
        val coreRadius = dp(15f) + ringRadius * (0.045f + pulse * 0.018f)
        corePaint.color = Color.rgb(255, 30, 82)
        corePaint.alpha = (105f * fadeIn * effectsOut * (0.3f + corePeak)).toInt().coerceIn(0, 160)
        canvas.drawCircle(cx, cy, coreRadius * 1.65f, corePaint)
        corePaint.color = Color.rgb(158, 240, 255)
        corePaint.alpha = (220f * fadeIn * effectsOut * (0.25f + corePeak * 0.75f)).toInt().coerceIn(0, 230)
        canvas.drawCircle(cx, cy, coreRadius * (0.25f + corePeak * 0.35f), corePaint)

        // Moving vertical energy scan and a clean title lock-up.
        ringPaint.color = Color.rgb(255, 70, 120)
        ringPaint.alpha = (170f * fadeIn * effectsOut).toInt()
        ringPaint.strokeWidth = 2.2f * density
        val scanX = w * (0.08f + 0.84f * p)
        canvas.drawLine(scanX, cy - dp(54f), scanX, cy + dp(54f), ringPaint)

        val textAlpha = (255f * fadeIn * effectsOut).toInt().coerceIn(0, 255)
        textPaint.alpha = textAlpha
        textPaint.textSize = 22f * density
        canvas.drawText("GAME SUITE", cx, cy - dp(12f), textPaint)
        subTextPaint.alpha = (220f * fadeIn * effectsOut).toInt().coerceIn(0, 220)
        subTextPaint.textSize = 9f * density
        canvas.drawText("FULL POWER WRAP  //  ${gameName.take(28)}", cx, cy + dp(12f), subTextPaint)

        // The final veil envelope reaches transparent with the last animation frame.
    }

    private fun dp(value: Float): Float = value * density

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
