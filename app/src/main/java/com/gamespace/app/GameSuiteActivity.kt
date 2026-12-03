package com.gamespace.app

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.sin

/** Shared activity shell: subtle, continuously repeating neon ambience on every in-app screen. */
abstract class GameSuiteActivity : AppCompatActivity() {
    protected open val repeatAmbientBackground: Boolean = true
    private var wrappedContent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.post { applyImmersiveFullscreen() }
    }

    /** Keep every Game Suite Activity immersive; bars are transiently revealed by swipe. */
    private fun applyImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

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
        if (animator != null || !ValueAnimator.areAnimatorsEnabled()) return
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
        // Repeating, low-opacity GS vector watermark; this view is behind all controls.
        val drift = if (ValueAnimator.areAnimatorsEnabled()) phase * 72f else 0f
        val alpha = if (ValueAnimator.areAnimatorsEnabled()) 10 + (4 * kotlin.math.abs(sin(phase * Math.PI * 2.0))).toInt() else 10
        for (row in -1..3) for (col in -1..4) {
            val x = col * 176f + (row % 2) * 88f - drift
            val y = row * 142f + (phase * 26f)
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(0.72f, 0.72f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.2f
            paint.strokeJoin = Paint.Join.BEVEL
            paint.strokeCap = Paint.Cap.SQUARE
            paint.color = Color.argb(alpha, 255, 40, 82)
            val g = Path().apply { moveTo(54f, 8f); lineTo(22f, 8f); lineTo(8f, 22f); lineTo(8f, 52f); lineTo(22f, 66f); lineTo(54f, 66f); lineTo(68f, 52f); lineTo(68f, 40f); lineTo(46f, 40f) }
            val s = Path().apply { moveTo(112f, 8f); lineTo(82f, 8f); lineTo(72f, 20f); lineTo(72f, 32f); lineTo(84f, 42f); lineTo(104f, 42f); lineTo(112f, 50f); lineTo(104f, 66f); lineTo(74f, 66f) }
            canvas.drawPath(g, paint); canvas.drawPath(s, paint)
            canvas.restore()
        }
        // Soft moving crimson energy bands; intentionally restrained to preserve legibility.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * 1.15f
        paint.color = Color.argb(24, 255, 23, 68)
        val energyDrift = phase * w
        val path = Path().apply {
            moveTo(-w * .15f + energyDrift, h * .22f)
            cubicTo(w * .22f + energyDrift, h * .05f, w * .45f + energyDrift, h * .42f, w * .72f + energyDrift, h * .20f)
            cubicTo(w * .90f + energyDrift, h * .06f, w * 1.1f + energyDrift, h * .28f, w * 1.25f + energyDrift, h * .12f)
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
