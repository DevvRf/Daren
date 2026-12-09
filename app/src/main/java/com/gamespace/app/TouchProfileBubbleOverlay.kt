package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * Non-touchable in-game zone indicator matching Zayon's Drag/Stable Aim bubbles.
 * It is deliberately visual-only: the underlying game keeps receiving all touches.
 */
class TouchProfileBubbleOverlay(
    context: Context,
    private val windowManager: WindowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
) {
    private val appContext = context.applicationContext
    private var view: BubbleView? = null
    private var params: WindowManager.LayoutParams? = null
    private var lastProfile: TouchProfileSettings? = null

    fun update(profile: TouchProfileSettings, accent: Int = GameSuiteTheme.color(appContext)) {
        val next = profile.normalized()
        if (!next.enabled || next.opacity <= 0) {
            hide()
            return
        }

        val metrics = appContext.resources.displayMetrics
        val sizePx = ((next.size + 4) * metrics.density).roundToInt().coerceAtLeast(1)
        val halfSizeDp = next.size / 2f
        val density = metrics.density
        // Match Zayon: keep the bubble center at least radius + 8dp from each edge.
        val usableWidthDp = metrics.widthPixels / density
        val usableHeightDp = metrics.heightPixels / density
        val centerXDp = (next.centerX * usableWidthDp).coerceIn(
            halfSizeDp + 8f, (usableWidthDp - halfSizeDp - 8f).coerceAtLeast(halfSizeDp + 8f)
        )
        val centerYDp = (next.centerY * usableHeightDp).coerceIn(
            halfSizeDp + 8f, (usableHeightDp - halfSizeDp - 8f).coerceAtLeast(halfSizeDp + 8f)
        )
        val centerX = centerXDp * density
        val centerY = centerYDp * density
        val lp = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (centerX - sizePx / 2f).roundToInt()
            y = (centerY - sizePx / 2f).roundToInt()
            alpha = (next.opacity / 100f * 0.3f).coerceIn(0f, 0.3f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
            }
        }

        val currentView = view
        if (currentView == null) {
            val bubble = BubbleView(appContext, next, accent, metrics.density)
            try {
                windowManager.addView(bubble, lp)
                view = bubble
                params = lp
                lastProfile = next
            } catch (error: Throwable) {
                view = null
                params = null
                lastProfile = null
                android.util.Log.w("GameSuiteTouchBubble", "Could not attach touch-zone bubble", error)
            }
            return
        }

        try {
            val previous = params
            if (previous == null || previous.width != lp.width || previous.height != lp.height) {
                windowManager.removeViewImmediate(currentView)
                val bubble = BubbleView(appContext, next, accent, metrics.density)
                windowManager.addView(bubble, lp)
                view = bubble
                params = lp
            } else {
                currentView.update(next, accent, metrics.density)
                windowManager.updateViewLayout(currentView, lp)
                params = lp
            }
            lastProfile = next
        } catch (error: Throwable) {
            android.util.Log.w("GameSuiteTouchBubble", "Could not update touch-zone bubble", error)
            hide()
        }
    }

    fun hide() {
        val current = view ?: return
        try {
            windowManager.removeViewImmediate(current)
        } catch (_: Throwable) {
        } finally {
            view = null
            params = null
            lastProfile = null
        }
    }

    private class BubbleView(
        context: Context,
        private var profile: TouchProfileSettings,
        private var accent: Int,
        private var density: Float
    ) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        init {
            background = ColorDrawable(Color.TRANSPARENT)
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun update(value: TouchProfileSettings, color: Int, newDensity: Float) {
            profile = value.normalized()
            accent = color
            density = newDensity
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val centerX = width / 2f
            val centerY = height / 2f
            val diameter = profile.size * density
            val radius = diameter / 2f

            // Zayon uses a fixed 25% fill tint and applies profile opacity once
            // at the WindowManager surface alpha (opacity / 100 * 0.3).
            fill.color = Color.argb(64, 11, 26, 43) // Zayon zy_ov_hex at 25% alpha
            canvas.drawCircle(centerX, centerY, radius, fill)

            outline.color = accent
            outline.strokeWidth = 3f * density
            canvas.drawCircle(centerX, centerY, (radius - 1.5f * density).coerceAtLeast(0f), outline)

            fill.color = accent
            canvas.drawCircle(centerX, centerY, diameter * 0.11f, fill)
        }
    }
}
