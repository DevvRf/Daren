package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.max

/** Glowing red plasma capsule used for Energy Core status throughout CubeReactor. */
class EnergyCapsuleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var displayedEnergy = 100f
    private var animator: ValueAnimator? = null

    init {
        minimumHeight = (76f * density).toInt()
        contentDescription = "Energy Core"
    }

    fun setEnergy(percent: Int, animate: Boolean = false) {
        val target = percent.coerceIn(0, 100).toFloat()
        animator?.cancel()
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
            displayedEnergy = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(displayedEnergy, target).apply {
            duration = 1050L
            interpolator = DecelerateInterpolator(1.35f)
            addUpdateListener {
                displayedEnergy = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = density
        val percent = displayedEnergy.coerceIn(0f, 100f)
        val left = 14f * d
        val right = w - 14f * d

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(239, 221, 226)
        paint.textSize = 9f * d
        paint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        canvas.drawText("ENERGY CORE  /  PLASMA CELL", left, 15f * d, paint)

        paint.textAlign = Paint.Align.RIGHT
        paint.color = Color.rgb(255, 63, 91)
        paint.textSize = 20f * d
        paint.typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
        canvas.drawText("${percent.toInt()}%", right, 29f * d, paint)
        paint.textAlign = Paint.Align.LEFT

        val capsule = RectF(left, 39f * d, right, 57f * d)
        val radius = capsule.height() / 2f
        paint.color = Color.rgb(53, 13, 23)
        canvas.drawRoundRect(capsule, radius, radius, paint)

        val inner = RectF(capsule.left + 2f * d, capsule.top + 2f * d, capsule.right - 2f * d, capsule.bottom - 2f * d)
        val fillRight = inner.left + inner.width() * (percent / 100f)
        if (fillRight > inner.left) {
            val fill = RectF(inner.left, inner.top, max(inner.left + 1f, fillRight), inner.bottom)
            canvas.save()
            val clip = Path().apply { addRoundRect(inner, radius, radius, Path.Direction.CW) }
            canvas.clipPath(clip)
            paint.shader = LinearGradient(
                fill.left, fill.top, fill.right, fill.bottom,
                intArrayOf(Color.rgb(128, 5, 25), Color.rgb(255, 24, 66), Color.rgb(255, 106, 126)),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(fill, radius, radius, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.2f * d
            paint.color = Color.argb(190, 255, 223, 229)
            val shimmerX = fill.left + fill.width() * .72f
            canvas.drawLine(shimmerX, inner.top + 2f * d, shimmerX, inner.bottom - 2f * d, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(170, 255, 240, 244)
            canvas.drawCircle(inner.left + fill.width() * .22f, inner.centerY(), 1.1f * d, paint)
            canvas.drawCircle(inner.left + fill.width() * .58f, inner.centerY() - 2f * d, .8f * d, paint)
            canvas.restore()
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * d
        paint.color = Color.argb(210, 255, 64, 94)
        canvas.drawRoundRect(capsule, radius, radius, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(210, 255, 170, 184)
        canvas.drawRoundRect(capsule.left + 8f * d, capsule.top + 2f * d,
            capsule.left + 24f * d, capsule.top + 3.3f * d, 2f * d, 2f * d, paint)

        paint.color = Color.rgb(167, 145, 153)
        paint.textSize = 7f * d
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        canvas.drawText("+10% / HOUR  ·  MAX 100%", left, h - 2f * d, paint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }
}
