package com.gamespace.app

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs

/**
 * Instant system profiles for the in-game mode selector.
 * Uses the existing Shizuku shell executor only; never falls back to root.
 */
object GameModeProfileController {
    enum class Mode(val title: String, val subtitle: String) {
        PERFORMANCE("Performance", "Prioritaskan respons dan refresh rate"),
        BALANCED("Balanced", "Kembalikan preferensi sistem normal"),
        BATTERY_SAVER("Battery Saver", "Kurangi konsumsi daya selama bermain")
    }

    data class ApplyResult(
        val success: Boolean,
        val message: String,
        val applied: List<String> = emptyList(),
        val warnings: List<String> = emptyList()
    )

    private const val PREFS = "gamesuite_instant_game_modes"
    private const val SNAPSHOT_READY = "snapshot_ready"
    private const val ACTIVE_MODE = "active_mode"

    private val globalKeys = listOf(
        "low_power",
        "low_power_sticky",
        "heads_up_notifications_enabled",
        "window_animation_scale",
        "transition_animation_scale",
        "animator_duration_scale"
    )
    private val systemKeys = listOf(
        "min_refresh_rate",
        "max_refresh_rate",
        "peak_refresh_rate",
        "user_refresh_rate",
        "screen_brightness_mode",
        "screen_brightness"
    )

    fun currentMode(context: Context): Mode {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(ACTIVE_MODE, Mode.BALANCED.name)
        return runCatching { Mode.valueOf(raw ?: Mode.BALANCED.name) }
            .getOrDefault(Mode.BALANCED)
    }

