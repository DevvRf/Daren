package com.gamespace.app

import android.content.Context
import kotlin.math.roundToInt

/** Builds a bounded single-swipe request and sends it through Shizuku UserService. */
object DragInputController {

    data class Result(val success: Boolean, val message: String)

    fun isAvailable(): Boolean = ShizukuManager.hasPermission()

    /** Must be called from a worker thread, not the main thread. */
    fun sendUpwardSwipe(
        context: Context,
        centerX: Float,
        centerY: Float,
        dragPercent: Int
    ): Result {
        if (!ShizukuManager.hasPermission()) {
            return Result(false, "Shizuku belum aktif atau izin Game Suite belum diberikan.")
        }

        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)
        val startX = centerX.roundToInt().coerceIn(0, width - 1)
        val startY = centerY.roundToInt().coerceIn(0, height - 1)
        val travelPx = (150f * metrics.density).roundToInt().coerceAtLeast(1)
        val endY = (startY - travelPx).coerceAtLeast(1)

        if (startY - endY < (32f * metrics.density).roundToInt()) {
            return Result(false, "Bubble terlalu dekat dengan tepi atas layar.")
        }

        // Lower percentage = slower swipe; higher percentage = faster swipe.
        val percent = dragPercent.coerceIn(5, 100)
        val durationMs = (1100 - ((percent - 5) * 980 / 95)).coerceIn(120, 1100)

        val response = ShizukuManager.injectSwipeWhenReady(
            context.applicationContext,
            startX,
            startY,
            startX,
            endY,
            durationMs
        )
        return if (response == "OK") {
            Result(true, "Drag terkirim.")
        } else {
            Result(false, response ?: ShizukuManager.lastBindError() ?: "Swipe gagal dikirim melalui Shizuku.")
        }
    }
}
