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
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = min(width * 0.31f, height * 0.39f).coerceAtLeast(12f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.1f * density
        paint.color = 0x447C91AB
        canvas.drawCircle(cx, cy, r * 1.52f, paint)
        paint.color = 0x33FF315F
        canvas.drawCircle(cx, cy, r * 1.25f, paint)

        for (ring in 0..2) {
            val rr = r * (0.72f + ring * 0.24f)
            paint.color = if (ring == 2) 0x88EAF1FA.toInt() else 0x557D91AA
            paint.strokeWidth = if (ring == 2) 1.6f * density else 0.9f * density
            canvas.drawArc(cx - rr, cy - rr * 0.66f, cx + rr, cy + rr * 0.66f,
                phase * (if (ring == 1) -0.65f else 0.42f) + ring * 92f, 218f, false, paint)
        }

        val hex = Path()
        for (i in 0 until 6) {
            val a = -PI / 2.0 + i * PI / 3.0
            val x = cx + cos(a).toFloat() * r
            val y = cy + sin(a).toFloat() * r
            if (i == 0) hex.moveTo(x, y) else hex.lineTo(x, y)
        }
        hex.close()
        paint.color = 0x22FF315F
        paint.style = Paint.Style.FILL
        canvas.drawPath(hex, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.8f * density
        paint.color = 0xCCF0F4FC.toInt()
        canvas.drawPath(hex, paint)

        for (i in 0 until 6) {
            val a = -PI / 2.0 + i * PI / 3.0
            val x = cx + cos(a).toFloat() * r
            val y = cy + sin(a).toFloat() * r
            paint.style = Paint.Style.FILL
            paint.color = if (i % 2 == 0) 0xFFFF426B.toInt() else 0xFF9DDCF5.toInt()
            canvas.drawCircle(x, y, 2.2f * density, paint)
        }

        val orbitAngle = phase * PI / 180.0
        val ox = cx + cos(orbitAngle).toFloat() * r * 1.48f
        val oy = cy + sin(orbitAngle).toFloat() * r * 0.64f
        paint.color = Color.WHITE
        paint.setShadowLayer(7f * density, 0f, 0f, 0xAAFF315F.toInt())
        canvas.drawCircle(ox, oy, 2.6f * density, paint)
        paint.clearShadowLayer()

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD_ITALIC)
        paint.textSize = 18f * density
        paint.setShadowLayer(6f * density, 0f, 0f, 0xAAFF315F.toInt())
        canvas.drawText("GS", cx, cy + 6f * density, paint)
        paint.clearShadowLayer()
        paint.textSize = 6.5f * density
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        paint.color = 0xFF9EADBF.toInt()
        canvas.drawText("PER-GAME PROFILE", cx, height - 8f * density, paint)
    }
}
