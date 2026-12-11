package com.gamespace.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager
import kotlin.math.abs

/** Android display policy may select a different active mode than a stored preference. */
object DisplayController {
    data class ApplyResult(
        val preferenceVerified: Boolean,
        val actualRefreshRate: Float?,
        val actualMatchesRequest: Boolean
    )

    fun supportedRefreshRates(context: Context): List<Float> {
        val manager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = manager?.getDisplay(Display.DEFAULT_DISPLAY)
        val modes = display?.supportedModes?.map { it.refreshRate } ?: run {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            @Suppress("DEPRECATION")
            wm.defaultDisplay.supportedModes.map { it.refreshRate }
        }
        return modes.distinctBy { it.toInt() }.sorted()
    }

    fun currentRefreshRate(context: Context): Float? {
        return runCatching {
            val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            manager.getDisplay(Display.DEFAULT_DISPLAY)?.mode?.refreshRate
        }.getOrNull() ?: runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            @Suppress("DEPRECATION")
            wm.defaultDisplay.refreshRate
        }.getOrNull()
    }

    fun storedPreference(context: Context): Float? =
        readSetting(context, "system", "peak_refresh_rate")?.toFloatOrNull()?.takeIf { it > 0f }

    fun applySystemWideRefreshRate(context: Context, hz: Float): ApplyResult {
        if (hz <= 0f) return ApplyResult(false, currentRefreshRate(context), false)
        val target = hz.toInt().coerceAtLeast(1)
        if (supportedRefreshRates(context).none { abs(it - target) < 1.1f }) {
            return ApplyResult(false, currentRefreshRate(context), false)
        }

        val xiaomiDevice = listOf(android.os.Build.MANUFACTURER, android.os.Build.BRAND).any {
            it.contains("xiaomi", true) || it.contains("redmi", true) || it.contains("poco", true)
        }
        // Some MIUI/HyperOS builds expose this preference. Only write it when it already exists.
        if (xiaomiDevice) {
            val userRate = readSetting(context, "system", "user_refresh_rate")
                ?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            if (userRate != null) run(context, "settings put system user_refresh_rate $target")
        }

        val peakWrite = run(context, "settings put system peak_refresh_rate $target")
        val minWrite = run(context, "settings put system min_refresh_rate $target")
        if (peakWrite == null || minWrite == null) {
            return ApplyResult(false, currentRefreshRate(context), false)
        }

        val peak = readSetting(context, "system", "peak_refresh_rate")?.toFloatOrNull()
        val min = readSetting(context, "system", "min_refresh_rate")?.toFloatOrNull()
        val userRate = if (xiaomiDevice) readSetting(context, "system", "user_refresh_rate")?.toFloatOrNull() else null
        val preferenceVerified = peak != null && min != null &&
            abs(peak - target) < 1.1f && abs(min - target) < 1.1f &&
            (userRate == null || abs(userRate - target) < 1.1f)

        var actual = currentRefreshRate(context)
        for (attempt in 0 until 8) {
            if (actual != null && abs(actual - target) < 1.1f) break
            try { Thread.sleep(180L) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
            actual = currentRefreshRate(context)
        }
        return ApplyResult(preferenceVerified, actual, actual != null && abs(actual - target) < 1.1f)
    }

    fun setSystemWideRefreshRate(context: Context, hz: Float): Boolean =
        applySystemWideRefreshRate(context, hz).preferenceVerified

    /** Compatibility overload retained for existing callers. */
    fun setSystemWideRefreshRate(hz: Float): Boolean {
        val target = hz.toInt().coerceAtLeast(1)
        if (hz <= 0f || !ShizukuManager.hasPermission() ||
            ShizukuManager.exec("id -u")?.trim() != "2000") return false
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
        val peak = readSetting(context, "system", "peak_refresh_rate")
        val min = readSetting(context, "system", "min_refresh_rate")
        return (peak == null || peak == "null" || peak.isEmpty()) &&
            (min == null || min == "null" || min.isEmpty())
    }

    fun resetSystemWideRefreshRate(): Boolean {
        if (!ShizukuManager.hasPermission() || ShizukuManager.exec("id -u")?.trim() != "2000") return false
        val a = ShizukuManager.exec("settings delete system peak_refresh_rate") ?: return false
        val b = ShizukuManager.exec("settings delete system min_refresh_rate") ?: return false
        if (a.contains("ERROR:", true) || b.contains("ERROR:", true)) return false
        val peak = ShizukuManager.exec("settings get system peak_refresh_rate")?.trim() ?: return false
        val min = ShizukuManager.exec("settings get system min_refresh_rate")?.trim() ?: return false
        return (peak == "null" || peak.isEmpty()) && (min == "null" || min.isEmpty())
    }

    private fun readSetting(context: Context, table: String, key: String): String? {
        if (table !in setOf("system", "global", "secure") ||
            key !in setOf("peak_refresh_rate", "min_refresh_rate", "user_refresh_rate")) return null
        return run(context, "settings get $table $key")?.trim()
    }

    private fun run(context: Context, command: String): String? {
        return try {
            when (PrivilegedExec.activeMode()) {
                PrivilegeMode.SHIZUKU -> {
                    if (!ShizukuManager.hasPermission() || ShizukuManager.exec("id -u")?.trim() != "2000") null
                    else ShizukuManager.execWhenReady(context.applicationContext, command, 6500L)
                }
                PrivilegeMode.ROOT -> RootUtils.runAsRoot(command)
                PrivilegeMode.NONE -> null
            }
        } catch (_: Exception) { null }
    }
}
