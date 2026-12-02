package com.gamespace.app

import android.content.Context

/** Persistent, app-wide Monitor HUD selection configured from Advanced Tools. */
object MonitorSettingsStore {
    private const val PREFS = "gamesuite_monitor_settings"

    fun load(context: Context): MonitorMetrics {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return MonitorMetrics(
            fps = p.getBoolean("fps", false),
            cpu = p.getBoolean("cpu", false),
            ram = p.getBoolean("ram", false),
            gpu = p.getBoolean("gpu", false),
            temperature = p.getBoolean("temperature", false),
            battery = p.getBoolean("battery", false),
            clock = p.getBoolean("clock", false)
        )
    }

    fun save(context: Context, value: MonitorMetrics) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("fps", value.fps)
            .putBoolean("cpu", value.cpu)
            .putBoolean("ram", value.ram)
            .putBoolean("gpu", value.gpu)
            .putBoolean("temperature", value.temperature)
            .putBoolean("battery", value.battery)
            .putBoolean("clock", value.clock)
            .apply()
    }
}
