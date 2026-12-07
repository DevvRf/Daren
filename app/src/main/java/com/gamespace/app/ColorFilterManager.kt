package com.gamespace.app

import android.content.Context
import android.provider.Settings
import android.util.Log
import java.util.Locale

/**
 * Applies a system-wide color grading preset.
 *
 * Android has a built-in, public mechanism for this: the display
 * color-correction matrix used by the Accessibility "color correction"
 * feature (Settings.Secure ACCESSIBILITY_DISPLAY_DALTONIZER /
 * ACCESSIBILITY_DISPLAY_COLOR_MATRIX on devices that expose it, surfaced
 * through android.provider.Settings.Secure). Writing it requires
 * WRITE_SECURE_SETTINGS, which a normal app can't self-grant — the user
 * grants it once via adb, or we write it through `su` on a rooted device.
 *
 * This changes the whole screen's color grading (including games running
 * underneath the overlay), not just our own UI.
 */
object ColorFilterManager {
    private const val LEGACY_PREFS = "gamesuite_thermal_filter"
    private const val LEGACY_ENABLED = "enabled"
    private const val LEGACY_ORIGINAL = "original_matrix"
    private const val LEGACY_UNSET = "__GS_UNSET__"
    private const val DISPLAY_MATRIX_KEY = "accessibility_display_color_matrix"
    private const val LEGACY_TAG = "GameSuiteLegacyDisplayMatrix"
    private val LEGACY_THERMAL_MATRIX = floatArrayOf(
        0.3189f, 0.2976f, -0.3189f, 0f,
        1.0728f, 1.0013f, -1.0728f, 0f,
        0.1083f, 0.1011f, -0.1083f, 0f,
        0f, -0.30f, 0.75f, 1f
    ).joinToString(",") { String.format(Locale.US, "%.4f", it) }

    // 4x4 column-major color matrices, as Android's DISPLAY_COLOR_MATRIX expects.
    private val PRESETS: Map<String, FloatArray> = mapOf(
        "off" to identity(),
        "vivid" to floatArrayOf(
            1.25f, 0f, 0f, 0f,
            0f, 1.2f, 0f, 0f,
            0f, 0f, 1.25f, 0f,
            0f, 0f, 0f, 1f
        ),
        "ocean" to floatArrayOf(
            0.9f, 0f, 0f, 0f,
            0f, 1.05f, 0f, 0f,
            0f, 0f, 1.35f, 0f,
            0f, 0f, 0f, 1f
        ),
        "warm" to floatArrayOf(
            1.15f, 0f, 0f, 0f,
            0f, 1.0f, 0f, 0f,
            0f, 0f, 0.85f, 0f,
            0f, 0f, 0f, 1f
        ),
        "grayscale" to floatArrayOf(
            0.33f, 0.33f, 0.33f, 0f,
            0.59f, 0.59f, 0.59f, 0f,
            0.11f, 0.11f, 0.11f, 0f,
            0f, 0f, 0f, 1f
        )
    )

    /**
     * One-shot cleanup for installs that had the retired Thermal Filter active.
     * This is not a feature path: it only restores the exact backed-up matrix when
     * the old filter matrix is still present. If another owner changed the display
     * matrix, that newer value is preserved and only the obsolete backup is cleared.
     */
    @Synchronized
    fun restoreLegacyThermalMatrixIfNeeded(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(LEGACY_ENABLED, false)) {
            if (prefs.all.isNotEmpty()) prefs.edit().clear().commit()
            return true
        }

        val current = readDisplayMatrix(context) ?: return false
        if (!sameMatrix(current, LEGACY_THERMAL_MATRIX)) {
            // A later user/system filter owns the current value. Never overwrite it.
            prefs.edit().clear().commit()
            Log.i(LEGACY_TAG, "Legacy matrix was replaced externally; preserving current display setting")
            return true
        }

        val saved = prefs.getString(LEGACY_ORIGINAL, null) ?: return false
        val restoreValue = if (saved == LEGACY_UNSET) null else saved
        if (restoreValue != null && !isValidMatrix(restoreValue)) {
            Log.w(LEGACY_TAG, "Legacy matrix backup is invalid; keeping it for recovery instead of overwriting display settings")
            return false
        }
        if (!writeDisplayMatrix(context, restoreValue)) return false
        val after = readDisplayMatrix(context) ?: return false
        val restored = if (restoreValue == null) after == "null" else sameMatrix(after, restoreValue)
        if (!restored) return false

        prefs.edit().clear().commit()
        Log.i(LEGACY_TAG, "Restored the display matrix saved before the retired feature")
        return true
    }

    private fun readDisplayMatrix(context: Context): String? {
        val direct = try {
            Settings.Secure.getString(context.contentResolver, DISPLAY_MATRIX_KEY)
        } catch (_: SecurityException) {
            null
        }
        if (!direct.isNullOrBlank()) return direct
        val output = PrivilegedExec.run("settings get secure $DISPLAY_MATRIX_KEY") ?: return null
        if (output.startsWith("ERROR:", ignoreCase = true)) return null
        return output.trim().ifBlank { "null" }
    }

    private fun writeDisplayMatrix(context: Context, value: String?): Boolean {
        val direct = try {
            Settings.Secure.putString(context.contentResolver, DISPLAY_MATRIX_KEY, value)
        } catch (_: SecurityException) {
            false
        }
        if (direct) return true
        val command = if (value == null) {
            "settings delete secure $DISPLAY_MATRIX_KEY"
        } else {
            if (!isValidMatrix(value)) return false
            "settings put secure $DISPLAY_MATRIX_KEY '$value'"
        }
        val output = PrivilegedExec.run(command) ?: return false
        return !output.startsWith("ERROR:", ignoreCase = true)
    }

    private fun isValidMatrix(value: String): Boolean {
        val values = value.split(',')
        return values.size == 16 && values.all {
            val number = it.trim().toFloatOrNull()
            number != null && number.isFinite() && number in -4f..4f
        }
    }

    private fun sameMatrix(first: String, second: String): Boolean {
        if (first == "null" || second == "null") return first == second
        val a = first.split(',').mapNotNull { it.trim().toFloatOrNull() }
        val b = second.split(',').mapNotNull { it.trim().toFloatOrNull() }
        return a.size == 16 && b.size == 16 && a.indices.all { kotlin.math.abs(a[it] - b[it]) < 0.002f }
    }

    fun presetNames(): List<String> = PRESETS.keys.toList()

    private fun identity() = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    /**
     * Returns true if it applied the preset successfully, false if neither
     * direct settings access nor root worked.
     */
    fun apply(context: Context, presetName: String): Boolean {
        val matrix = PRESETS[presetName] ?: return false
        restoreLegacyThermalMatrixIfNeeded(context.applicationContext)
        val matrixString = matrix.joinToString(",")

        // Preferred path: the app already has WRITE_SECURE_SETTINGS
        // (granted ahead of time via `adb shell pm grant`).
        val direct = try {
            Settings.Secure.putString(
                context.contentResolver,
                "accessibility_display_color_matrix",
                matrixString
            )
        } catch (e: SecurityException) {
            false
        }
        if (direct) return true

        // Fallback: write it via Shizuku (preferred, no root needed) or root.
        return PrivilegedExec.writeSecureSetting("accessibility_display_color_matrix", matrixString)
    }

    fun clear(context: Context): Boolean = apply(context, "off")
}
