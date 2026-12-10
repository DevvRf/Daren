package com.gamespace.app

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import org.json.JSONObject

/**
 * One editor draft. Persisted Drag and Stable Aim settings remain different models/stores.
 */
data class TouchProfileSettings(
    val enabled: Boolean = false,
    val strength: Int = 3,
    val size: Int = 120,
    val opacity: Int = 40,
    val delayMs: Int = 0,
    val centerX: Float = 0.72f,
    val centerY: Float = 0.50f,
    val modifiedAtMs: Long = 0L
) {
    fun normalized() = copy(
        strength = strength.coerceIn(0, 100),
        size = size.coerceIn(80, 220),
        opacity = opacity.coerceIn(0, 100),
        delayMs = delayMs.coerceIn(0, 500),
        centerX = centerX.coerceIn(0f, 1f),
        centerY = centerY.coerceIn(0f, 1f)
    )
}

enum class TouchFeatureKind(val title: String, val subtitle: String) {
    DRAG("DRAG SETTINGS", "Vertical response profile"),
    STABLE_AIM("STABLE AIM SETTINGS", "Independent temporal-stability profile")
}

data class DragSettings(
    val enabled: Boolean = false,
    val strength: Int = 3,
    val size: Int = 120,
    val opacity: Int = 40,
    val centerX: Float = 0.72f,
    val centerY: Float = 0.50f,
    val modifiedAtMs: Long = 0L
) {
    fun normalized() = copy(
        strength = strength.coerceIn(0, 100),
        size = size.coerceIn(80, 220),
        opacity = opacity.coerceIn(0, 100),
        centerX = centerX.coerceIn(0f, 1f),
        centerY = centerY.coerceIn(0f, 1f)
    )

    fun toProfile() = TouchProfileSettings(
        enabled = enabled,
        strength = strength,
        size = size,
        opacity = opacity,
        delayMs = 0,
        centerX = centerX,
        centerY = centerY,
        modifiedAtMs = modifiedAtMs
    ).normalized()

    companion object {
        fun fromProfile(profile: TouchProfileSettings) = profile.normalized().let {
            DragSettings(it.enabled, it.strength, it.size, it.opacity, it.centerX, it.centerY, it.modifiedAtMs).normalized()
        }
    }
}

object DragSettingsStore {
    private const val PREFS = "gamesuite_drag"
    private const val MIGRATED = "_migrated_from_gscore_touch"

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { current ->
            if (!current.getBoolean(MIGRATED, false)) {
                val legacy = context.getSharedPreferences("gamesuite_gscore_touch", Context.MODE_PRIVATE)
                current.edit()
                    .putBoolean("enabled", legacy.getBoolean("dragEnabled", false))
                    .putInt("strength", legacy.getInt("dragStrength", 3))
                    .putInt("size", legacy.getInt("dragSize", 120))
                    .putInt("opacity", legacy.getInt("dragOpacity", 40))
                    .putFloat("centerX", legacy.getFloat("dragCenterX", 0.72f))
                    .putFloat("centerY", legacy.getFloat("dragCenterY", 0.50f))
                    .putLong("modifiedAtMs", System.currentTimeMillis())
                    .putBoolean(MIGRATED, true)
                    .apply()
            }
        }

    fun load(context: Context): DragSettings {
        val p = preferences(context)
        return DragSettings(
            enabled = p.getBoolean("enabled", false),
            strength = p.getInt("strength", 3),
            size = p.getInt("size", 120),
            opacity = p.getInt("opacity", 40),
            centerX = p.getFloat("centerX", 0.72f),
            centerY = p.getFloat("centerY", 0.50f),
            modifiedAtMs = p.getLong("modifiedAtMs", 0L)
        ).normalized()
    }

    fun save(context: Context, settings: DragSettings) {
        val s = settings.copy(modifiedAtMs = System.currentTimeMillis()).normalized()
        preferences(context).edit()
            .putBoolean("enabled", s.enabled)
            .putInt("strength", s.strength)
            .putInt("size", s.size)
            .putInt("opacity", s.opacity)
            .putFloat("centerX", s.centerX)
            .putFloat("centerY", s.centerY)
            .putLong("modifiedAtMs", s.modifiedAtMs)
            .apply()
    }
}

data class StableAimSettings(
    val enabled: Boolean = false,
    val strength: Int = 50,
    val size: Int = 120,
    val opacity: Int = 40,
    val delayMs: Int = 100,
    val centerX: Float = 0.72f,
    val centerY: Float = 0.50f,
    val modifiedAtMs: Long = 0L
) {
    fun normalized() = copy(
        strength = strength.coerceIn(0, 100),
        size = size.coerceIn(80, 220),
        opacity = opacity.coerceIn(0, 100),
        delayMs = delayMs.coerceIn(0, 500),
        centerX = centerX.coerceIn(0f, 1f),
        centerY = centerY.coerceIn(0f, 1f)
    )

    fun toProfile() = TouchProfileSettings(
        enabled = enabled,
        strength = strength,
        size = size,
        opacity = opacity,
        delayMs = delayMs,
        centerX = centerX,
        centerY = centerY,
        modifiedAtMs = modifiedAtMs
    ).normalized()

    companion object {
        fun fromProfile(profile: TouchProfileSettings) = profile.normalized().let {
            StableAimSettings(
                it.enabled, it.strength, it.size, it.opacity, it.delayMs,
                it.centerX, it.centerY, it.modifiedAtMs
            ).normalized()
        }
    }
}

