package com.gamespace.app

import android.content.Context
import android.graphics.Point
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * Converts the user-configured speed into a repeatable upward gesture plan.
 * The gesture is coordinate-based, so the same engine is used by games and regular apps;
 * the receiving app decides what its normal touchscreen gesture means.
 */
object UniversalDragMotionController {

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
        val topSafeArea = (18f * density).roundToInt().coerceIn(0, height - 1)
        val safeStartY = startY.coerceIn(0f, (height - 1).toFloat())

        // A fixed stroke length keeps Bubble size independent from scroll distance.
        // Shorter paths are allowed near the top edge; a tiny path is rejected because
        // many apps will not classify it as a scroll gesture.
        val preferredTravel = (height * 0.34f).roundToInt()
        val endY = (safeStartY - preferredTravel).coerceAtLeast(topSafeArea.toFloat())
        val actualTravel = safeStartY - endY
        val minimumTravel = (40f * density).coerceAtMost((height / 3f).coerceAtLeast(1f))
        if (actualTravel < minimumTravel) return null

        val speed = dragPercent.coerceIn(5, 100)
        // 5% = deliberately slow; 100% = fast. This duration is applied to each
        // upward stroke while physical touch-monitoring confirms the user's hold.
        val duration = (1450 - ((speed - 5) * 1270 / 95)).coerceIn(180, 1450)
        return Plan(endY = endY, durationMs = duration)
    }
}
