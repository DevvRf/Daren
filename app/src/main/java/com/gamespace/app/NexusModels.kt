package com.gamespace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class NexusTarget(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "Target",
    val x: Float = 0.78f,
    val y: Float = 0.62f,
    val delayBeforeMs: Int = 0,
    val opacityPercent: Int = 100,
    val sizeDp: Int = 48,
    val actionType: String = ACTION_TAP,
    val slideDirection: String = DIRECTION_UP,
    val slideDistanceDp: Int = 180,
    val slideDurationMs: Int = 220
) {
    fun sanitized() = copy(
        label = label.trim().take(36).ifBlank { "Target" },
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f),
        delayBeforeMs = delayBeforeMs.coerceIn(0, NexusLimits.MAX_DELAY_MS),
        opacityPercent = opacityPercent.coerceIn(0, 100),
        sizeDp = sizeDp.coerceIn(32, 72),
        actionType = if (actionType == ACTION_SLIDE) ACTION_SLIDE else ACTION_TAP,
        slideDirection = if (slideDirection in DIRECTIONS) slideDirection else DIRECTION_UP,
        slideDistanceDp = slideDistanceDp.coerceIn(10, 1200),
        slideDurationMs = slideDurationMs.coerceIn(60, 2000)
    )

    fun toJson() = JSONObject().apply {
        put("id", id); put("label", label)
        put("x", x.toDouble()); put("y", y.toDouble())
        put("delayBeforeMs", delayBeforeMs)
        put("opacityPercent", opacityPercent); put("sizeDp", sizeDp)
        put("actionType", actionType); put("slideDirection", slideDirection)
        put("slideDistanceDp", slideDistanceDp); put("slideDurationMs", slideDurationMs)
    }

    companion object {
        const val ACTION_TAP = "tap"
        const val ACTION_SLIDE = "slide"
        const val DIRECTION_UP = "up"
        const val DIRECTION_DOWN = "down"
        const val DIRECTION_LEFT = "left"
        const val DIRECTION_RIGHT = "right"
        val DIRECTIONS = setOf(DIRECTION_UP, DIRECTION_DOWN, DIRECTION_LEFT, DIRECTION_RIGHT)

        fun fromJson(json: JSONObject) = NexusTarget(
            id = json.optString("id").ifBlank { UUID.randomUUID().toString() },
            label = json.optString("label", "Target"),
            x = json.optDouble("x", 0.78).toFloat(),
            y = json.optDouble("y", 0.62).toFloat(),
            delayBeforeMs = json.optInt("delayBeforeMs", 0),
            opacityPercent = json.optInt("opacityPercent", 100),
            sizeDp = json.optInt("sizeDp", 48),
            actionType = json.optString("actionType", ACTION_TAP),
            slideDirection = json.optString("slideDirection", DIRECTION_UP),
            slideDistanceDp = json.optInt("slideDistanceDp", 180),
            slideDurationMs = json.optInt("slideDurationMs", 220)
        ).sanitized()
    }
}

/** One reusable template, associated with the Trigger Software and pointing at its Target Software. */
data class NexusTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Nexus Template",
    val triggerPackage: String,
    val triggerAppName: String,
    val targetPackage: String,
    val targetAppName: String,
    val triggerX: Float = 0.18f,
    val triggerY: Float = 0.72f,
    val triggerOpacityPercent: Int = 100,
    val triggerSizeDp: Int = 52,
    val targets: List<NexusTarget> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun sanitized() = copy(
        name = name.trim().take(48).ifBlank { "Nexus Template" },
        triggerPackage = triggerPackage.trim().take(180),
        triggerAppName = triggerAppName.trim().take(80),
        targetPackage = targetPackage.trim().take(180),
        targetAppName = targetAppName.trim().take(80),
        triggerX = triggerX.coerceIn(0f, 1f),
        triggerY = triggerY.coerceIn(0f, 1f),
        triggerOpacityPercent = triggerOpacityPercent.coerceIn(0, 100),
        triggerSizeDp = triggerSizeDp.coerceIn(32, 76),
        targets = targets.take(NexusLimits.MAX_TARGETS).map { it.sanitized() },
        updatedAt = System.currentTimeMillis()
    )

    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name)
        put("triggerPackage", triggerPackage); put("triggerAppName", triggerAppName)
        put("targetPackage", targetPackage); put("targetAppName", targetAppName)
        put("triggerX", triggerX.toDouble()); put("triggerY", triggerY.toDouble())
        put("triggerOpacityPercent", triggerOpacityPercent); put("triggerSizeDp", triggerSizeDp)
        put("targets", JSONArray().apply { targets.forEach { put(it.toJson()) } })
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(json: JSONObject): NexusTemplate {
            val array = json.optJSONArray("targets") ?: JSONArray()
            val targets = (0 until array.length()).mapNotNull { index ->
                runCatching { NexusTarget.fromJson(array.getJSONObject(index)) }.getOrNull()
            }
            return NexusTemplate(
                id = json.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = json.optString("name", "Nexus Template"),
                triggerPackage = json.optString("triggerPackage"),
                triggerAppName = json.optString("triggerAppName"),
                targetPackage = json.optString("targetPackage"),
                targetAppName = json.optString("targetAppName"),
                triggerX = json.optDouble("triggerX", 0.18).toFloat(),
                triggerY = json.optDouble("triggerY", 0.72).toFloat(),
                triggerOpacityPercent = json.optInt("triggerOpacityPercent", 100),
                triggerSizeDp = json.optInt("triggerSizeDp", 52),
                targets = targets,
                updatedAt = json.optLong("updatedAt", System.currentTimeMillis())
            ).sanitized()
        }
    }
}

