package com.gamespace.app

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper

/** Captures a screenshot with Android screencap via Shizuku; does not use MediaProjection. */
object ScreenshotCapture {
    data class Result(val success: Boolean, val message: String, val filePath: String? = null)

    private val mainHandler = Handler(Looper.getMainLooper())

    fun capture(context: Context, callback: (Result) -> Unit) {
        val appContext = context.applicationContext
        Thread({
            val result = try {
                val filename = "GameSuite_${System.currentTimeMillis()}.png"
                val primaryDir = "/sdcard/Pictures/Game Suite"
                val fallbackDir = "/sdcard/DCIM/Screenshots"
                val command = """
                    for capture_dir in '$primaryDir' '$fallbackDir'; do
                        if mkdir -p "${'$'}capture_dir" 2>/dev/null; then
                            capture_file="${'$'}capture_dir/$filename"
                            if /system/bin/screencap -p "${'$'}capture_file" && test -s "${'$'}capture_file"; then
                                chmod 0644 "${'$'}capture_file" 2>/dev/null || true
                                echo GAME_SUITE_SCREENSHOT_OK:${'$'}capture_file
                                exit 0
                            fi
                        fi
                    done
                    echo 'ERROR: screencap gagal di Pictures dan DCIM.'
                    exit 1
                """.trimIndent()

                var output = ShizukuManager.execWhenReady(appContext, command, 10000L)
                var source = "Shizuku"
                if (output?.contains("GAME_SUITE_SCREENSHOT_OK:") != true && RootUtils.isRootAvailable()) {
                    output = RootUtils.runAsRoot(command)
                    source = "root"
                }
                val marker = output?.lineSequence()?.firstOrNull { it.contains("GAME_SUITE_SCREENSHOT_OK:") }
                val path = marker?.substringAfter("GAME_SUITE_SCREENSHOT_OK:")?.trim()
                if (path.isNullOrBlank()) {
                    val detail = output?.lineSequence()?.filter { it.isNotBlank() }?.toList()?.takeLast(4)?.joinToString(" · ")
                    val bindError = ShizukuManager.lastBindError()
                    throw IllegalStateException(
                        detail?.takeIf { it.isNotBlank() }
                            ?: bindError?.takeIf { it.isNotBlank() }
                            ?: "Shizuku tidak berhasil menjalankan /system/bin/screencap."
                    )
                }

                MediaScannerConnection.scanFile(appContext, arrayOf(path), arrayOf("image/png"), null)
                Result(true, "Screenshot tersimpan · ${path.substringAfter("/sdcard/")} · $source", path)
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
