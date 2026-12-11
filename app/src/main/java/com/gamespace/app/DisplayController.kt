package com.gamespace.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager
import android.os.Build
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
        val supported = supportedRefreshRates(context)
        if (supported.none { abs(it - target) < 1.1f }) {
            return ApplyResult(false, currentRefreshRate(context), false)
        }

        // Xiaomi ROMs can keep their vendor refresh policy above generic AOSP values.
        // Try the matching vendor key first; accept it only after physical-mode readback.
        if (isXiaomi()) {
            val vendorResult = applyXiaomiRefreshRate(context, target, supported)
            if (vendorResult?.actualMatchesRequest == true) return vendorResult
        }

        val peakWrite = run(context, "settings put system peak_refresh_rate $target")
        val minWrite = run(context, "settings put system min_refresh_rate $target")
        if (peakWrite == null || minWrite == null) {
            val actual = currentRefreshRate(context)
            return ApplyResult(false, actual, actual != null && abs(actual - target) < 1.1f)
        }
        val peak = readSetting(context, "system", "peak_refresh_rate")?.toFloatOrNull()
        val min = readSetting(context, "system", "min_refresh_rate")?.toFloatOrNull()
        val preferenceVerified = peak != null && min != null &&
            abs(peak - target) < 1.1f && abs(min - target) < 1.1f
        val actual = awaitPhysicalMode(context, target)
        return ApplyResult(preferenceVerified, actual, actual != null && abs(actual - target) < 1.1f)
    }

    private fun isXiaomi(): Boolean {
        val maker = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        return maker in setOf("xiaomi", "redmi", "poco") ||
            brand in setOf("xiaomi", "redmi", "poco")
    }

    private fun applyXiaomiRefreshRate(
        context: Context,
        target: Int,
        supported: List<Float>
    ): ApplyResult? {
        val hyperOsName = run(context, "getprop ro.miui.ui.version.name").orEmpty().trim().uppercase()
        val displayName = Build.DISPLAY.uppercase()
        val hyperOs1 = hyperOsName.startsWith("OS1") || displayName.contains("OS1.")
        val key = if (hyperOs1) "user_refresh_rate" else "miui_refresh_rate"
        val previous = readSetting(context, "secure", key)
        val maximum = supported.maxOrNull()?.toInt()
        val minimum = supported.minOrNull()?.toInt()

        // HyperOS 1 exposes fixed min/max as a binary vendor mode.
        // Later HyperOS/MIUI builds use the selected Hz in miui_refresh_rate.
        val value = if (hyperOs1) {
            when (target) {
                maximum -> "1"
                minimum -> "0"
                else -> return null
            }
        } else target.toString()

        if (run(context, "settings put secure $key $value") == null) return null
        if (readSetting(context, "secure", key)?.trim() != value) {
            restoreSetting(context, key, previous)
            return null
        }
        val actual = awaitPhysicalMode(context, target)
        val matches = actual != null && abs(actual - target) < 1.1f
        if (!matches) {
            restoreSetting(context, key, previous)
        } else {
            // Keep the exact pre-Game Suite vendor value so Reset Default is reversible.
            val snapshot = context.getSharedPreferences("gs_refresh_rate_snapshot", Context.MODE_PRIVATE)
            if (!snapshot.contains("vendor_key")) {
                snapshot.edit()
                    .putString("vendor_key", key)
                    .putString("vendor_previous", previous ?: "__NULL__")
                    .apply()
            }
        }
        return ApplyResult(matches, actual, matches)
    }

    private fun restoreSetting(context: Context, key: String, previous: String?) {
        if (previous.isNullOrBlank() || previous == "null") {
            run(context, "settings delete secure $key")
        } else {
            val safeValue = previous.trim().takeIf { it.matches(Regex("[0-9.]+")) } ?: return
            run(context, "settings put secure $key $safeValue")
        }
    }

    private fun awaitPhysicalMode(context: Context, target: Int): Float? {
        var actual = currentRefreshRate(context)
        for (attempt in 0 until 10) {
            if (actual != null && abs(actual - target) < 1.1f) break
            try { Thread.sleep(180L) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
            actual = currentRefreshRate(context)
        }
        return actual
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
        val snapshot = context.getSharedPreferences("gs_refresh_rate_snapshot", Context.MODE_PRIVATE)
        val vendorKey = snapshot.getString("vendor_key", null)
        if (vendorKey != null && vendorKey in setOf("user_refresh_rate", "miui_refresh_rate")) {
            val previous = snapshot.getString("vendor_previous", "__NULL__")
            restoreSetting(context, vendorKey, previous?.takeUnless { it == "__NULL__" })
            val restored = readSetting(context, "secure", vendorKey)
            val expected = previous?.takeUnless { it == "__NULL__" }
            val vendorRestored = if (expected == null) restored.isNullOrBlank() || restored == "null"
                else restored == expected
            if (!vendorRestored) return false
            snapshot.edit().clear().apply()
        }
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
            key !in setOf("peak_refresh_rate", "min_refresh_rate", "miui_refresh_rate", "user_refresh_rate")) return null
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
