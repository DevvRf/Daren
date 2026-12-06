package com.gamespace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One virtual trigger mapped to a real game-screen target. Coordinates are normalized. */
data class DragMapping(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val triggerX: Float = 0.84f,
    val triggerY: Float = 0.76f,
    val targetX: Float = 0.50f,
    val targetY: Float = 0.50f,
    val radiusDp: Int = 52,
    val sensitivityPercent: Int = 100
) {
    fun sanitized(): DragMapping = copy(
        id = id.take(48).ifBlank { "mapping_${System.nanoTime()}" },
        name = name.take(24).ifBlank { "Mapping" },
        triggerX = triggerX.coerceIn(0.02f, 0.98f),
        triggerY = triggerY.coerceIn(0.02f, 0.98f),
        targetX = targetX.coerceIn(0.02f, 0.98f),
        targetY = targetY.coerceIn(0.02f, 0.98f),
        radiusDp = radiusDp.coerceIn(24, 96),
        sensitivityPercent = sensitivityPercent.coerceIn(50, 200)
    )
}

data class DragMappingConfig(
    val enabled: Boolean = false,
    val mappings: List<DragMapping> = listOf(DragMapping(id = "mapping_1", name = "Drag 1"))
) {
    fun sanitized(): DragMappingConfig = copy(
        mappings = mappings.take(MAX_MAPPINGS).map { it.sanitized() }
    )

    companion object {
        const val MAX_MAPPINGS = 6
    }
}

enum class DragEditPoint { TRIGGER, TARGET }

object DragMappingStore {
    private const val PREFS_NAME = "gamesuite_drag_mapping_v1"
    private const val CONFIG_KEY = "config_json"
    private const val LEGACY_CLEARED_KEY = "legacy_drag_cleared"

    fun load(context: Context): DragMappingConfig {
        clearLegacyDragData(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(CONFIG_KEY, null) ?: return DragMappingConfig()
        return try {
            val root = JSONObject(raw)
            val array = root.optJSONArray("mappings") ?: JSONArray()
            val mappings = buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(
                        DragMapping(
                            id = item.optString("id", "mapping_${index + 1}"),
                            name = item.optString("name", "Drag ${index + 1}"),
                            enabled = item.optBoolean("enabled", true),
                            triggerX = item.optDouble("triggerX", 0.84).toFloat(),
                            triggerY = item.optDouble("triggerY", 0.76).toFloat(),
                            targetX = item.optDouble("targetX", 0.50).toFloat(),
                            targetY = item.optDouble("targetY", 0.50).toFloat(),
                            radiusDp = item.optInt("radiusDp", 52),
                            sensitivityPercent = item.optInt("sensitivityPercent", 100)
                        ).sanitized()
                    )
                }
            }.ifEmpty { DragMappingConfig().mappings }
            DragMappingConfig(root.optBoolean("enabled", false), mappings).sanitized()
        } catch (_: Exception) {
            DragMappingConfig()
        }
    }

    fun save(context: Context, config: DragMappingConfig) {
        val safe = config.sanitized()
        val array = JSONArray()
        safe.mappings.forEach { mapping ->
            array.put(JSONObject().apply {
                put("id", mapping.id)
                put("name", mapping.name)
                put("enabled", mapping.enabled)
                put("triggerX", mapping.triggerX.toDouble())
                put("triggerY", mapping.triggerY.toDouble())
                put("targetX", mapping.targetX.toDouble())
                put("targetY", mapping.targetY.toDouble())
                put("radiusDp", mapping.radiusDp)
                put("sensitivityPercent", mapping.sensitivityPercent)
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(CONFIG_KEY, JSONObject().put("enabled", safe.enabled).put("mappings", array).toString())
            .apply()
    }

    private fun clearLegacyDragData(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(LEGACY_CLEARED_KEY, false)) return
        // The old single-bubble Drag is intentionally not migrated into the new mapper.
        context.getSharedPreferences("gamesuite_drag", Context.MODE_PRIVATE).edit().clear().apply()
        prefs.edit().putBoolean(LEGACY_CLEARED_KEY, true).apply()
    }

    fun updateMapping(
        config: DragMappingConfig,
        mappingId: String,
        transform: (DragMapping) -> DragMapping
    ): DragMappingConfig = config.copy(
        mappings = config.mappings.map { mapping ->
            if (mapping.id == mappingId) transform(mapping).sanitized() else mapping
        }
    ).sanitized()

    fun nextMapping(config: DragMappingConfig): DragMapping {
        val used = config.mappings.map { it.name }.toSet()
        val index = (1..DragMappingConfig.MAX_MAPPINGS).firstOrNull { "Drag $it" !in used } ?: (config.mappings.size + 1)
        return DragMapping(
            id = "mapping_${System.nanoTime()}",
            name = String.format(Locale.US, "Drag %d", index),
            triggerX = (0.82f - (config.mappings.size % 3) * 0.11f).coerceIn(0.08f, 0.92f),
            triggerY = (0.72f - (config.mappings.size % 2) * 0.22f).coerceIn(0.08f, 0.92f),
            targetX = 0.50f,
            targetY = 0.50f
        )
    }
}
