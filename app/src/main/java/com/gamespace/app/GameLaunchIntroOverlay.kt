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
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.min

/** Short, non-touchable Game Suite HUD intro, consumed only for a launch initiated by Game Suite. */
object GameLaunchIntroOverlay {
    private const val PREFS = "gamesuite_launch_intro"
    private const val KEY_PACKAGE = "pending_package"
    private const val KEY_NAME = "pending_name"
    private const val KEY_TIME = "pending_time"
    private const val MAX_AGE_MS = 25_000L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeView: IntroView? = null
    private var activeAnimator: ValueAnimator? = null
    private var activeWm: WindowManager? = null

    @Synchronized
    fun arm(context: Context, packageName: String, gameName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PACKAGE, packageName)
            .putString(KEY_NAME, gameName)
            .putLong(KEY_TIME, System.currentTimeMillis())
            .apply()
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** Returns a display name only once, and only for the exact package armed by Start Game. */
    @Synchronized
    fun consumeIfTarget(context: Context, foregroundPackage: String): String? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val target = p.getString(KEY_PACKAGE, null)
        val name = p.getString(KEY_NAME, null)
        val armedAt = p.getLong(KEY_TIME, 0L)
        if (target == null || name == null) return null
        if (System.currentTimeMillis() - armedAt > MAX_AGE_MS) {
            p.edit().clear().apply()
            return null
        }
        if (foregroundPackage != target) return null
        p.edit().clear().apply()
        return name
    }

    fun show(context: Context, gameName: String) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post { showOnMain(context.applicationContext, gameName) }
    }

    private fun showOnMain(context: Context, gameName: String) {
        removeActive()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = IntroView(context, gameName)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        try {
            wm.addView(view, lp)
        } catch (_: Exception) {
            return
        }
        activeWm = wm
        activeView = view
        GameSuiteSfx.play(context)
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1500L
            addUpdateListener {
                view.progress = it.animatedValue as Float
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (activeAnimator === animation) activeAnimator = null
                    detachView()
                }
                override fun onAnimationCancel(animation: Animator) {
                    if (activeAnimator === animation) activeAnimator = null
                    detachView()
                }
            })
        }
        activeAnimator = animator
        animator.start()
    }

    private fun removeActive() {
        val animator = activeAnimator
        activeAnimator = null
        animator?.removeAllUpdateListeners()
        animator?.cancel()
        detachView()
    }

    private fun detachView() {
        val view = activeView
        activeView = null
        val wm = activeWm
        activeWm = null
        if (view != null && wm != null) {
            try { wm.removeView(view) } catch (_: Exception) { }
        }
    }

    private class IntroView(context: Context, private val gameName: String) : View(context) {
        var progress: Float = 0f
        private val density = resources.displayMetrics.density
        private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(8, 8, 13) }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = Color.rgb(255, 23, 68)
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f * density
            color = Color.rgb(255, 70, 95)
        }
        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textSize = 23f * density
        }
        private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 70, 95)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = 10f * density
        }
        private val gamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = 13f * density
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val fade = if (progress <= 0.72f) 1f else (1f - (progress - 0.72f) / 0.28f).coerceIn(0f, 1f)
            val alpha = (255 * fade).toInt()
            val panelW = min(width - 36f * density, 430f * density)
            val panelH = 138f * density
            val cx = width / 2f
            val cy = height / 2f
            val rect = RectF(cx - panelW / 2, cy - panelH / 2, cx + panelW / 2, cy + panelH / 2)
            panelPaint.alpha = (205 * fade).toInt()
            borderPaint.alpha = alpha
            linePaint.alpha = alpha
            titlePaint.alpha = alpha
            subPaint.alpha = alpha
            gamePaint.alpha = (230 * fade).toInt()
            canvas.drawRoundRect(rect, 18f * density, 18f * density, panelPaint)
            canvas.drawRoundRect(rect, 18f * density, 18f * density, borderPaint)
            val scanX = rect.left + (panelW * progress.coerceIn(0f, 1f))
            canvas.drawLine(scanX, rect.top + 10f * density, scanX, rect.bottom - 10f * density, linePaint)
            val y1 = cy - 15f * density
            canvas.drawText("GAME SUITE", cx, y1, titlePaint)
            canvas.drawText("SESSION INITIALIZED", cx, y1 + 24f * density, subPaint)
            canvas.drawText(gameName.take(42), cx, y1 + 49f * density, gamePaint)
            val corner = 16f * density
            canvas.drawLine(rect.left, rect.top + corner, rect.left, rect.top, borderPaint)
            canvas.drawLine(rect.left, rect.top, rect.left + corner, rect.top, borderPaint)
            canvas.drawLine(rect.right - corner, rect.bottom, rect.right, rect.bottom, borderPaint)
            canvas.drawLine(rect.right, rect.bottom - corner, rect.right, rect.bottom, borderPaint)
        }
    }
}
