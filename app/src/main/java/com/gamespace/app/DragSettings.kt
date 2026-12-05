package com.gamespace.app

import android.content.Context

/** Persistent configuration for the single in-game Drag indicator. */
data class DragSettings(
    val dragSpeedPercent: Int = 35,
    val bubbleSizeDp: Int = 93,
    val opacityPercent: Int = 47,
    val centerXFraction: Float = 0.84f,
    val centerYFraction: Float = 0.78f,
    val enabled: Boolean = false
)

object DragSettingsStore {
    private const val PREFS_NAME = "gamesuite_drag"

    fun load(context: Context): DragSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return DragSettings(
            dragSpeedPercent = prefs.getInt("drag_speed_percent", 35).coerceIn(5, 100),
            bubbleSizeDp = prefs.getInt("bubble_size_dp", 93).coerceIn(48, 180),
            opacityPercent = prefs.getInt("opacity_percent", 47).coerceIn(0, 100),
            centerXFraction = prefs.getFloat("center_x_fraction", 0.84f).coerceIn(0.02f, 0.98f),
            centerYFraction = prefs.getFloat("center_y_fraction", 0.78f).coerceIn(0.02f, 0.98f),
            enabled = prefs.getBoolean("enabled", false)
        )
    }

    fun save(context: Context, settings: DragSettings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt("drag_speed_percent", settings.dragSpeedPercent.coerceIn(5, 100))
            .putInt("bubble_size_dp", settings.bubbleSizeDp.coerceIn(48, 180))
            .putInt("opacity_percent", settings.opacityPercent.coerceIn(0, 100))
            .putFloat("center_x_fraction", settings.centerXFraction.coerceIn(0.02f, 0.98f))
            .putFloat("center_y_fraction", settings.centerYFraction.coerceIn(0.02f, 0.98f))
            .putBoolean("enabled", settings.enabled)
            .apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        save(context, load(context).copy(enabled = enabled))
    }
}
