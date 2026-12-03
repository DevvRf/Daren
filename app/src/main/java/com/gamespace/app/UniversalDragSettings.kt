package com.gamespace.app

import android.content.Context

/** Persistent configuration for the single cross-app Universal Drag bubble. */
data class UniversalDragSettings(
    val dragPercent: Int = 5,
    val circleSizeDp: Int = 95,
    val opacityPercent: Int = 100,
    val centerXFraction: Float = 0.84f,
    val centerYFraction: Float = 0.78f,
    val enabled: Boolean = false
)

object UniversalDragSettingsStore {
    private const val PREFS_NAME = "gamesuite_universal_drag"

    fun load(context: Context): UniversalDragSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return UniversalDragSettings(
            dragPercent = prefs.getInt("drag_percent", 5).coerceIn(5, 100),
            circleSizeDp = prefs.getInt("circle_size_dp", 95).coerceIn(48, 180),
            opacityPercent = prefs.getInt("opacity_percent", 100).coerceIn(0, 100),
            centerXFraction = prefs.getFloat("center_x_fraction", 0.84f).coerceIn(0.02f, 0.98f),
            centerYFraction = prefs.getFloat("center_y_fraction", 0.78f).coerceIn(0.02f, 0.98f),
            enabled = prefs.getBoolean("enabled", false)
        )
    }

    fun save(context: Context, settings: UniversalDragSettings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt("drag_percent", settings.dragPercent.coerceIn(5, 100))
            .putInt("circle_size_dp", settings.circleSizeDp.coerceIn(48, 180))
            .putInt("opacity_percent", settings.opacityPercent.coerceIn(0, 100))
            .putFloat("center_x_fraction", settings.centerXFraction.coerceIn(0.02f, 0.98f))
            .putFloat("center_y_fraction", settings.centerYFraction.coerceIn(0.02f, 0.98f))
            .putBoolean("enabled", settings.enabled)
            .apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val current = load(context)
        save(context, current.copy(enabled = enabled))
    }
}
