package com.gamespace.app

import android.content.Context
import android.graphics.Point
import android.view.WindowManager
import kotlin.math.roundToInt

/** Creates one continuous upward gesture to the safe upper edge. */
object DragInputController {
    data class Plan(val endY: Float, val durationMs: Int)

    fun createPlan(context: Context, startY: Float, speedPercent: Int): Plan? {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val size = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(size)
        val height = size.y.coerceAtLeast(1)
        val density = context.resources.displayMetrics.density.coerceAtLeast(0.5f)
        val safeTop = (24f * density).roundToInt().coerceIn(0, height - 1)
        val safeStart = startY.coerceIn(0f, (height - 1).toFloat())
        val endY = safeTop.toFloat()
        if (safeStart - endY < 96f * density) return null
        val speed = speedPercent.coerceIn(5, 100)
        val duration = (1250 - ((speed - 5) * 1080 / 95)).coerceIn(170, 1250)
        return Plan(endY, duration)
    }
}
