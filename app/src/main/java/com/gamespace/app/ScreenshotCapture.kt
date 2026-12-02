package com.gamespace.app

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper

/** Captures a user-requested screenshot through Shizuku shell without MediaProjection. */
object ScreenshotCapture {
    data class Result(val success: Boolean, val message: String, val filePath: String? = null)

    private val mainHandler = Handler(Looper.getMainLooper())

    fun capture(context: Context, callback: (Result) -> Unit) {
        val appContext = context.applicationContext
        Thread({
            val result = try {
                val directory = "/sdcard/Pictures/Game Suite"
                val filename = "GameSuite_${System.currentTimeMillis()}.png"
                val path = "$directory/$filename"
                val safePath = "'${path.replace("'", "'\\''")}'"
                val command = "/system/bin/mkdir -p '/sdcard/Pictures/Game Suite' && /system/bin/screencap -p $safePath && /system/bin/test -s $safePath && echo GAME_SUITE_SCREENSHOT_OK"

                var output: String? = ShizukuManager.execWhenReady(appContext, command, 7000L)
                var accessNote: String? = if (output?.contains("GAME_SUITE_SCREENSHOT_OK") == true) null
                    else ShizukuManager.lastBindError() ?: output?.trim()?.take(180)

                // Root is a transparent fallback only; Shizuku remains the primary backend.
                if (output?.contains("GAME_SUITE_SCREENSHOT_OK") != true && RootUtils.isRootAvailable()) {
                    output = RootUtils.runAsRoot(command)
                }
                if (output?.contains("GAME_SUITE_SCREENSHOT_OK") != true) {
                    throw IllegalStateException(
                        accessNote?.takeIf { it.isNotBlank() }
                            ?: "UserService Shizuku gagal menjalankan screencap. Periksa status Shizuku dan izin Game Suite."
                    )
                }

                MediaScannerConnection.scanFile(appContext, arrayOf(path), arrayOf("image/png"), null)
                Result(true, "Screenshot tersimpan · Pictures/Game Suite/$filename", path)
            } catch (error: Exception) {
                Result(false, "Screenshot gagal: ${error.message ?: error.javaClass.simpleName}")
            }
            mainHandler.post { callback(result) }
        }, "gamesuite-screenshot").apply {
            isDaemon = true
            start()
        }
    }
}
