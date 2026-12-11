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
    private const val KEY_LAST_DETECTED_PACKAGE = "last_detected_package"
    private const val KEY_LAST_DETECTED_AT = "last_detected_at"
    private const val MAX_AGE_MS = 25_000L
    private const val DETECTION_DEDUP_MS = 7_500L
    private const val ARRIVAL_DURATION_MS = 6_000L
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

    /** Show the arrival sequence when a registered game is opened outside the Library. */
    @Synchronized
    fun showDetectedOnce(context: Context, packageName: String, gameName: String) {
        if (!Settings.canDrawOverlays(context)) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val previousPackage = prefs.getString(KEY_LAST_DETECTED_PACKAGE, null)
        val previousAt = prefs.getLong(KEY_LAST_DETECTED_AT, 0L)
        if (previousPackage == packageName && now - previousAt in 0..DETECTION_DEDUP_MS) return
        prefs.edit()
            .putString(KEY_LAST_DETECTED_PACKAGE, packageName)
            .putLong(KEY_LAST_DETECTED_AT, now)
            .apply()
        show(context, gameName)
    }

    private fun showOnMain(context: Context, gameName: String) {
        removeActive()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = IntroView(context, gameName).apply {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }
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
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.5f * density
            color = Color.rgb(255, 18, 63)
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * density
            color = Color.rgb(255, 23, 68)
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2.6f * density
            color = Color.rgb(255, 85, 120)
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
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val p = progress.coerceIn(0f, 1f)
            val fadeIn = (p / 0.09f).coerceIn(0f, 1f)
            val fadeOut = if (p < 0.86f) 1f else ((1f - p) / 0.14f).coerceIn(0f, 1f)
            val overall = fadeIn * fadeOut
            val alpha = (255f * overall).toInt()
            val cx = w / 2f
            val cy = h / 2f
            val side = min(width, height).toFloat()
            val radius = side * (0.13f + 0.08f * p)
            val angle = p * 420f

            panelPaint.alpha = (184f * overall).toInt()
            canvas.drawRect(0f, 0f, w, h, panelPaint)

            linePaint.color = Color.rgb(95, 110, 135)
            linePaint.alpha = (38f * overall).toInt()
            linePaint.strokeWidth = 1f * density
            val grid = 42f * density
            var gx = (w % grid) / 2f
            while (gx < w) { canvas.drawLine(gx, 0f, gx, h, linePaint); gx += grid }
            var gy = (h % grid) / 2f
            while (gy < h) { canvas.drawLine(0f, gy, w, gy, linePaint); gy += grid }

            borderPaint.alpha = (alpha * 0.36f).toInt()
            borderPaint.strokeWidth = 1.3f * density
            canvas.drawCircle(cx, cy, radius * 1.55f, borderPaint)
            canvas.drawCircle(cx, cy, radius * 1.82f, borderPaint)
            glowPaint.alpha = (alpha * 0.74f).toInt()
            glowPaint.strokeWidth = 3.2f * density
            glowPaint.setShadowLayer(18f * density, 0f, 0f, Color.rgb(255, 15, 62))
            canvas.drawCircle(cx, cy, radius, glowPaint)
            glowPaint.clearShadowLayer()

            borderPaint.alpha = alpha
            borderPaint.strokeWidth = 4f * density
            val orbit = RectF(cx - radius * 1.55f, cy - radius * 1.55f,
                cx + radius * 1.55f, cy + radius * 1.55f)
            canvas.drawArc(orbit, angle, 230f, false, borderPaint)
            linePaint.color = Color.rgb(87, 165, 255)
            linePaint.alpha = (alpha * 0.92f).toInt()
            linePaint.strokeWidth = 3f * density
            canvas.drawArc(orbit, angle + 185f, 118f, false, linePaint)

            for (i in 0 until 26) {
                val a = Math.toRadians((i * 13.7f + angle).toDouble())
                val orbitRadius = radius * (1.28f + (i % 4) * 0.16f)
                val px = cx + kotlin.math.cos(a).toFloat() * orbitRadius
                val py = cy + kotlin.math.sin(a).toFloat() * orbitRadius
                val particle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (i % 3 == 0) Color.rgb(102, 194, 255) else Color.rgb(255, 55, 96)
                    this.alpha = (alpha * (0.28f + (i % 4) * 0.16f)).toInt()
                }
                canvas.drawCircle(px, py, (1f + (i % 3) * 0.5f) * density, particle)
            }

            linePaint.color = Color.rgb(255, 54, 94)
            linePaint.alpha = (alpha * 0.52f).toInt()
            linePaint.strokeWidth = 1.4f * density
            val sweepY = h * (0.16f + 0.68f * p)
            canvas.drawLine(w * 0.11f, sweepY, w * 0.89f, sweepY, linePaint)

            val panelW = min(width - 40f * density, 460f * density)
            val panelH = 170f * density
            val panelRect = RectF(cx - panelW / 2f, cy + side * 0.205f - panelH / 2f,
                cx + panelW / 2f, cy + side * 0.205f + panelH / 2f)
            panelPaint.alpha = (214f * overall).toInt()
            canvas.drawRoundRect(panelRect, 18f * density, 18f * density, panelPaint)
            borderPaint.alpha = (alpha * 0.76f).toInt()
            borderPaint.strokeWidth = 1.1f * density
            canvas.drawRoundRect(panelRect, 18f * density, 18f * density, borderPaint)

            titlePaint.alpha = alpha
            subPaint.alpha = alpha
            gamePaint.alpha = (alpha * 0.94f).toInt()
            val top = panelRect.centerY() - 36f * density
            canvas.drawText("GAME SESSION", cx, top, titlePaint)
            val phase = when {
                p < 0.20f -> "LINKING GAME PROFILE"
                p < 0.43f -> "APPLYING DEVICE SETTINGS"
                p < 0.68f -> "SYNCING INPUT & DISPLAY"
                p < 0.88f -> "PREPARING GAME ENVIRONMENT"
                else -> "READY"
            }
            canvas.drawText(phase, cx, top + 22f * density, subPaint)
            canvas.drawText(gameName.take(48), cx, top + 47f * density, gamePaint)

            val left = panelRect.left + 28f * density
            val right = panelRect.right - 28f * density
            val progressY = panelRect.bottom - 28f * density
            linePaint.color = Color.rgb(62, 72, 88)
            linePaint.alpha = (alpha * 0.8f).toInt()
            linePaint.strokeWidth = 3f * density
            canvas.drawLine(left, progressY, right, progressY, linePaint)
            linePaint.color = Color.rgb(255, 43, 86)
            linePaint.strokeWidth = 3f * density
            canvas.drawLine(left, progressY, left + (right - left) * p, progressY, linePaint)
            subPaint.alpha = (alpha * 0.65f).toInt()
            subPaint.textSize = 7f * density
            canvas.drawText("SESSION PREPARATION  ·  ${(p * 100f).toInt()}%", cx,
                progressY + 17f * density, subPaint)
            subPaint.textSize = 10f * density

            linePaint.alpha = (alpha * 0.8f).toInt()
            linePaint.strokeWidth = 2f * density
            val edge = 18f * density
            val corner = 18f * density
            canvas.drawLine(edge, edge + corner, edge, edge, linePaint)
            canvas.drawLine(edge, edge, edge + corner, edge, linePaint)
            canvas.drawLine(w - edge - corner, edge, w - edge, edge, linePaint)
            canvas.drawLine(w - edge, edge, w - edge, edge + corner, linePaint)
            if (isAttachedToWindow && p < 1f) postInvalidateOnAnimation()
        }
    }
}
