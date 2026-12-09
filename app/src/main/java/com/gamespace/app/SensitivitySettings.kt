package com.gamespace.app

import android.content.Context

/** Sensitivity-only settings. Drag and Stable Aim have their own models and stores. */
data class SensitivitySettings(
    val enabled: Boolean = false,
    val sx: Float = 1f,
    val sy: Float = 1f,
    val acceleration: Boolean = false,
    val smoothing: Int = 0,
    val mode: String = "all",
    val focusCx: Int = 540,
    val focusCy: Int = 1200,
    val focusRadius: Int = 300,
    val focusOpacity: Float = 0.72f,
    val screenW: Int = 1080,
    val screenH: Int = 2400,
    val rotation: Int = 0,
    val screenDensity: Float = 1f
) {
    val engineRequired: Boolean get() = enabled

    fun normalized() = copy(
        sx = sx.coerceIn(0.5f, 5f),
        sy = sy.coerceIn(0.5f, 5f),
        smoothing = smoothing.coerceIn(0, 100),
        mode = mode.takeIf { it in setOf("left", "right", "all", "focus") } ?: "all",
        focusCx = focusCx.coerceAtLeast(0),
        focusCy = focusCy.coerceAtLeast(0),
        focusRadius = focusRadius.coerceIn(20, 10000),
        focusOpacity = focusOpacity.coerceIn(0.10f, 1.00f),
        screenW = screenW.coerceIn(1, 20000),
        screenH = screenH.coerceIn(1, 20000),
        rotation = rotation.coerceIn(0, 3),
        screenDensity = screenDensity.coerceIn(0.5f, 5f)
    )
}

object SensitivitySettingsStore {
    private const val PREFS = "gamesuite_sensitivity_v2"
    private const val MIGRATED = "_migrated_from_gscore_touch"

    private fun preferences(context: Context): android.content.SharedPreferences {
        val current = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!current.getBoolean(MIGRATED, false)) {
            // Copy only Sensitivity keys from the previous combined store.
            // Drag and Stable Aim migrate independently into their own stores.
            val previous = context.getSharedPreferences("gamesuite_gscore_touch", Context.MODE_PRIVATE)
            val older = context.getSharedPreferences("gamesuite_sensitivity", Context.MODE_PRIVATE)
            fun intValue(key: String, fallback: Int) =
                if (previous.contains(key)) previous.getInt(key, fallback) else older.getInt(key, fallback)
            fun floatValue(key: String, fallback: Float) =
                if (previous.contains(key)) previous.getFloat(key, fallback) else older.getFloat(key, fallback)
            fun boolValue(key: String, fallback: Boolean) =
                if (previous.contains(key)) previous.getBoolean(key, fallback) else older.getBoolean(key, fallback)
            val mode = if (previous.contains("mode")) previous.getString("mode", "all")
                else older.getString("mode", "all")
            current.edit()
                .putBoolean("enabled", boolValue("enabled", false))
                .putFloat("sx", floatValue("sx", 1f))
                .putFloat("sy", floatValue("sy", 1f))
                .putBoolean("acceleration", boolValue("acceleration", false))
                .putInt("smoothing", intValue("smoothing", 0))
                .putString("mode", mode ?: "all")
                .putInt("focusCx", intValue("focusCx", 540))
                .putInt("focusCy", intValue("focusCy", 1200))
                .putInt("focusRadius", intValue("focusRadius", 300))
                .putFloat("focusOpacity", floatValue("focusOpacity", 0.72f))
                .putInt("screenW", intValue("screenW", 1080))
                .putInt("screenH", intValue("screenH", 2400))
                .putInt("rotation", intValue("rotation", 0))
                .putBoolean(MIGRATED, true)
                .apply()
        }
        return current
    }

    fun load(context: Context): SensitivitySettings {
        val p = preferences(context)
        return SensitivitySettings(
            enabled = p.getBoolean("enabled", false),
            sx = p.getFloat("sx", 1f),
            sy = p.getFloat("sy", 1f),
            acceleration = p.getBoolean("acceleration", false),
            smoothing = p.getInt("smoothing", 0),
            mode = p.getString("mode", "all") ?: "all",
            focusCx = p.getInt("focusCx", 540),
            focusCy = p.getInt("focusCy", 1200),
            focusRadius = p.getInt("focusRadius", 300),
            focusOpacity = p.getFloat("focusOpacity", 0.72f),
            screenW = p.getInt("screenW", 1080),
            screenH = p.getInt("screenH", 2400),
            rotation = p.getInt("rotation", 0),
            screenDensity = context.resources.displayMetrics.density
        ).normalized()
    }

    fun save(context: Context, settings: SensitivitySettings) {
        val s = settings.normalized()
        preferences(context).edit()
            .putBoolean("enabled", s.enabled)
            .putFloat("sx", s.sx)
            .putFloat("sy", s.sy)
            .putBoolean("acceleration", s.acceleration)
            .putInt("smoothing", s.smoothing)
            .putString("mode", s.mode)
            .putInt("focusCx", s.focusCx)
            .putInt("focusCy", s.focusCy)
            .putInt("focusRadius", s.focusRadius)
            .putFloat("focusOpacity", s.focusOpacity)
            .putInt("screenW", s.screenW)
            .putInt("screenH", s.screenH)
            .putInt("rotation", s.rotation)
            .apply()
    }
}
