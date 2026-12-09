package com.gamespace.app

import android.content.Context
import org.json.JSONObject

/** User-owned touch-delta scaling settings. Values are clamped before persistence/export. */
data class SensitivitySettings(
    val enabled: Boolean = false,
    val sx: Float = 1f,
    val sy: Float = 1f,
    val acceleration: Boolean = false,
    /** Touch smoothing 0..100 (%). 0 = off. Low-pass on the scaled finger position, applied only inside the active sensitivity area. */
    val smoothing: Int = 0,
    val mode: String = "all",
    val focusCx: Int = 540,
    val focusCy: Int = 1200,
    val focusRadius: Int = 300,
    val focusOpacity: Float = 0.72f,
    val screenW: Int = 1080,
    val screenH: Int = 2400,
    val rotation: Int = 0
) {
    fun normalized() = copy(
        sx = sx.coerceIn(0.5f, 5f), sy = sy.coerceIn(0.5f, 5f),
        smoothing = smoothing.coerceIn(0, 100),
        mode = mode.takeIf { it in setOf("left", "right", "all", "focus") } ?: "all",
        focusCx = focusCx.coerceAtLeast(0), focusCy = focusCy.coerceAtLeast(0),
        focusRadius = focusRadius.coerceIn(20, 10000),
        focusOpacity = focusOpacity.coerceIn(0.10f, 1.00f),
        screenW = screenW.coerceIn(1, 20000), screenH = screenH.coerceIn(1, 20000), rotation = rotation.coerceIn(0, 3)
    )

    fun toJson(): JSONObject = normalized().let { s -> JSONObject().apply {
        put("version", 1); put("enabled", s.enabled); put("engineRequired", s.enabled); put("sx", s.sx.toDouble()); put("sy", s.sy.toDouble())
        put("accel", s.acceleration); put("smoothing", s.smoothing); put("accelGain", 1.0); put("accelVMax", 3.0); put("mode", s.mode)
        put("focus", JSONObject().put("cx", s.focusCx).put("cy", s.focusCy).put("r", s.focusRadius))
        put("screenW", s.screenW); put("screenH", s.screenH); put("rotation", s.rotation)
    } }
}

object SensitivitySettingsStore {
    private const val PREFS = "gamesuite_sensitivity"
    fun load(context: Context): SensitivitySettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return SensitivitySettings(
            enabled = p.getBoolean("enabled", false), sx = p.getFloat("sx", 1f), sy = p.getFloat("sy", 1f),
            acceleration = p.getBoolean("acceleration", false), smoothing = p.getInt("smoothing", 0), mode = p.getString("mode", "all") ?: "all",
            focusCx = p.getInt("focusCx", 540), focusCy = p.getInt("focusCy", 1200),
            focusRadius = p.getInt("focusRadius", 300), focusOpacity = p.getFloat("focusOpacity", 0.72f), screenW = p.getInt("screenW", 1080), screenH = p.getInt("screenH", 2400), rotation = p.getInt("rotation", 0)
        ).normalized()
    }
    fun save(context: Context, settings: SensitivitySettings) {
        val s = settings.normalized()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", s.enabled).putFloat("sx", s.sx).putFloat("sy", s.sy)
            .putBoolean("acceleration", s.acceleration).putInt("smoothing", s.smoothing).putString("mode", s.mode)
            .putInt("focusCx", s.focusCx).putInt("focusCy", s.focusCy).putInt("focusRadius", s.focusRadius).putFloat("focusOpacity", s.focusOpacity)
            .putInt("screenW", s.screenW).putInt("screenH", s.screenH).putInt("rotation", s.rotation).apply()
    }
}
