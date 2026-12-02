package com.gamespace.app

import android.content.Context
import android.view.WindowManager
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Refresh rate ≠ game FPS. This only reports/sets the DISPLAY's refresh
 * rate — the game can still render below that rate. A normal app can only
 * request a preferred mode for ITS OWN window (no privilege needed, but
 * has zero effect on another app like a game); forcing the rate
 * system-wide (so it actually affects the game you're about to open)
 * needs Settings.System `peak_refresh_rate`/`min_refresh_rate`, which
 * needs Shizuku or root like the other system-wide controls here.
 */
object DisplayController {

    /** Real Hz values this specific display actually reports supporting. */
    fun supportedRefreshRates(context: Context): List<Float> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val display = wm.defaultDisplay
        @Suppress("DEPRECATION")
        // Show real, user-recognizable integer refresh modes (e.g. 60 / 90 / 120 Hz).
        return display.supportedModes.map { it.refreshRate.roundToInt() }
            .distinct().sorted().map { it.toFloat() }
    }

    @Suppress("DEPRECATION")
    fun currentRefreshRate(context: Context): Float {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return wm.defaultDisplay.refreshRate
    }

    /** System-wide — affects every app, including the next game you open. Needs Shizuku/root. */
    fun setSystemWideRefreshRate(hz: Float): Boolean {
        if (!hz.isFinite() || hz !in 30f..240f) return false
        val value = String.format(Locale.US, "%.2f", hz)
        // The marker is emitted only when BOTH settings writes succeed.
        val output = PrivilegedExec.run(
            "settings put system peak_refresh_rate $value && " +
                "settings put system min_refresh_rate $value && " +
                "echo GAMESUITE_REFRESH_RATE_APPLIED:$value"
        )
        return output?.contains("GAMESUITE_REFRESH_RATE_APPLIED:$value") == true
    }

    fun resetSystemWideRefreshRate(): Boolean {
        val output = PrivilegedExec.run(
            "settings delete system peak_refresh_rate && " +
                "settings delete system min_refresh_rate && " +
                "echo GAMESUITE_REFRESH_RATE_RESET"
        )
        return output?.contains("GAMESUITE_REFRESH_RATE_RESET") == true
    }
}
