package com.gamespace.app

import android.content.Context
import android.graphics.Point
import android.view.WindowManager
import kotlin.math.roundToInt

/** Computes the bounded upward swipe geometry; Drag percentage controls speed only. */
object DragInputController {

    data class Plan(
        val endY: Float,
        val durationMs: Int
    )

    fun createPlan(
        context: Context,
        startY: Float,
        dragPercent: Int
    ): Plan? {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val displaySize = Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealSize(displaySize)

        val height = displaySize.y.coerceAtLeast(1)
        val density = context.resources.displayMetrics.density.coerceAtLeast(0.5f)
        val topSafeArea = (24f * density).roundToInt().coerceIn(0, height - 1)
        val safeStartY = startY.coerceIn(0f, (height - 1).toFloat())

        // Keep a consistent swipe distance independent of bubble size. Bubble
        // diameter only defines the trigger zone; Drag % exclusively controls speed.
        val preferredTravel = (height * 0.34f).roundToInt()
        val endY = (safeStartY - preferredTravel).coerceAtLeast(topSafeArea.toFloat())
        if (safeStartY - endY < (96f * density)) return null

        val percent = dragPercent.coerceIn(5, 100)
        val duration = (1250 - ((percent - 5) * 1080 / 95)).coerceIn(170, 1250)
        return Plan(endY = endY, durationMs = duration)
    }
}
