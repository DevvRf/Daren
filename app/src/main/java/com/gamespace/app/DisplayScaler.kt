package com.gamespace.app

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager

object DisplayScaler {

    private var nativeWidth: Int = 0
    private var nativeHeight: Int = 0
    private const val PREFS = "display_scaler_state"
    private const val KEY_ACTIVE_PERCENT = "active_percent"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastAppliedPercent(context: Context): Int = prefs(context).getInt(KEY_ACTIVE_PERCENT, 100)

    private fun recordApplied(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_ACTIVE_PERCENT, percent).apply()
    }

    // Ukuran asli layar (orientasi natural/portrait), dibaca dari "Physical size" milik `wm size`.
    private fun readNativeSizeIfNeeded(context: Context) {
        if (nativeWidth > 0 && nativeHeight > 0) return

        val out = PrivilegedExec.run("wm size")
        val match = out?.let { Regex("Physical size:\\s*(\\d+)x(\\d+)").find(it) }
        if (match != null) {
            nativeWidth = match.groupValues[1].toInt()
            nativeHeight = match.groupValues[2].toInt()
            return
        }

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        nativeWidth = minOf(metrics.widthPixels, metrics.heightPixels)
        nativeHeight = maxOf(metrics.widthPixels, metrics.heightPixels)
    }

    fun apply(context: Context, percent: Int): Boolean {
        val clamped = percent.coerceIn(50, 100)
        if (clamped >= 100) return reset(context)

        readNativeSizeIfNeeded(context)
        if (nativeWidth == 0 || nativeHeight == 0) return false

        val targetW = (nativeWidth * clamped / 100).let { it - (it % 2) }
        val targetH = (nativeHeight * clamped / 100).let { it - (it % 2) }

        val ok = PrivilegedExec.run("wm size ${targetW}x${targetH}") != null
        if (ok) recordApplied(context, clamped)
        return ok
    }

    fun reset(context: Context): Boolean {
        val ok = PrivilegedExec.run("wm size reset") != null
        if (ok) recordApplied(context, 100)
        return ok
    }

    fun verifyResetAfterBoot(context: Context) {
        if (lastAppliedPercent(context) != 100) {
            reset(context)
        }
    }
}
