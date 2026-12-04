package com.gamespace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** One saved, replayable touch sequence. Payload uses compact normalized touch frames. */
data class SavedMacro(
    val id: String,
    val name: String,
    val createdAt: Long,
    val durationMs: Long,
    val frameCount: Int,
    val payload: String
)

data class MacroPlaybackSettings(
    val speed: Float = 1.0f,
    /** 0 means repeat until the user presses Stop. */
    val repeatCount: Int = 1,
    val loopDelayMs: Long = 250L
)

data class MacroTouchDevice(
    val path: String,
    val name: String,
    val minX: Int,
    val maxX: Int,
    val minY: Int,
    val maxY: Int
) {
    companion object {
        fun fromJson(obj: JSONObject): MacroTouchDevice = MacroTouchDevice(
            path = obj.optString("path"),
            name = obj.optString("name", "Touchscreen"),
            minX = obj.optInt("minX"),
            maxX = obj.optInt("maxX"),
            minY = obj.optInt("minY"),
            maxY = obj.optInt("maxY")
        )
    }
}

/**
 * Per-game Macro library. Large frame payloads are stored as individual files rather than
 * SharedPreferences so a long recording cannot inflate the preferences XML or main process.
 */
class MacroStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("gamesuite_macro_settings", Context.MODE_PRIVATE)
    private val root = File(appContext.filesDir, "macro_library")

    private fun profileKey(profileId: String?): String =
        (profileId?.takeIf { it.isNotBlank() } ?: "global").replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun profileDir(profileId: String?): File = File(root, profileKey(profileId))

    @Synchronized
    fun isEnabled(profileId: String?): Boolean = prefs.getBoolean("enabled_${profileKey(profileId)}", false)

    @Synchronized
    fun setEnabled(profileId: String?, enabled: Boolean) {
        prefs.edit().putBoolean("enabled_${profileKey(profileId)}", enabled).apply()
    }

    @Synchronized
    fun loadMacros(profileId: String?): List<SavedMacro> {
        val dir = profileDir(profileId)
        val files = dir.listFiles { file -> file.isFile && file.extension == "json" } ?: return emptyList()
        return files.mapNotNull { file ->
            try {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                SavedMacro(
                    id = obj.getString("id"),
                    name = obj.optString("name", "Macro"),
                    createdAt = obj.optLong("createdAt"),
                    durationMs = obj.optLong("durationMs"),
                    frameCount = obj.optInt("frameCount"),
                    payload = obj.getString("payload")
                )
            } catch (_: Exception) { null }
        }.sortedByDescending { it.createdAt }
    }

    @Synchronized
    fun saveRecording(profileId: String?, payload: String, requestedName: String? = null): SavedMacro? {
        if (payload.isBlank() || payload.toByteArray(Charsets.UTF_8).size > MAX_PAYLOAD_BYTES) return null
        return try {
            val source = JSONObject(payload)
            val frames = source.optJSONArray("f") ?: return null
            if (frames.length() < 2) return null
            val duration = source.optLong("d", 0L).coerceAtLeast(0L)
            val dir = profileDir(profileId)
            if (!dir.exists() && !dir.mkdirs()) return null
            val current = loadMacros(profileId)
            if (current.size >= MAX_MACROS_PER_GAME) return null
            val id = UUID.randomUUID().toString()
            val nextNumber = current.size + 1
            val macro = SavedMacro(
                id = id,
                name = requestedName?.trim()?.takeIf { it.isNotEmpty() } ?: "Macro ${nextNumber.toString().padStart(2, '0')}",
                createdAt = System.currentTimeMillis(),
                durationMs = duration,
                frameCount = frames.length(),
                payload = payload
            )
            writeMacroFile(dir, macro)
            macro
        } catch (_: Exception) { null }
    }

    @Synchronized
    fun rename(profileId: String?, id: String, name: String): Boolean {
        val clean = name.trim().take(48)
        if (clean.isEmpty()) return false
        val existing = loadMacros(profileId).firstOrNull { it.id == id } ?: return false
        return try { writeMacroFile(profileDir(profileId), existing.copy(name = clean)); true } catch (_: Exception) { false }
    }

    @Synchronized
    fun delete(profileId: String?, id: String): Boolean {
        val file = File(profileDir(profileId), "$id.json")
        return !file.exists() || file.delete()
    }

    fun playbackSettings(profileId: String?): MacroPlaybackSettings {
        val key = profileKey(profileId)
        return MacroPlaybackSettings(
            speed = prefs.getFloat("speed_$key", 1.0f).coerceIn(0.5f, 2.0f),
            repeatCount = prefs.getInt("repeat_$key", 1).coerceIn(0, 20),
            loopDelayMs = prefs.getLong("delay_$key", 250L).coerceIn(0L, 2_000L)
        )
    }

    fun savePlaybackSettings(profileId: String?, settings: MacroPlaybackSettings) {
        val key = profileKey(profileId)
        prefs.edit()
            .putFloat("speed_$key", settings.speed.coerceIn(0.5f, 2.0f))
            .putInt("repeat_$key", settings.repeatCount.coerceIn(0, 20))
            .putLong("delay_$key", settings.loopDelayMs.coerceIn(0L, 2_000L))
            .apply()
    }

    private fun writeMacroFile(dir: File, macro: SavedMacro) {
        val obj = JSONObject().apply {
            put("id", macro.id)
            put("name", macro.name)
            put("createdAt", macro.createdAt)
            put("durationMs", macro.durationMs)
            put("frameCount", macro.frameCount)
            put("payload", macro.payload)
        }
        val target = File(dir, "${macro.id}.json")
        val temp = File(dir, "${macro.id}.json.tmp")
        FileOutputStream(temp).use { stream ->
            stream.write(obj.toString().toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val MAX_MACROS_PER_GAME = 25
        const val MAX_PAYLOAD_BYTES = 760 * 1024
    }
}
