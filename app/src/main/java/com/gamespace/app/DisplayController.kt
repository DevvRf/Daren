package com.gamespace.app

import android.content.Context
import android.view.WindowManager
import kotlin.math.abs

/**
 * Refresh-rate controls. The panel calls the Context overload so a Shizuku
 * UserService can finish binding before settings are written and read back.
 */
object DisplayController {

    fun supportedRefreshRates(context: Context): List<Float> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val display = wm.defaultDisplay
        @Suppress("DEPRECATION")
        return display.supportedModes.map { it.refreshRate }.distinct().sorted()
    }

    @Suppress("DEPRECATION")
    fun currentRefreshRate(context: Context): Float {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return wm.defaultDisplay.refreshRate
    }

    fun setSystemWideRefreshRate(context: Context, hz: Float): Boolean {
        if (hz <= 0f) return false
        val target = hz.toInt().coerceAtLeast(1)
        if (run(context, "settings put system peak_refresh_rate $target") == null) return false
        if (run(context, "settings put system min_refresh_rate $target") == null) return false
        val peak = run(context, "settings get system peak_refresh_rate")?.trim()?.toFloatOrNull() ?: return false
        val min = run(context, "settings get system min_refresh_rate")?.trim()?.toFloatOrNull() ?: return false
        return abs(peak - target) < 1.1f && abs(min - target) < 1.1f
    }

    /** Kept for compatibility with older in-app callers. */
    fun setSystemWideRefreshRate(hz: Float): Boolean {
        if (hz <= 0f || !ShizukuManager.hasPermission() || ShizukuManager.exec("id -u")?.trim() != "2000") return false
        val target = hz.toInt().coerceAtLeast(1)
        if (ShizukuManager.exec("settings put system peak_refresh_rate $target") == null) return false
        if (ShizukuManager.exec("settings put system min_refresh_rate $target") == null) return false
        val peak = ShizukuManager.exec("settings get system peak_refresh_rate")?.trim()?.toFloatOrNull() ?: return false
        val min = ShizukuManager.exec("settings get system min_refresh_rate")?.trim()?.toFloatOrNull() ?: return false
        return abs(peak - target) < 1.1f && abs(min - target) < 1.1f
    }

    fun resetSystemWideRefreshRate(context: Context): Boolean {
        val a = run(context, "settings delete system peak_refresh_rate") ?: return false
        val b = run(context, "settings delete system min_refresh_rate") ?: return false
        if (a.contains("ERROR:", true) || b.contains("ERROR:", true)) return false
        val peak = run(context, "settings get system peak_refresh_rate")?.trim() ?: return false
        val min = run(context, "settings get system min_refresh_rate")?.trim() ?: return false
        return (peak == "null" || peak.isEmpty()) && (min == "null" || min.isEmpty())
    }

    /** Kept for compatibility with older in-app callers. */
    fun resetSystemWideRefreshRate(): Boolean {
        if (!ShizukuManager.hasPermission() || ShizukuManager.exec("id -u")?.trim() != "2000") return false
        val a = ShizukuManager.exec("settings delete system peak_refresh_rate") ?: return false
        val b = ShizukuManager.exec("settings delete system min_refresh_rate") ?: return false
        if (a.contains("ERROR:", true) || b.contains("ERROR:", true)) return false
        val peak = ShizukuManager.exec("settings get system peak_refresh_rate")?.trim() ?: return false
        val min = ShizukuManager.exec("settings get system min_refresh_rate")?.trim() ?: return false
        return (peak == "null" || peak.isEmpty()) && (min == "null" || min.isEmpty())
    }

    private fun run(context: Context, command: String): String? {
        return try {
            if (!ShizukuManager.hasPermission()) return null
            val uid = ShizukuManager.exec("id -u")?.trim()
            if (uid != "2000") return null
            ShizukuManager.execWhenReady(context.applicationContext, command, 6500L)
        } catch (_: Exception) { null }
    }
}
