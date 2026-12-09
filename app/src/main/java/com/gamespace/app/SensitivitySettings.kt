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
    val rotation: Int = 0,
    val dragEnabled: Boolean = false,
    val dragStrength: Int = 3,
    val dragSize: Int = 120,
    val dragOpacity: Int = 40,
    val dragDelayMs: Int = 0,
    val dragCenterX: Float = 0.72f,
    val dragCenterY: Float = 0.50f,
    val stableAimEnabled: Boolean = false,
    val stableAimStrength: Int = 50,
    val stableAimSize: Int = 120,
    val stableAimOpacity: Int = 40,
    val stableAimDelayMs: Int = 100,
    val stableAimCenterX: Float = 0.72f,
    val stableAimCenterY: Float = 0.50f,
    val screenDensity: Float = 1f
) {
    val engineRequired: Boolean
        get() = enabled || dragEnabled || stableAimEnabled
    fun normalized() = copy(
        sx = sx.coerceIn(0.5f, 5f), sy = sy.coerceIn(0.5f, 5f),
        smoothing = smoothing.coerceIn(0, 100),
        mode = mode.takeIf { it in setOf("left", "right", "all", "focus") } ?: "all",
        focusCx = focusCx.coerceAtLeast(0), focusCy = focusCy.coerceAtLeast(0),
        focusRadius = focusRadius.coerceIn(20, 10000),
        focusOpacity = focusOpacity.coerceIn(0.10f, 1.00f),
        screenW = screenW.coerceIn(1, 20000), screenH = screenH.coerceIn(1, 20000), rotation = rotation.coerceIn(0, 3),
        dragStrength = dragStrength.coerceIn(0, 100), dragSize = dragSize.coerceIn(40, 360),
        dragOpacity = dragOpacity.coerceIn(0, 100), dragDelayMs = dragDelayMs.coerceIn(0, 1500),
        dragCenterX = dragCenterX.coerceIn(0f, 1f), dragCenterY = dragCenterY.coerceIn(0f, 1f),
        stableAimStrength = stableAimStrength.coerceIn(0, 100), stableAimSize = stableAimSize.coerceIn(40, 360),
        stableAimOpacity = stableAimOpacity.coerceIn(0, 100), stableAimDelayMs = stableAimDelayMs.coerceIn(0, 1500),
        stableAimCenterX = stableAimCenterX.coerceIn(0f, 1f), stableAimCenterY = stableAimCenterY.coerceIn(0f, 1f),
        screenDensity = screenDensity.coerceIn(0.5f, 5f)
    )

    fun toJson(): JSONObject = normalized().let { s -> JSONObject().apply {
        put("version", 2); put("enabled", s.enabled); put("engineRequired", s.engineRequired); put("sx", s.sx.toDouble()); put("sy", s.sy.toDouble())
        put("accel", s.acceleration); put("smoothing", s.smoothing); put("accelGain", 1.0); put("accelVMax", 3.0); put("mode", s.mode)
        put("focus", JSONObject().put("cx", s.focusCx).put("cy", s.focusCy).put("r", s.focusRadius))
        put("screenW", s.screenW); put("screenH", s.screenH); put("rotation", s.rotation); put("density", s.screenDensity.toDouble())
        put("dragOn", s.dragEnabled); put("dragStrength", s.dragStrength); put("dragSize", s.dragSize); put("dragOpacity", s.dragOpacity)
        put("dragDelayMs", s.dragDelayMs); put("dragX", s.dragCenterX.toDouble()); put("dragY", s.dragCenterY.toDouble())
        put("stableOn", s.stableAimEnabled); put("stableStrength", s.stableAimStrength); put("stableSize", s.stableAimSize)
        put("stableOpacity", s.stableAimOpacity); put("stableDelayMs", s.stableAimDelayMs)
        put("stableX", s.stableAimCenterX.toDouble()); put("stableY", s.stableAimCenterY.toDouble())
    } }
}

object SensitivitySettingsStore {
    private const val PREFS = "gamesuite_gscore_touch"
    private const val LEGACY_PREFS = "gamesuite_sensitivity"
    private const val MIGRATED = "_legacy_sensitivity_migrated"

