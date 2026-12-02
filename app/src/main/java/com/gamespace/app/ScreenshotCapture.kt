package com.gamespace.app

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper

/** Captures a user-requested screenshot through the Shizuku/root shell, without MediaProjection. */
object ScreenshotCapture {
    data class Result(val success: Boolean, val message: String, val filePath: String? = null)

    private val mainHandler = Handler(Looper.getMainLooper())

    fun capture(context: Context, callback: (Result) -> Unit) {
        val appContext = context.applicationContext
        Thread({
            val result = try {
                ShizukuManager.ensureServiceBound(appContext)
                val shizukuReady = ShizukuManager.awaitServiceReady(5000L)
                val mode = PrivilegedExec.activeMode()
                if (!shizukuReady && mode == PrivilegeMode.NONE) {
                    throw IllegalStateException(
                        "Shizuku belum siap. Pastikan Shizuku aktif dan izin Game Suite diberikan."
                    )
                }

                val directory = "/sdcard/Pictures/Game Suite"
                val filename = "GameSuite_${System.currentTimeMillis()}.png"
                val path = "$directory/$filename"
                val command = "mkdir -p '/sdcard/Pictures/Game Suite' && screencap -p '$path' && test -s '$path' && echo GAME_SUITE_SCREENSHOT_OK"
                val output = PrivilegedExec.run(command)
                if (output?.contains("GAME_SUITE_SCREENSHOT_OK") != true) {
                    val detail = output?.trim()?.take(180).takeUnless { it.isNullOrEmpty() }
                    throw IllegalStateException(detail ?: "Perintah screencap tidak menghasilkan file.")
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