    fun apply(context: Context, target: Mode): ApplyResult {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = currentMode(context)

        if (target == previous) {
            return ApplyResult(true, "${target.title} sudah aktif.")
        }

        val uid = ShizukuOnlyExecutor.execute("id -u")
        if (!uid.ok || uid.output.trim() != "2000") {
            return ApplyResult(
                false,
                uid.reason ?: "Game Mode membutuhkan Shizuku dengan UID shell 2000. Root tidak digunakan."
            )
        }

        val powerHelp = ShizukuOnlyExecutor.execute("cmd power help")
        if (!powerHelp.ok || !powerHelp.output.contains("set-mode", ignoreCase = true)) {
            return ApplyResult(false, "Perangkat tidak menyediakan cmd power set-mode. Mode tidak diubah.")
        }

        if (target == Mode.BALANCED) {
            if (!prefs.getBoolean(SNAPSHOT_READY, false)) {
                prefs.edit().putString(ACTIVE_MODE, Mode.BALANCED.name).apply()
                return ApplyResult(true, "Balanced aktif sebagai mode default. Belum ada tweak profil yang perlu dipulihkan.")
            }
            val restored = restoreSnapshot(prefs)
            if (!restored.success) return restored
            prefs.edit().putString(ACTIVE_MODE, Mode.BALANCED.name).apply()
            return restored.copy(message = "Balanced aktif. Semua pengaturan awal berhasil dipulihkan.")
        }

        if (!prefs.getBoolean(SNAPSHOT_READY, false) || previous == Mode.BALANCED) {
            val captured = captureSnapshot(prefs)
            if (!captured.success) return captured
        } else {
            // Switching between non-balanced profiles starts from the same original baseline.
            val restored = restoreSnapshot(prefs)
            if (!restored.success) {
                return ApplyResult(false, "Tidak bisa berpindah mode karena baseline belum berhasil dipulihkan.", warnings = restored.warnings)
            }
            // If the new profile fails below, the restored baseline is the truthful active state.
            prefs.edit().putString(ACTIVE_MODE, Mode.BALANCED.name).apply()
        }

        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val lowPowerValue = if (target == Mode.BATTERY_SAVER) "1" else "0"

        val power = ShizukuOnlyExecutor.execute("cmd power set-mode ${lowPowerValue}")
        val powerRead = readSetting("global", "low_power")
        if (!power.ok || !powerRead.ok || powerRead.output.trim() != lowPowerValue) {
            restoreSnapshot(prefs)
            return ApplyResult(
                false,
                "Battery Saver Android gagal diverifikasi. Pengaturan sebelumnya dipulihkan.",
                warnings = listOf(power.reason ?: powerRead.reason ?: powerRead.output)
            )
        }
        applied.add(if (target == Mode.PERFORMANCE) "Battery Saver OFF" else "Battery Saver ON")

        val supportedRates = runCatching { DisplayController.supportedRefreshRates(context) }
            .getOrDefault(emptyList())
            .filter { it > 0f }
        val targetRate = when (target) {
            Mode.PERFORMANCE -> supportedRates.maxOrNull()
            Mode.BATTERY_SAVER -> supportedRates.filter { it <= 60.5f }.maxOrNull()
                ?: supportedRates.minOrNull()
            Mode.BALANCED -> null
        }
        if (targetRate != null) {
            val hz = targetRate.toInt().coerceAtLeast(1).toString()
            val requiredOk = listOf("min_refresh_rate", "peak_refresh_rate")
                .all { writeAndVerify("system", it, hz) }
            listOf("max_refresh_rate", "user_refresh_rate").forEach { key ->
                if (!writeAndVerify("system", key, hz)) warnings.add("Refresh Rate: ${key} tidak didukung atau ditolak perangkat")
            }
            if (!requiredOk) {
                restoreSnapshot(prefs)
                return ApplyResult(false, "Refresh rate gagal diverifikasi. Pengaturan sebelumnya dipulihkan.", warnings = warnings)
            }
            applied.add("Refresh Rate ${hz} Hz")
        } else {
            warnings.add("Refresh rate perangkat tidak berhasil dideteksi; nilai refresh tidak diubah")
        }

        val animationKeys = listOf(
            "window_animation_scale",
            "transition_animation_scale",
            "animator_duration_scale"
        )
        var animationCount = 0
        animationKeys.forEach { key ->
            if (writeAndVerify("global", key, "0.5")) animationCount++
            else warnings.add("Animasi sistem: ${key} tidak dapat diverifikasi")
        }
        if (animationCount > 0) applied.add("Animasi sistem 0.5x (${animationCount}/3)")

        val originalHeadsUp = snapshotValue(prefs, "global", "heads_up_notifications_enabled")
        if (originalHeadsUp == "0" || originalHeadsUp == "1") {
            if (writeAndVerify("global", "heads_up_notifications_enabled", "0")) {
                applied.add("Fokus Game · banner notifikasi OFF")
            } else warnings.add("Fokus Game ditolak oleh ROM")
        } else {
            warnings.add("Fokus Game dilewati: key notifikasi tidak tersedia pada ROM")
        }

        if (target == Mode.BATTERY_SAVER) {
            val brightness = readSetting("system", "screen_brightness")
                .takeIf { it.ok }?.output?.trim()?.toIntOrNull()
            if (brightness != null && brightness > 100) {
                val modeOk = writeAndVerify("system", "screen_brightness_mode", "0")
                val valueOk = writeAndVerify("system", "screen_brightness", "100")
                if (modeOk && valueOk) applied.add("Brightness dibatasi ke 100/255")
                else warnings.add("Redupin layar tidak dapat diverifikasi")
            } else {
                warnings.add("Brightness tidak diturunkan: nilainya sudah rendah atau sensor tidak terbaca")
            }
        }

        val cleanup = ShizukuOnlyExecutor.execute("am kill-all")
        if (cleanup.ok) applied.add("Kill cached background processes")
        else warnings.add("Android menolak am kill-all: ${cleanup.reason ?: cleanup.output}")

        prefs.edit().putString(ACTIVE_MODE, target.name).apply()
        val warningText = if (warnings.isEmpty()) "" else " Catatan: " + warnings.joinToString("; ") + "."
        return ApplyResult(
            true,
            "${target.title} aktif. ${applied.size} tweak berhasil diterapkan.$warningText",
            applied,
            warnings
        )
    }

