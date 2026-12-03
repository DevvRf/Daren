package com.gamespace.app

import android.content.Context

/** Persists which metric controls the user has added to Quick Toggles, independent of ON/OFF state. */
object MonitorMetricAvailabilityStore {
    private const val PREFS = "gamesuite_monitor_metric_availability"
    private const val KEY_ADDED = "added_metrics"
    private val validKeys = setOf("cpu", "gpu", "ram", "battery", "temperature", "fps", "clock")

    fun load(context: Context): Set<String> {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_ADDED, emptySet()) ?: emptySet()
        return stored.filter { it in validKeys }.toSet()
    }

    fun isAdded(context: Context, key: String): Boolean = key in load(context)

    fun add(context: Context, key: String): Boolean {
        if (key !in validKeys) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = (prefs.getStringSet(KEY_ADDED, emptySet()) ?: emptySet()).toMutableSet()
        if (!current.add(key)) return false
        prefs.edit().putStringSet(KEY_ADDED, current).apply()
        return true
    }
}