object StableAimSettingsStore {
    private const val PREFS = "gamesuite_stable_aim"
    private const val MIGRATED = "_migrated_from_gscore_touch"

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { current ->
            if (!current.getBoolean(MIGRATED, false)) {
                val legacy = context.getSharedPreferences("gamesuite_gscore_touch", Context.MODE_PRIVATE)
                current.edit()
                    .putBoolean("enabled", legacy.getBoolean("stableAimEnabled", false))
                    .putInt("strength", legacy.getInt("stableAimStrength", 50))
                    .putInt("size", legacy.getInt("stableAimSize", 120))
                    .putInt("opacity", legacy.getInt("stableAimOpacity", 40))
                    .putInt("delayMs", legacy.getInt("stableAimDelayMs", 100))
                    .putFloat("centerX", legacy.getFloat("stableAimCenterX", 0.72f))
                    .putFloat("centerY", legacy.getFloat("stableAimCenterY", 0.50f))
                    .putLong("modifiedAtMs", System.currentTimeMillis())
                    .putBoolean(MIGRATED, true)
                    .apply()
            }
        }

    fun load(context: Context): StableAimSettings {
        val p = preferences(context)
        return StableAimSettings(
            enabled = p.getBoolean("enabled", false),
            strength = p.getInt("strength", 50),
            size = p.getInt("size", 120),
            opacity = p.getInt("opacity", 40),
            delayMs = p.getInt("delayMs", 100),
            centerX = p.getFloat("centerX", 0.72f),
            centerY = p.getFloat("centerY", 0.50f),
            modifiedAtMs = p.getLong("modifiedAtMs", 0L)
        ).normalized()
    }

    fun save(context: Context, settings: StableAimSettings) {
        val s = settings.copy(modifiedAtMs = System.currentTimeMillis()).normalized()
        preferences(context).edit()
            .putBoolean("enabled", s.enabled)
            .putInt("strength", s.strength)
            .putInt("size", s.size)
            .putInt("opacity", s.opacity)
            .putInt("delayMs", s.delayMs)
            .putFloat("centerX", s.centerX)
            .putFloat("centerY", s.centerY)
            .putLong("modifiedAtMs", s.modifiedAtMs)
            .apply()
    }
}

/**
 * This is the only shared touch object: the serialization boundary passed to GS-Core.
 * UI state and persistent profile ownership remain separate in their own classes/stores.
 */
data class TouchRuntimeSettings(
    val sensitivity: SensitivitySettings,
    val drag: DragSettings,
    val stableAim: StableAimSettings,
    /** Current full-display geometry, kept separate from persisted Sensitivity/Focus geometry. */
    val profileScreenW: Int = sensitivity.screenW,
    val profileScreenH: Int = sensitivity.screenH,
    val profileRotation: Int = sensitivity.rotation
) {
    val engineRequired: Boolean
        get() = sensitivity.enabled || drag.enabled || stableAim.enabled

    fun normalized() = copy(
        sensitivity = sensitivity.normalized(),
        drag = drag.normalized(),
        stableAim = stableAim.normalized(),
        profileScreenW = profileScreenW.coerceIn(1, 20000),
        profileScreenH = profileScreenH.coerceIn(1, 20000),
        profileRotation = profileRotation.coerceIn(0, 3)
    )

    fun toJson(): JSONObject {
        val s = sensitivity.normalized()
        val d = drag.normalized()
        val a = stableAim.normalized()
        return JSONObject().apply {
            put("version", 3)
            put("enabled", s.enabled)
            put("engineRequired", s.enabled || d.enabled || a.enabled)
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

            // Zayon maps profile zones against real display dimensions and current rotation.
            // Keep these separate so the legacy Sensitivity Focus geometry is not reinterpreted.
            put("profileScreenW", profileScreenW)
            put("profileScreenH", profileScreenH)
            put("profileRotation", profileRotation)

            put("dragOn", d.enabled)
            put("dragStrength", d.strength)
            put("dragSize", d.size)
            put("dragDelayMs", 0)
            put("dragX", d.centerX.toDouble())
            put("dragY", d.centerY.toDouble())
            put("dragModifiedAt", d.modifiedAtMs)

            put("stableOn", a.enabled)
            put("stableStrength", a.strength)
            put("stableSize", a.size)
            put("stableDelayMs", a.delayMs)
            put("stableX", a.centerX.toDouble())
            put("stableY", a.centerY.toDouble())
            put("stableModifiedAt", a.modifiedAtMs)
        }
    }

    companion object {
        fun load(context: Context): TouchRuntimeSettings {
            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            @Suppress("DEPRECATION")
            val display = windowManager.defaultDisplay
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            display.getRealMetrics(metrics)

            return TouchRuntimeSettings(
                sensitivity = SensitivitySettingsStore.load(context),
                drag = DragSettingsStore.load(context),
                stableAim = StableAimSettingsStore.load(context),
                profileScreenW = metrics.widthPixels.coerceAtLeast(1),
                profileScreenH = metrics.heightPixels.coerceAtLeast(1),
                profileRotation = display.rotation.coerceIn(0, 3)
            ).normalized()
        }
    }
}