    private fun captureSnapshot(prefs: SharedPreferences): ApplyResult {
        val values = linkedMapOf<String, String>()
        (globalKeys.map { "global" to it } + systemKeys.map { "system" to it }).forEach { (namespace, key) ->
            val read = readSetting(namespace, key)
            if (!read.ok) {
                return ApplyResult(false, "Gagal membaca pengaturan awal ${namespace}/${key}. Mode tidak diterapkan agar nilai asli tidak hilang.")
            }
            values[snapshotKey(namespace, key)] = read.output.trim().ifBlank { "null" }
        }
        val edit = prefs.edit()
        values.forEach { (key, value) -> edit.putString(key, value) }
        edit.putBoolean(SNAPSHOT_READY, true)
        edit.apply()
        return ApplyResult(true, "Snapshot pengaturan sistem tersimpan.")
    }

    private fun restoreSnapshot(prefs: SharedPreferences): ApplyResult {
        if (!prefs.getBoolean(SNAPSHOT_READY, false)) {
            return ApplyResult(true, "Tidak ada snapshot mode yang perlu dipulihkan.")
        }

        val warnings = mutableListOf<String>()
        val lowPower = snapshotValue(prefs, "global", "low_power")
        val restorePower = if (lowPower == "1") "1" else "0"
        val power = ShizukuOnlyExecutor.execute("cmd power set-mode ${restorePower}")
        val powerRead = readSetting("global", "low_power")
        if (!power.ok || !powerRead.ok || powerRead.output.trim() != restorePower) {
            warnings.add("Status Battery Saver belum dapat dipulihkan")
        }

        (globalKeys.filterNot { it == "low_power" }.map { "global" to it } +
            systemKeys.map { "system" to it }).forEach { (namespace, key) ->
            val original = snapshotValue(prefs, namespace, key) ?: return@forEach
            val current = readSetting(namespace, key)
            val currentValue = current.output.trim().ifBlank { "null" }
            if ((!current.ok || !valuesMatch(original, currentValue)) &&
                !writeAndVerify(namespace, key, original)
            ) warnings.add("${namespace}/${key} gagal dipulihkan")
        }

        return if (warnings.isEmpty()) {
            ApplyResult(true, "Semua nilai sistem berhasil dikembalikan.", applied = listOf("Battery Saver", "Refresh Rate", "Animation scale", "Brightness", "Notification focus"))
        } else {
            ApplyResult(false, "Sebagian pengaturan belum dapat dipulihkan. Mode baru tidak diaktifkan.", warnings = warnings)
        }
    }

    private fun snapshotValue(prefs: SharedPreferences, namespace: String, key: String): String? =
        prefs.getString(snapshotKey(namespace, key), null)

    private fun snapshotKey(namespace: String, key: String) = "snapshot_${namespace}_${key}"

    private fun readSetting(namespace: String, key: String): ShizukuOnlyExecutor.Result =
        ShizukuOnlyExecutor.execute("settings get ${namespace} ${key}")

    private fun valuesMatch(expected: String, actual: String): Boolean {
        if (expected == actual) return true
        val expectedNumber = expected.toFloatOrNull()
        val actualNumber = actual.toFloatOrNull()
        return expectedNumber != null && actualNumber != null &&
            abs(expectedNumber - actualNumber) < 0.02f
    }

    private fun writeAndVerify(namespace: String, key: String, value: String): Boolean {
        val write = if (value == "null") {
            ShizukuOnlyExecutor.execute("settings delete ${namespace} ${key}")
        } else {
            ShizukuOnlyExecutor.execute("settings put ${namespace} ${key} ${value}")
        }
        if (!write.ok) return false
        val read = readSetting(namespace, key)
        if (!read.ok) return false
        val actual = read.output.trim().ifBlank { "null" }
        if (value == "null") return actual == "null"
        return valuesMatch(value, actual)
    }
}
