package com.gamespace.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.min

/** Full-screen ArcCube reactor deployment overlay, consumed only for a registered game launch. */
object GameLaunchIntroOverlay {
    private const val PREFS = "gamesuite_launch_intro"
    private const val KEY_PACKAGE = "pending_package"
    private const val KEY_NAME = "pending_name"
    private const val KEY_TIME = "pending_time"
    private const val KEY_LAST_DETECTED_PACKAGE = "last_detected_package"
    private const val KEY_LAST_DETECTED_AT = "last_detected_at"
    private const val MAX_AGE_MS = 25_000L
    private const val DETECTION_DEDUP_MS = 7_500L
    private const val ARRIVAL_DURATION_MS = 4_500L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeView: IntroView? = null
    private var activeAnimator: ValueAnimator? = null
    private var activeWm: WindowManager? = null

    @Synchronized fun arm(context: Context, packageName: String, gameName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PACKAGE, packageName)
            .putString(KEY_NAME, gameName)
            .putLong(KEY_TIME, System.currentTimeMillis()).apply()
    }

    @Synchronized fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    @Synchronized fun consumeIfTarget(context: Context, foregroundPackage: String): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val target = prefs.getString(KEY_PACKAGE, null)
        val name = prefs.getString(KEY_NAME, null)
        val armedAt = prefs.getLong(KEY_TIME, 0L)
        if (target == null || name == null) return null
        if (System.currentTimeMillis() - armedAt > MAX_AGE_MS) {
            prefs.edit().clear().apply()
            return null
        }
        if (foregroundPackage != target) return null
        prefs.edit().clear().apply()
        return name
    }

    fun show(context: Context, gameName: String) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post { showOnMain(context.applicationContext, gameName) }
    }

    @Synchronized fun showDetectedOnce(context: Context, packageName: String, gameName: String) {
        if (!Settings.canDrawOverlays(context)) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val previousPackage = prefs.getString(KEY_LAST_DETECTED_PACKAGE, null)
        val previousAt = prefs.getLong(KEY_LAST_DETECTED_AT, 0L)
        if (previousPackage == packageName && now - previousAt in 0..DETECTION_DEDUP_MS) return
        prefs.edit().putString(KEY_LAST_DETECTED_PACKAGE, packageName)
            .putLong(KEY_LAST_DETECTED_AT, now).apply()
        show(context, gameName)
    }

    private fun showOnMain(context: Context, gameName: String) {
        removeActive()
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = IntroView(context, gameName)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        try { manager.addView(view, params) } catch (_: Exception) { return }
        activeWm = manager
        activeView = view
        GameLaunchSfx.play(context, ARRIVAL_DURATION_MS)
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ARRIVAL_DURATION_MS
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
        GameLaunchSfx.stop()
        detachView()
    }

    private fun detachView() {
        val view = activeView
        activeView = null
        val manager = activeWm
        activeWm = null
        if (view != null && manager != null) {
            try { manager.removeView(view) } catch (_: Exception) { }
        }
    }

    private class IntroView(context: Context, private val gameName: String) : View(context) {
        private val renderer = ArkCubeReactorRenderer(context)
        private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textSize = 22f * resources.displayMetrics.density
        }
        private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF607A.toInt()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = 9f * resources.displayMetrics.density
            letterSpacingCompat()
        }
        private val game = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD9DEE6.toInt()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = 13f * resources.displayMetrics.density
        }
        var progress: Float = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val p = progress.coerceIn(0f, 1f)
            val fade = when {
                p < .04f -> p / .04f
                p > .91f -> (1f - p) / .09f
                else -> 1f
            }.coerceIn(0f, 1f)
            renderer.draw(canvas, width.toFloat(), height.toFloat(),
                (p / .70f).coerceIn(0f, 1f),
                ((p - .62f) / .38f).coerceIn(0f, 1f),
                (p * 1.18f) % 1f
            )
            title.alpha = (255f * fade).toInt()
            small.alpha = (240f * fade).toInt()
            game.alpha = (235f * fade).toInt()
            val cx = width * .5f
            val top = height * .79f
            canvas.drawText("ARKCUBE  /  GAME DEPLOYMENT", cx, top, small)
            canvas.drawText(gameName.take(48), cx, top + 27f * resources.displayMetrics.density, title)
            canvas.drawText(
                when {
                    p < .17f -> "LOCKING GAME PROFILE"
                    p < .43f -> "POWERING REACTOR CORE"
                    p < .73f -> "ENERGY GRID SYNCHRONIZING"
                    else -> "CORE ONLINE  /  DEPLOYING"
                }, cx, top + 47f * resources.displayMetrics.density, game
            )
            if (isAttachedToWindow && p < 1f) postInvalidateOnAnimation()
        }

        private fun Paint.letterSpacingCompat() = Unit
    }
}
