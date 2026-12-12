package com.gamespace.app

import android.content.Context
import org.json.JSONObject

/** Configuration passed to the standalone Sensitivity input engine. */
data class TouchRuntimeSettings(
    val sensitivity: SensitivitySettings
) {
    val engineRequired: Boolean
        get() = sensitivity.enabled

    fun normalized() = copy(sensitivity = sensitivity.normalized())

    fun toJson(): JSONObject {
        val s = sensitivity.normalized()
        return JSONObject().apply {
            put("version", 2)
            put("enabled", s.enabled)
            put("engineRequired", s.enabled)
            put("sx", s.sx.toDouble())
            put("sy", s.sy.toDouble())
            put("accel", s.acceleration)
            put("smoothing", s.smoothing)
            put("accelGain", 1.0)
            put("accelVMax", 3.0)
            put("mode", s.mode)
            put("focus", JSONObject().put("cx", s.focusCx).put("cy", s.focusCy).put("r", s.focusRadius))
            put("screenW", s.screenW)
            put("screenH", s.screenH)
            put("rotation", s.rotation)
            put("density", s.screenDensity.toDouble())
        }
    }

    companion object {
        fun load(context: Context): TouchRuntimeSettings =
            TouchRuntimeSettings(SensitivitySettingsStore.load(context)).normalized()
    }
}