    private fun preferences(context: Context): android.content.SharedPreferences {
        val current = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!current.getBoolean(MIGRATED, false)) {
            val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
            current.edit()
                .putBoolean("enabled", legacy.getBoolean("enabled", false))
                .putFloat("sx", legacy.getFloat("sx", 1f))
                .putFloat("sy", legacy.getFloat("sy", 1f))
                .putBoolean("acceleration", legacy.getBoolean("acceleration", false))
                .putInt("smoothing", legacy.getInt("smoothing", 0))
                .putString("mode", legacy.getString("mode", "all") ?: "all")
                .putInt("focusCx", legacy.getInt("focusCx", 540))
                .putInt("focusCy", legacy.getInt("focusCy", 1200))
                .putInt("focusRadius", legacy.getInt("focusRadius", 300))
                .putFloat("focusOpacity", legacy.getFloat("focusOpacity", 0.72f))
                .putInt("screenW", legacy.getInt("screenW", 1080))
                .putInt("screenH", legacy.getInt("screenH", 2400))
                .putInt("rotation", legacy.getInt("rotation", 0))
                .putBoolean(MIGRATED, true).apply()
        }
        return current
    }

    fun load(context: Context): SensitivitySettings {
        val p = preferences(context)
        return SensitivitySettings(
            enabled = p.getBoolean("enabled", false), sx = p.getFloat("sx", 1f), sy = p.getFloat("sy", 1f),
            acceleration = p.getBoolean("acceleration", false), smoothing = p.getInt("smoothing", 0),
            mode = p.getString("mode", "all") ?: "all",
            focusCx = p.getInt("focusCx", 540), focusCy = p.getInt("focusCy", 1200),
            focusRadius = p.getInt("focusRadius", 300), focusOpacity = p.getFloat("focusOpacity", 0.72f),
            screenW = p.getInt("screenW", 1080), screenH = p.getInt("screenH", 2400),
            rotation = p.getInt("rotation", 0),
            dragEnabled = p.getBoolean("dragEnabled", false), dragStrength = p.getInt("dragStrength", 3),
            dragSize = p.getInt("dragSize", 120), dragOpacity = p.getInt("dragOpacity", 40),
            dragDelayMs = p.getInt("dragDelayMs", 0), dragCenterX = p.getFloat("dragCenterX", 0.72f),
            dragCenterY = p.getFloat("dragCenterY", 0.50f),
            stableAimEnabled = p.getBoolean("stableAimEnabled", false),
            stableAimStrength = p.getInt("stableAimStrength", 50), stableAimSize = p.getInt("stableAimSize", 120),
            stableAimOpacity = p.getInt("stableAimOpacity", 40), stableAimDelayMs = p.getInt("stableAimDelayMs", 100),
            stableAimCenterX = p.getFloat("stableAimCenterX", 0.72f), stableAimCenterY = p.getFloat("stableAimCenterY", 0.50f),
            screenDensity = context.resources.displayMetrics.density
        ).normalized()
    }

    fun save(context: Context, settings: SensitivitySettings) {
        val s = settings.normalized()
        preferences(context).edit()
            .putBoolean("enabled", s.enabled).putFloat("sx", s.sx).putFloat("sy", s.sy)
            .putBoolean("acceleration", s.acceleration).putInt("smoothing", s.smoothing).putString("mode", s.mode)
            .putInt("focusCx", s.focusCx).putInt("focusCy", s.focusCy).putInt("focusRadius", s.focusRadius)
            .putFloat("focusOpacity", s.focusOpacity).putInt("screenW", s.screenW).putInt("screenH", s.screenH).putInt("rotation", s.rotation)
            .putBoolean("dragEnabled", s.dragEnabled).putInt("dragStrength", s.dragStrength).putInt("dragSize", s.dragSize)
            .putInt("dragOpacity", s.dragOpacity).putInt("dragDelayMs", s.dragDelayMs)
            .putFloat("dragCenterX", s.dragCenterX).putFloat("dragCenterY", s.dragCenterY)
            .putBoolean("stableAimEnabled", s.stableAimEnabled).putInt("stableAimStrength", s.stableAimStrength)
            .putInt("stableAimSize", s.stableAimSize).putInt("stableAimOpacity", s.stableAimOpacity)
            .putInt("stableAimDelayMs", s.stableAimDelayMs).putFloat("stableAimCenterX", s.stableAimCenterX)
            .putFloat("stableAimCenterY", s.stableAimCenterY).apply()
    }
}
