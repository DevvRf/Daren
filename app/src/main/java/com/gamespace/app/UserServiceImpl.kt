package com.gamespace.app

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Runs inside the Shizuku UserService process. With the ADB backend this is
 * UID shell (2000), which can use Android's documented input shell command.
 * The app process never receives shell/root privileges itself.
 */
class UserServiceImpl : IUserService.Stub() {

    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("/system/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).readText()
            process.waitFor()
            output
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }

    /**
     * Sends one user-requested upward swipe through Android's input command.
     * Numeric arguments are passed directly (no shell interpolation).
     * Returns "OK" only when the platform command exits successfully.
     */
    override fun injectSwipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Int
    ): String {
        if (startX < 0 || startY < 0 || endX < 0 || endY < 0) {
            return "ERROR: Invalid negative screen coordinate."
        }
        if (endY >= startY) return "ERROR: Drag must move upward."
        if (durationMs !in 80..1500) return "ERROR: Swipe duration is outside the supported range."

        return try {
            val process = ProcessBuilder(
                "/system/bin/input", "touchscreen", "swipe",
                startX.toString(), startY.toString(),
                endX.toString(), endY.toString(), durationMs.toString()
            ).redirectErrorStream(true).start()

            val finished = process.waitFor(4, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return "ERROR: Android input command timed out."
            }

            val output = BufferedReader(InputStreamReader(process.inputStream)).readText().trim()
            if (process.exitValue() == 0) "OK"
            else "ERROR: input exited ${process.exitValue()}${if (output.isNotEmpty()) ": $output" else "."}"
        } catch (e: Exception) {
            "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    override fun destroy() {
        System.exit(0)
    }
}
