package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.max

/** Non-touchable visual indicator for the Drag circle; physical input remains owned by the native pipeline. */
class DragZoneOverlay(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: ZoneView? = null
    private var params: WindowManager.LayoutParams? = null
    private var current: DragSettings = DragSettings()

    fun show(settings: DragSettings) {
        current = settings.normalized()
        val size = diameterPx(current)
        val screen = MacroShizukuClient.screenSize(appContext)
        // Keep the drawn centre aligned with the native hit-zone centre even at screen edges.
        // A circle may be partially off-screen; clamping its top-left would shift the real target.
        val x = (current.centerX * screen.x - size / 2f).toInt()
        val y = (current.centerY * screen.y - size / 2f).toInt()
        val indicator = view
        if (indicator == null) {
            val created = ZoneView(appContext, current)
            val lp = WindowManager.LayoutParams(
                size,
                size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = x
                this.y = y
                title = "Game Suite Drag Zone"
            }
            try {
                windowManager.addView(created, lp)
                view = created
                params = lp
            } catch (_: Throwable) {
                view = null
                params = null
            }
        } else {
            indicator.updateSettings(current)
            val lp = params ?: return
            lp.width = size
            lp.height = size
            lp.x = x
            lp.y = y
            try { windowManager.updateViewLayout(indicator, lp) } catch (_: Throwable) { hide() }
        }
    }

    fun update(settings: DragSettings) {
        current = settings.normalized()
        if (current.enabled) show(current) else hide()
    }

    fun hide() {
        val old = view ?: return
        try { windowManager.removeView(old) } catch (_: Throwable) { }
        view = null
        params = null
    }

    private fun diameterPx(settings: DragSettings): Int =
        (settings.sizeDp * appContext.resources.displayMetrics.density).toInt().coerceIn(24, 3000)

    private class ZoneView(context: Context, initial: DragSettings) : View(context) {
        private val density = resources.displayMetrics.density
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, 2f * density)
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, density)
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textSize = 9f * density
        }
        private var settings = initial

        fun updateSettings(value: DragSettings) {
            settings = value.normalized()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = (minOf(width, height) / 2f - 3f * density).coerceAtLeast(2f)
            val accent = GameSuiteTheme.color(context)
            val opacity = settings.opacityPercent / 100f
            val alpha = (opacity * 220f).toInt().coerceIn(0, 220)
            fill.color = (accent and 0x00FFFFFF) or (((alpha * 0.10f).toInt() shl 24))
            ring.color = (accent and 0x00FFFFFF) or (alpha shl 24)
            inner.color = (accent and 0x00FFFFFF) or ((alpha * 0.55f).toInt() shl 24)
            label.color = (accent and 0x00FFFFFF) or ((alpha * 0.8f).toInt() shl 24)
            canvas.drawCircle(cx, cy, radius, fill)
            canvas.drawCircle(cx, cy, radius, ring)
            canvas.drawCircle(cx, cy, radius * 0.66f, inner)
            canvas.drawLine(cx - radius * 0.25f, cy, cx + radius * 0.25f, cy, inner)
            canvas.drawLine(cx, cy - radius * 0.25f, cx, cy + radius * 0.25f, inner)
            canvas.drawText("DRAG ZONE", cx, cy + radius * 0.78f, label)
        }
    }
}
