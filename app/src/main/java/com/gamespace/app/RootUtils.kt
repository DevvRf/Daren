package com.gamespace.app

import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader

/**
 * Thin wrapper around `su -c`. Used only for the handful of things that
 * genuinely need root on stock Android:
 *  - reading another app's frame timing (for the FPS overlay)
 *  - writing the system color-matrix settings if WRITE_SECURE_SETTINGS
 *    wasn't granted via adb
 *
 * Every call is a single, explicit shell command — nothing is hidden from
 * the user and nothing touches any app other than reading public
 * `dumpsys` output.
 */
object RootUtils {

    private var rootAvailable: Boolean? = null

    fun isRootAvailable(): Boolean {
        rootAvailable?.let { return it }
        val result = runAsRoot("id")?.contains("uid=0") == true
        rootAvailable = result
        return result
    }

    fun runAsRoot(command: String): String? {
        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).readText()
            process.waitFor()
            output
        } catch (e: Exception) {
            null
        }
    }

    /** Returns the package name currently in the foreground, or null. */
    fun foregroundPackage(): String? = extractForegroundPackage(runAsRoot("dumpsys activity activities"))
}

/**
 * Parsing helpers shared by both privileged backends (root and Shizuku),
 * since the underlying shell commands are identical — only how the
 * command gets run (su vs. the Shizuku user service) differs.
 */
fun extractForegroundPackage(dump: String?): String? {
    dump ?: return null
    val patterns = listOf(
        Regex("(?i)mResumedActivity\\s*:\\s*ActivityRecord\\{[^}]*?\\s([a-zA-Z0-9_.]+)/"),
        Regex("(?i)topResumedActivity=ActivityRecord\\{[^}]*?\\s([a-zA-Z0-9_.]+)/"),
        Regex("(?i)(?:mResumedActivity|topResumedActivity).*?\\s([a-zA-Z0-9_.]+)/")
    )
    return patterns.firstNotNullOfOrNull { it.find(dump)?.groupValues?.getOrNull(1) }
}

/**
 * Reads FrameCompleted. Column zero is Flags, not a timestamp; reading it
 * as time caused valid games to report N/A or bogus FPS values.
 */
fun parseFpsFromFramestats(dump: String?): Int? {
    dump ?: return null
    val lines = dump.lineSequence().toList()
    val headerIndex = lines.indexOfFirst { it.startsWith("Flags,") }
    val header = if (headerIndex >= 0) lines[headerIndex].split(",") else emptyList()
    val completedIndex = header.indexOfFirst { it.trim().equals("FrameCompleted", true) }
        .takeIf { it >= 0 } ?: 13
    val timestamps = lines.drop(if (headerIndex >= 0) headerIndex + 1 else 0).mapNotNull { line ->
        if (line.trim().firstOrNull()?.isDigit() != true) return@mapNotNull null
        val value = line.trim().split(",").getOrNull(completedIndex)?.trim()?.toLongOrNull()
            ?: return@mapNotNull null
        value.takeIf { it > 0L && it < Long.MAX_VALUE - 1_000_000L }
    }.distinct().sorted()
    if (timestamps.size < 2) return null
    val sample = timestamps.takeLast(90)
    val windowNs = sample.last() - sample.first()
    if (windowNs < 100_000_000L || windowNs > 5_000_000_000L) return null
    return ((sample.size - 1) * 1_000_000_000.0 / windowNs).toInt().coerceIn(1, 240)
}

/** Fallback for games whose renderer is exposed through SurfaceFlinger layers. */
fun parseSurfaceFlingerLatency(dump: String?): Int? {
    dump ?: return null
    val timestamps = dump.lineSequence().drop(1).mapNotNull { line ->
        val columns = line.trim().split(Regex("\\s+"))
        columns.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L && it < Long.MAX_VALUE - 1_000_000L }
    }.distinct().sorted().toList()
    if (timestamps.size < 2) return null
    val sample = timestamps.takeLast(90)
    val windowNs = sample.last() - sample.first()
    if (windowNs < 100_000_000L || windowNs > 5_000_000_000L) return null
    return ((sample.size - 1) * 1_000_000_000.0 / windowNs).toInt().coerceIn(1, 240)
}
