package com.gamespace.app

import android.content.Context
import android.graphics.Point
import android.view.WindowManager
import kotlin.math.roundToInt

/** Builds one bounded upward swipe and executes it through the app's existing Shizuku shell. */
object DragInputController {

    data class Result(val success: Boolean, val message: String)

    /** Must be called from a worker thread, not the main thread. */
    fun sendUpwardSwipe(
        context: Context,
        touchX: Float,
        touchY: Float,
        dragPercent: Int
    ): Result {
        if (!ShizukuManager.hasPermission()) {
            return Result(false, "Shizuku belum aktif atau izin Game Suite belum diberikan.")
        }

        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val realSize = Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealSize(realSize)

        val width = realSize.x.coerceAtLeast(1)
        val height = realSize.y.coerceAtLeast(1)
        val density = context.resources.displayMetrics.density.coerceAtLeast(0.5f)
        val startX = touchX.roundToInt().coerceIn(0, width - 1)
        val startY = touchY.roundToInt().coerceIn(0, height - 1)

        // A percentage of the real display height makes the swipe useful in both
        // portrait scroll feeds and landscape controls without relying on stale app metrics.
        val minTravelPx = (160f * density).roundToInt()
        val travelPx = maxOf(minTravelPx, (height * 0.38f).roundToInt())
            .coerceAtMost((height - 1).coerceAtLeast(1))
        val topInsetPx = (24f * density).roundToInt().coerceAtMost(height - 1)
        val endY = (startY - travelPx).coerceAtLeast(topInsetPx)

        if (endY >= startY || startY - endY < (32f * density).roundToInt()) {
            return Result(false, "Posisi bubble terlalu dekat dengan tepi atas layar. Pindahkan bubble lebih ke bawah.")
        }

        // Lower percentage = slower swipe; higher percentage = faster swipe.
        val percent = dragPercent.coerceIn(5, 100)
        val durationMs = (1200 - ((percent - 5) * 1050 / 95)).coerceIn(150, 1200)

        // Values are validated integers generated locally; no user text is interpolated.
        // The exit marker lets us distinguish a completed input command from a failed one.
        val command = buildString {
            append("/system/bin/input touchscreen swipe ")
            append(startX).append(' ').append(startY).append(' ')
            append(startX).append(' ').append(endY).append(' ')
            append(durationMs)
            append("; result=\$?; uid=\$(/system/bin/id -u); ")
            append("printf '__GS_DRAG_RESULT:%s:UID:%s__\\n' \"\$result\" \"\$uid\"")
        }

        val response = ShizukuManager.execWhenReady(
            context.applicationContext,
            command,
            timeoutMs = 5000L
        )?.trim().orEmpty()

        val match = RESULT_MARKER.find(response)
            ?: return Result(
                false,
                response.ifBlank {
                    ShizukuManager.lastBindError() ?: "Shizuku shell tidak mengembalikan status perintah input."
                }
            )

        val exitCode = match.groupValues[1].toIntOrNull()
        val uid = match.groupValues[2].toIntOrNull()
        if (uid != 2000 && uid != 0) {
            return Result(false, "UserService berjalan dengan UID ${uid ?: "tidak diketahui"}, bukan shell (2000) atau root (0).")
        }
        if (exitCode != 0) {
            return Result(false, "Perintah Android input gagal (exit $exitCode). ${response.substringBefore(match.value)}".trim())
        }

        return Result(true, "Swipe dikirim melalui Shizuku (UID $uid).")
    }

    private val RESULT_MARKER = Regex("__GS_DRAG_RESULT:(\\d+):UID:(\\d+)__")
}
