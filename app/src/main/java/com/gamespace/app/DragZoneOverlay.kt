package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.max

/** Runtime-only visual marker. It is deliberately not touchable; the native engine owns the hit zone. */
class DragZoneOverlay(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: ZoneView? = null
    private var params: WindowManager.LayoutParams? = null
    private var current: DragSettings = DragSettings()

    fun show(settings: DragSettings) {
        current = settings.normalized()
        if (!current.enabled) {
            hide()
            return
        }
        val size = diameterPx(current)
        val screen = MacroShizukuClient.screenSize(appContext)
        // The circle may be clipped at an edge; its centre must stay aligned with native hit-testing.
        val x = (current.centerX * screen.x - size / 2f).toInt()
        val y = (current.centerY * screen.y - size / 2f).toInt()
        val indicator = view
        if (indicator == null) {
            val created = ZoneView(appContext, current)
            val layout = WindowManager.LayoutParams(
                size,
                size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = x
                this.y = y
                // Keep the non-touchable overlay below Android's untrusted-touch
                // obscuring-opacity ceiling so physical touches can pass to the game.
                alpha = 0.75f
                title = "Game Suite Drag Indicator"
            }
            try {
                windowManager.addView(created, layout)
                view = created
                params = layout
            } catch (_: Throwable) {
                view = null
                params = null
            }
        } else {
            indicator.updateSettings(current)
            val layout = params ?: return
            layout.width = size
            layout.height = size
            layout.x = x
            layout.y = y
            try {
                windowManager.updateViewLayout(indicator, layout)
            } catch (_: Throwable) {
                hide()
            }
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
        private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 1.6f * density)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private var settings = initial.normalized()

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
            val alpha = (settings.opacityPercent * 255f / 100f).toInt().coerceIn(0, 255)
            fill.color = (accent and 0x00FFFFFF) or (((alpha * 0.09f).toInt() shl 24))
            ring.color = (accent and 0x00FFFFFF) or (alpha shl 24)
            inner.color = (accent and 0x00FFFFFF) or ((alpha * 0.46f).toInt() shl 24)
            arrow.color = (accent and 0x00FFFFFF) or ((alpha * 0.85f).toInt() shl 24)
            canvas.drawCircle(cx, cy, radius, fill)
            canvas.drawCircle(cx, cy, radius, ring)
            canvas.drawCircle(cx, cy, radius * 0.68f, inner)
            canvas.drawCircle(cx, cy, radius * 0.10f, inner)
            val tick = radius * 0.22f
            canvas.drawLine(cx - tick, cy, cx - tick * 0.55f, cy, inner)
            canvas.drawLine(cx + tick * 0.55f, cy, cx + tick, cy, inner)
            canvas.drawLine(cx, cy - tick, cx, cy - tick * 0.55f, inner)
            canvas.drawLine(cx, cy + tick * 0.55f, cx, cy + tick, inner)
            canvas.drawLine(cx, cy - radius * 0.34f, cx, cy - radius * 0.09f, arrow)
            canvas.drawLine(cx, cy - radius * 0.34f, cx - radius * 0.12f, cy - radius * 0.20f, arrow)
            canvas.drawLine(cx, cy - radius * 0.34f, cx + radius * 0.12f, cy - radius * 0.20f, arrow)
        }
    }
}