object NexusLimits {
    const val MAX_TARGETS = 32
    const val MAX_DELAY_MS = 10_000
    const val TAP_HOLD_MS = 52
    const val INTER_TARGET_GAP_MS = 48
}

/** Independent preferences namespace. Nexus never reads or writes Macro settings. */
class NexusStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nexus_independent_store_v1", Context.MODE_PRIVATE)

    @Synchronized
    fun allTemplates(): List<NexusTemplate> {
        val raw = prefs.getString(KEY_TEMPLATES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                runCatching { NexusTemplate.fromJson(array.getJSONObject(index)) }.getOrNull()
            }
        } catch (_: Exception) { emptyList() }
    }

    fun templatesForTrigger(packageName: String): List<NexusTemplate> =
        allTemplates().filter { it.triggerPackage == packageName }.sortedByDescending { it.updatedAt }

    @Synchronized
    fun findTemplate(id: String?): NexusTemplate? =
        id?.takeIf { it.isNotBlank() }?.let { key -> allTemplates().firstOrNull { it.id == key } }

    @Synchronized
    fun saveTemplate(template: NexusTemplate): Boolean {
        val clean = template.sanitized()
        if (clean.triggerPackage.isBlank() || clean.targetPackage.isBlank() || clean.targets.isEmpty()) return false
        return try {
            val next = allTemplates().filterNot { it.id == clean.id }.toMutableList()
            next.add(clean)
            prefs.edit().putString(KEY_TEMPLATES, JSONArray().apply { next.forEach { put(it.toJson()) } }.toString()).commit()
        } catch (_: Exception) { false }
    }

    @Synchronized
    fun deleteTemplate(id: String): Boolean {
        val removed = findTemplate(id)
        val next = allTemplates().filterNot { it.id == id }
        val activeKeys = prefs.all.keys.filter { it.startsWith(KEY_ACTIVE_PREFIX) }
        val edit = prefs.edit().putString(KEY_TEMPLATES, JSONArray().apply { next.forEach { put(it.toJson()) } }.toString())
        activeKeys.forEach { key ->
            if (prefs.getString(key, null) == id) {
                edit.remove(key)
                removed?.triggerPackage?.let { edit.putBoolean(KEY_ENABLED_PREFIX + packageKey(it), false) }
            }
        }
        return edit.commit()
    }

    fun setActiveTemplate(triggerPackage: String, templateId: String?): Boolean {
        if (triggerPackage.isBlank()) return false
        val key = KEY_ACTIVE_PREFIX + packageKey(triggerPackage)
        if (templateId != null && findTemplate(templateId)?.triggerPackage != triggerPackage) return false
        return prefs.edit().apply {
            if (templateId == null) remove(key) else putString(key, templateId)
        }.commit()
    }

    fun activeTemplate(triggerPackage: String): NexusTemplate? {
        if (triggerPackage.isBlank()) return null
        return findTemplate(prefs.getString(KEY_ACTIVE_PREFIX + packageKey(triggerPackage), null))
            ?.takeIf { it.triggerPackage == triggerPackage }
    }

    fun isEnabled(triggerPackage: String): Boolean =
        triggerPackage.isNotBlank() && prefs.getBoolean(KEY_ENABLED_PREFIX + packageKey(triggerPackage), false)

    fun setEnabled(triggerPackage: String, enabled: Boolean) {
        if (triggerPackage.isNotBlank()) prefs.edit().putBoolean(KEY_ENABLED_PREFIX + packageKey(triggerPackage), enabled).apply()
    }

    private fun packageKey(value: String) = value.replace(Regex("[^A-Za-z0-9_.-]"), "_")

    companion object {
        private const val KEY_TEMPLATES = "templates_json"
        private const val KEY_ACTIVE_PREFIX = "active_template_"
        private const val KEY_ENABLED_PREFIX = "enabled_"
    }
}
