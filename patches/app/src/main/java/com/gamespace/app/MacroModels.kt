package com.gamespace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The four touch behaviors supported by a virtual Macro Trigger. */
enum class MacroTriggerMode { TAP, REPEAT, DOUBLE, RELEASE }

/** A virtual button and the independent screen coordinate it activates. Coordinates are normalized. */
data class MacroTrigger(
    val id: String = UUID.randomUUID().toString(),
    val triggerX: Float = 0.76f,
    val triggerY: Float = 0.76f,
    val targetX: Float? = null,
    val targetY: Float? = null,
    val mode: MacroTriggerMode = MacroTriggerMode.TAP,
    val tapPressDurationMs: Int = 40,
    val repeatPressDurationMs: Int = 40,
    val repeatIntervalMs: Int = 110,
    val doublePressDurationMs: Int = 30,
    val doubleDelayMs: Int = 120,
    val releasePressDurationMs: Int = 40,
    val releaseDelayMs: Int = 0,
    val sizeDp: Int = 56,
    val visibilityPercent: Int = 20
) {
    val hasTarget: Boolean get() = targetX != null && targetY != null

    fun sanitized(): MacroTrigger {
        // Repeat must stay down long enough to be sampled by a game's touch loop.
        // Old profiles used 7 ms, which can be shorter than a 60 Hz frame.
        val safeRepeatInterval = repeatIntervalMs.coerceIn(80, 1000)
        val safeRepeatDurationMax = minOf(65, safeRepeatInterval - 12).coerceAtLeast(30)
        return copy(
            triggerX = triggerX.coerceIn(0f, 1f),
            triggerY = triggerY.coerceIn(0f, 1f),
            targetX = targetX?.coerceIn(0f, 1f),
            targetY = targetY?.coerceIn(0f, 1f),
            tapPressDurationMs = tapPressDurationMs.coerceIn(1, 500),
            repeatPressDurationMs = repeatPressDurationMs.coerceIn(30, safeRepeatDurationMax),
            repeatIntervalMs = safeRepeatInterval,
            doublePressDurationMs = doublePressDurationMs.coerceIn(1, minOf(115, doubleDelayMs.coerceIn(30, 500) - 5).coerceAtLeast(1)),
            doubleDelayMs = doubleDelayMs.coerceIn(30, 500),
            releasePressDurationMs = releasePressDurationMs.coerceIn(1, 500),
            releaseDelayMs = releaseDelayMs.coerceIn(0, 1000),
            sizeDp = sizeDp.coerceIn(32, 88),
            visibilityPercent = visibilityPercent.coerceIn(10, 100)
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("triggerX", triggerX.toDouble())
        put("triggerY", triggerY.toDouble())
        if (targetX != null) put("targetX", targetX.toDouble()) else put("targetX", JSONObject.NULL)
        if (targetY != null) put("targetY", targetY.toDouble()) else put("targetY", JSONObject.NULL)
        put("mode", mode.name)
        put("tapPressDurationMs", tapPressDurationMs)
        put("repeatPressDurationMs", repeatPressDurationMs)
        put("repeatIntervalMs", repeatIntervalMs)
        put("doublePressDurationMs", doublePressDurationMs)
        put("doubleDelayMs", doubleDelayMs)
        put("releasePressDurationMs", releasePressDurationMs)
        put("releaseDelayMs", releaseDelayMs)
        put("sizeDp", sizeDp)
        put("visibilityPercent", visibilityPercent)
    }

    companion object {
        fun fromJson(obj: JSONObject): MacroTrigger {
            val mode = try { MacroTriggerMode.valueOf(obj.optString("mode", "TAP")) } catch (_: Exception) { MacroTriggerMode.TAP }
            val tx = if (obj.isNull("targetX")) null else obj.optDouble("targetX", Double.NaN).takeIf { it.isFinite() }?.toFloat()
            val ty = if (obj.isNull("targetY")) null else obj.optDouble("targetY", Double.NaN).takeIf { it.isFinite() }?.toFloat()
            return MacroTrigger(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                triggerX = obj.optDouble("triggerX", 0.76).toFloat(),
                triggerY = obj.optDouble("triggerY", 0.76).toFloat(),
                targetX = tx,
                targetY = ty,
                mode = mode,
                tapPressDurationMs = obj.optInt("tapPressDurationMs", 40),
                repeatPressDurationMs = obj.optInt("repeatPressDurationMs", 40),
                repeatIntervalMs = obj.optInt("repeatIntervalMs", 110),
                doublePressDurationMs = obj.optInt("doublePressDurationMs", 30),
                doubleDelayMs = obj.optInt("doubleDelayMs", 120),
                releasePressDurationMs = obj.optInt("releasePressDurationMs", 40),
                releaseDelayMs = obj.optInt("releaseDelayMs", 0),
                sizeDp = obj.optInt("sizeDp", 56),
                visibilityPercent = obj.optInt("visibilityPercent", 20)
            ).sanitized()
        }
    }
}

/** Per-game storage for the new Trigger → Target system. Old recording payloads are discarded. */
class MacroStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("gamesuite_macro_settings", Context.MODE_PRIVATE)
    private val legacyRecordingRoot = java.io.File(appContext.filesDir, "macro_library")

    init {
        // One-time purge of the old recorder/playback settings. Preserve only the simple Quick Toggle state.
        if (prefs.getInt("trigger_format_version", 0) < 2) {
            val keep = prefs.all.filterKeys { it.startsWith("enabled_") }
            val edit = prefs.edit().clear().putInt("trigger_format_version", 2)
            keep.forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is String -> edit.putString(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                }
            }
            edit.apply()
        }
        // Discard old touch recordings from disk; they are not part of Trigger → Target Macro.
        if (legacyRecordingRoot.exists()) legacyRecordingRoot.deleteRecursively()
    }

    private fun profileKey(profileId: String?): String =
        (profileId?.takeIf { it.isNotBlank() } ?: "global").replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun isEnabled(profileId: String?): Boolean = prefs.getBoolean("enabled_${profileKey(profileId)}", false)

    fun setEnabled(profileId: String?, enabled: Boolean) {
        prefs.edit().putBoolean("enabled_${profileKey(profileId)}", enabled).apply()
    }

    @Synchronized
    fun loadTriggers(profileId: String?): List<MacroTrigger> {
        val raw = prefs.getString("triggers_${profileKey(profileId)}", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                try { MacroTrigger.fromJson(array.getJSONObject(index)) } catch (_: Exception) { null }
            }.take(MAX_TRIGGERS)
        } catch (_: Exception) { emptyList() }
    }

    @Synchronized
    fun saveTriggers(profileId: String?, triggers: List<MacroTrigger>): Boolean {
        return try {
            val clean = triggers.take(MAX_TRIGGERS).map { it.sanitized() }
            val array = JSONArray().apply { clean.forEach { put(it.toJson()) } }
            prefs.edit().putString("triggers_${profileKey(profileId)}", array.toString()).commit()
        } catch (_: Exception) { false }
    }

    companion object {
        // Mirrors the reference editor counter (0/2, 1/2, 2/2).
        const val MAX_TRIGGERS = 2
    }
}
