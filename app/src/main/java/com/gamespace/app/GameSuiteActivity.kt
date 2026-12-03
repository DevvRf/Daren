package com.gamespace.app

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.sin

/** Shared activity shell: subtle, continuously repeating neon ambience on every in-app screen. */
abstract class GameSuiteActivity : AppCompatActivity() {
    protected open val repeatAmbientBackground: Boolean = true
    private var wrappedContent = false

    override fun onContentChanged() {
        super.onContentChanged()
        if (!repeatAmbientBackground || wrappedContent) return
        val content = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (content.childCount != 1) return
        val original = content.getChildAt(0) as? ViewGroup ?: return
        val originalBackground = original.background
        original.background = null
        content.removeView(original)

        val shell = FrameLayout(this).apply {
            background = originalBackground
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        shell.addView(NeonAmbientBackgroundView(this), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        shell.addView(original, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        content.addView(shell)
        wrappedContent = true
    }
}

/** Lightweight custom-drawn loop; no bitmaps, random values, or continuous heavy effects. */
private class NeonAmbientBackgroundView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var animator: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 12000L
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
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Soft moving crimson energy bands; intentionally restrained to preserve legibility.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * 1.15f
        paint.color = Color.argb(24, 255, 23, 68)
        val drift = phase * w
        val path = Path().apply {
            moveTo(-w * .15f + drift, h * .22f)
            cubicTo(w * .22f + drift, h * .05f, w * .45f + drift, h * .42f, w * .72f + drift, h * .20f)
            cubicTo(w * .90f + drift, h * .06f, w * 1.1f + drift, h * .28f, w * 1.25f + drift, h * .12f)
        }
        canvas.drawPath(path, paint)
        val x = (phase * 1.35f % 1f) * w
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(17, 255, 35, 80)
        for (i in 0..5) {
            val y = h * (0.12f + i * 0.145f)
            val offset = (x + i * w / 6f) % w
            val radius = resources.displayMetrics.density * (1.4f + 0.6f * (0.5f + 0.5f * sin((phase * 6.28318f) + i)))
            canvas.drawCircle(offset, y, radius, paint)
        }
    }
}
