package com.gamespace.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Detects the current foreground app. Prefers UsageStatsManager (needs
 * only the user-grantable "Usage access" permission, no root/Shizuku) and
 * falls back to the privileged dumpsys path only if that's unavailable.
 * Reports which method it used so callers/UI can be honest about it.
 */
object ForegroundAppDetector {

    enum class Method { USAGE_STATS, PRIVILEGED_SHELL, NONE }

    data class Result(val packageName: String?, val method: Method)

    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            appOps.unsafeCheckOpNoThrow(
                "android:get_usage_stats", Process.myUid(), context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            false
        }
    }

    fun detect(context: Context): Result {
        if (hasUsageAccess(context)) {
            val pkg = detectViaUsageStats(context)
            if (pkg != null) return Result(pkg, Method.USAGE_STATS)
        }
        if (PrivilegedExec.isAvailable()) {
            val pkg = PrivilegedExec.foregroundPackage()
            if (pkg != null) return Result(pkg, Method.PRIVILEGED_SHELL)
        }
        return Result(null, Method.NONE)
    }

    /** Foreground lookup for Macro safety; never falls back to root or shell commands. */
    fun detectUsageStatsOnly(context: Context): String? {
        if (!hasUsageAccess(context)) return null
        return try { detectViaUsageStats(context) } catch (_: Throwable) { null }
    }

    // A foreground app only produces ONE event when it opens, so a fixed "last 10 s"
    // window loses it while the user is still playing. Remember the last known
    // foreground package and only read the events that arrived since the last poll.
    private var lastForegroundPkg: String? = null
    private var lastQueryEnd = 0L

    @Synchronized
    private fun detectViaUsageStats(context: Context): String? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        // First call (or after the process restarted): look back 1 hour to find the
        // current app. Afterwards: only since the previous poll (+1 s overlap).
        val start = if (lastQueryEnd == 0L) end - 3_600_000L else lastQueryEnd - 1_000L
        val events = usm.queryEvents(start, end)
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                lastForegroundPkg = event.packageName
            }
        }
        lastQueryEnd = end
        return lastForegroundPkg
    }
}
