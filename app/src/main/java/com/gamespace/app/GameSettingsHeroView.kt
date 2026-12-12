package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Lightweight animated emblem used as the per-game settings hero illustration. */
class GameSettingsHeroView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topFace = Path()
    private val leftFace = Path()
    private val rightFace = Path()
    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (LibraryAnimationSettings.get(context) == LibraryAnimationSettings.Quality.OFF ||
            !ValueAnimator.areAnimatorsEnabled()) return
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 9_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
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
        val cx = width * .5f
        val cy = height * .46f
        val r = min(width * .31f, height * .37f).coerceAtLeast(12f)
        val pulse = .5f + .5f * sin(phase * PI / 180.0)

        // Static machined containment ring; motion stays inside the core.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.1f * density
        paint.color = 0x447C91AB
        canvas.drawCircle(cx, cy, r * 1.30f, paint)
        paint.color = 0x557D91AA
        paint.strokeWidth = .75f * density
        canvas.drawCircle(cx, cy, r * 1.12f, paint)

        topFace.reset()
        topFace.moveTo(cx, cy - r * .83f)
        topFace.lineTo(cx + r * .73f, cy - r * .42f)
        topFace.lineTo(cx, cy)
        topFace.lineTo(cx - r * .73f, cy - r * .42f)
        topFace.close()

        leftFace.reset()
        leftFace.moveTo(cx - r * .73f, cy - r * .42f)
        leftFace.lineTo(cx, cy)
        leftFace.lineTo(cx, cy + r * .82f)
        leftFace.lineTo(cx - r * .73f, cy + r * .40f)
        leftFace.close()

        rightFace.reset()
        rightFace.moveTo(cx, cy)
        rightFace.lineTo(cx + r * .73f, cy - r * .42f)
        rightFace.lineTo(cx + r * .73f, cy + r * .40f)
        rightFace.lineTo(cx, cy + r * .82f)
        rightFace.close()
        paint.style = Paint.Style.FILL
        paint.color = 0xFF606B78.toInt()
        canvas.drawPath(topFace, paint)
        paint.color = 0xFF202934.toInt()
        canvas.drawPath(leftFace, paint)
        paint.color = 0xFF343E4A.toInt()
        canvas.drawPath(rightFace, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.7f * density
        paint.color = 0xFFD5DDE6.toInt()
        canvas.drawPath(topFace, paint)
        paint.color = 0xFF8794A3.toInt()
        canvas.drawPath(leftFace, paint)
        canvas.drawPath(rightFace, paint)

        // The energy cell is recessed into the joined faces, not orbiting outside the cube.
        paint.style = Paint.Style.FILL
        paint.color = 0xFF080B11.toInt()
        canvas.drawCircle(cx, cy + r * .18f, r * .30f, paint)
        paint.color = Color.argb((55f + pulse * 95f).toInt(), 255, 20, 58)
        canvas.drawCircle(cx, cy + r * .18f, r * .25f, paint)
        paint.color = Color.argb((90f + pulse * 130f).toInt(), 255, 48, 86)
        canvas.drawCircle(cx, cy + r * .18f, r * .13f, paint)
        paint.color = Color.argb((160f + pulse * 95f).toInt().coerceIn(0, 255), 255, 205, 218)
        canvas.drawCircle(cx, cy + r * .18f, r * .045f, paint)

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        paint.textSize = 6.5f * density
        paint.color = 0xFF9EADBF.toInt()
        canvas.drawText("PER-GAME PROFILE", cx, height - 8f * density, paint)
    }
}
