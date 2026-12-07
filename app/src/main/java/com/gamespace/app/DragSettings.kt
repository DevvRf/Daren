package com.gamespace.app

import android.content.Context
import android.view.WindowManager
import org.json.JSONObject

/** Hold-to-Drag profile configuration. The visual zone is touch-through; native code converts its trigger finger into the upward drag contact. */
data class DragSettings(
    val enabled: Boolean = false,
    val strength: Int = 3,
    val sizeDp: Int = 120,
    val opacityPercent: Int = 40,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f
) {
    fun normalized(): DragSettings = copy(
        strength = strength.coerceIn(1, 100),
        sizeDp = sizeDp.coerceIn(80, 500),
        opacityPercent = opacityPercent.coerceIn(0, 100),
        centerX = centerX.coerceIn(0.02f, 0.98f),
        centerY = centerY.coerceIn(0.02f, 0.98f)
    )

    /** Runtime geometry is exported in physical display pixels for the shell-side touch engine. */
    fun toRuntimeJson(context: Context): JSONObject {
        val s = normalized()
        val point = MacroShizukuClient.screenSize(context)
        val density = context.resources.displayMetrics.density.coerceAtLeast(0.5f)
        @Suppress("DEPRECATION")
        val rotation = runCatching {
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        }.getOrDefault(0).coerceIn(0, 3)
        return JSONObject().apply {
            put("version", 1)
            put("enabled", s.enabled)
            put("strength", s.strength)
            put("sizeDp", s.sizeDp)
            put("sizePx", (s.sizeDp * density).toDouble())
            put("opacity", s.opacityPercent)
            put("x", s.centerX.toDouble())
            put("y", s.centerY.toDouble())
            put("screenW", point.x)
            put("screenH", point.y)
            put("rotation", rotation)
            put("density", density.toDouble())
        }
    }
}

/** Drag settings are isolated per game profile; no Trigger/Target mapping data is read or migrated. */
object DragSettingsStore {
    private const val PREFS = "gamesuite_drag_zone"
    private const val LEGACY_CLEANUP_KEY = "legacy_trigger_target_storage_cleared_v1"

    /** Remove the retired Drag Mapper stores once; none of their coordinates/settings are migrated. */
    @Synchronized
    private fun clearLegacyMapperStorage(context: Context) {
        val current = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (current.getBoolean(LEGACY_CLEANUP_KEY, false)) return
        val legacyStores = listOf("gamesuite_drag", "gamesuite_drag_mapping_v1")
        val cleared = legacyStores.all { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        if (cleared) current.edit().putBoolean(LEGACY_CLEANUP_KEY, true).commit()
    }

    private fun profileKey(profileId: String?): String =
        (profileId?.takeIf { it.isNotBlank() } ?: "global").replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun load(context: Context, profileId: String?): DragSettings {
        clearLegacyMapperStorage(context)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = profileKey(profileId)
        return DragSettings(
            enabled = p.getBoolean("enabled_$key", false),
            strength = p.getInt("strength_$key", 3),
            sizeDp = p.getInt("size_$key", 120),
            opacityPercent = p.getInt("opacity_$key", 40),
            centerX = p.getFloat("x_$key", 0.5f),
            centerY = p.getFloat("y_$key", 0.5f)
        ).normalized()
    }

    fun save(context: Context, profileId: String?, settings: DragSettings): Boolean {
        clearLegacyMapperStorage(context)
        val s = settings.normalized()
        val key = profileKey(profileId)
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled_$key", s.enabled)
            .putInt("strength_$key", s.strength)
            .putInt("size_$key", s.sizeDp)
            .putInt("opacity_$key", s.opacityPercent)
            .putFloat("x_$key", s.centerX)
            .putFloat("y_$key", s.centerY)
            .commit()
    }
}
