package com.gamespace.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import kotlin.math.abs

/**
 * Instant system profiles for the in-game mode selector.
 * Uses the existing Shizuku shell executor only; never falls back to root.
 */
object GameModeProfileController {
    enum class Mode(val title: String, val subtitle: String) {
        PERFORMANCE("Singularity", "Dorong CPU/GPU, refresh rate, dan respons"),
        BALANCED("Balanced", "Kembalikan preferensi sistem normal"),
        BATTERY_SAVER("Saver", "Efisiensi daya untuk sesi gaming yang lebih hemat")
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
    private const val PENDING_MODE = "pending_mode"
    private const val POWER_VERIFY_ATTEMPTS = 16
    private const val POWER_VERIFY_DELAY_MS = 250L
    private const val SNAPSHOT_GAME_PACKAGE = "snapshot_game_package"
    private const val SNAPSHOT_GAME_OVERLAY = "snapshot_game_overlay"
    private const val SNAPSHOT_GAME_OVERLAY_READY = "snapshot_game_overlay_ready"
    private const val FIXED_PERFORMANCE_OWNED = "fixed_performance_owned"
    private const val THERMAL_OVERRIDE_OWNED = "thermal_override_owned"
    private const val SNAPSHOT_DOZE_READY = "snapshot_doze_ready"
    private const val SNAPSHOT_DOZE_WHITELISTED = "snapshot_doze_whitelisted"
    private const val SNAPSHOT_INACTIVE_READY = "snapshot_inactive_ready"
    private const val SNAPSHOT_INACTIVE = "snapshot_inactive"
    private const val SNAPSHOT_STANDBY_READY = "snapshot_standby_ready"
    private const val SNAPSHOT_STANDBY_BUCKET = "snapshot_standby_bucket"
    private const val SNAPSHOT_DND_READY = "snapshot_dnd_ready"
    private const val SNAPSHOT_DND_FILTER = "snapshot_dnd_filter"
    private const val SNAPSHOT_DND_POLICY_READY = "snapshot_dnd_policy_ready"
    private const val SNAPSHOT_DND_POLICY_CATEGORIES = "snapshot_dnd_policy_categories"
    private const val SNAPSHOT_DND_POLICY_CALL_SENDERS = "snapshot_dnd_policy_call_senders"
    private const val SNAPSHOT_DND_POLICY_MESSAGE_SENDERS = "snapshot_dnd_policy_message_senders"
    private const val SNAPSHOT_DND_POLICY_VISUALS = "snapshot_dnd_policy_visuals"
    private const val SNAPSHOT_DND_POLICY_CONVERSATIONS = "snapshot_dnd_policy_conversations"
    private const val ADAPTIVE_BATTERY_KEY = "adaptive_battery_management_enabled"
    private const val NOTIFICATION_FILTER_ALL = 1

    private val globalKeys = listOf(
        "low_power",
        ADAPTIVE_BATTERY_KEY,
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

    /** A requested profile that has not completed its verified apply/restore cycle yet. */
    fun pendingMode(context: Context): Mode? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PENDING_MODE, null)
            ?: return null
        return runCatching { Mode.valueOf(raw) }.getOrNull()
    }

    /**
     * Core Engine watchdog: check the active profile and repair only when drift is observed.
     * Called by GameMonitorService on its worker thread.
     */
    @Synchronized
    fun verifyAndRepairActiveMode(context: Context): ApplyResult? {
        val pending = pendingMode(context)
        val target = pending ?: currentMode(context)
        if ((target == Mode.BALANCED && pending == null) || !ShizukuManager.hasPermission()) return null
        if (pending != null) {
            android.util.Log.w("GameSuiteCoreEngine", "Retrying pending ${target.title} profile after an incomplete transition.")
            return runCatching { apply(context, target, recoveryPass = true) }.getOrElse {
                ApplyResult(false, "Core Engine recovery ${target.title} gagal: ${it.message ?: it.javaClass.simpleName}")
            }
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(SNAPSHOT_READY, false)) return null

        val expectedPowerSave = target == Mode.BATTERY_SAVER
        var drift = isPowerSaveMode(context)?.let { it != expectedPowerSave } == true
        val gamePackage = prefs.getString(SNAPSHOT_GAME_PACKAGE, null)

        listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale").forEach { key ->
            val read = readSetting("global", key)
            if (read.ok) {
                val actual = read.output.trim().toFloatOrNull()
                if (actual != null && abs(actual - 0.5f) >= 0.02f) drift = true
            }
        }
        if (snapshotValue(prefs, "global", "heads_up_notifications_enabled") in listOf("0", "1")) {
            val headsUp = readSetting("global", "heads_up_notifications_enabled")
            if (headsUp.ok && headsUp.output.trim() != "0") drift = true
        }
        if (prefs.getBoolean(SNAPSHOT_DND_READY, false) &&
            prefs.getBoolean(SNAPSHOT_DND_POLICY_READY, false) && DndController.isGranted(context)
        ) {
            if (DndController.currentInterruptionFilter(context) != android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                drift = true
            }
            val policy = DndController.currentNotificationPolicy(context)
            if (policy != null) {
                val media = android.app.NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA
                val calls = android.app.NotificationManager.Policy.PRIORITY_CATEGORY_CALLS
                val messages = android.app.NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES
                if ((policy.priorityCategories and media) == 0 ||
                    (policy.priorityCategories and calls) != 0 ||
                    (policy.priorityCategories and messages) != 0
                ) drift = true
            }
        }

        val rates = runCatching { DisplayController.supportedRefreshRates(context) }
            .getOrDefault(emptyList()).filter { it > 0f }
        val targetRate = if (target == Mode.PERFORMANCE) rates.maxOrNull()
            else rates.filter { it <= 60.5f }.maxOrNull() ?: rates.minOrNull()
        if (targetRate != null) {
            listOf("min_refresh_rate", "peak_refresh_rate", "max_refresh_rate", "user_refresh_rate").forEach { key ->
                val read = readSetting("system", key)
                val actual = read.output.trim().toFloatOrNull()
                if (read.ok && actual != null && abs(actual - targetRate) > 1.1f) drift = true
            }
            val actualRate = runCatching { DisplayController.currentRefreshRate(context) }.getOrNull()
            if (actualRate != null && abs(actualRate - targetRate) > 1.1f) drift = true
        }

        if (target == Mode.PERFORMANCE) {
            val adaptiveBaseline = snapshotValue(prefs, "global", ADAPTIVE_BATTERY_KEY)
            if (adaptiveBaseline != null) {
                val adaptive = readSetting("global", ADAPTIVE_BATTERY_KEY)
                if (adaptive.ok && adaptive.output.trim() != "0") drift = true
            }
        }

        if (gamePackage != null) {
            val expectedOverlayMode = if (target == Mode.PERFORMANCE) "2" else "3"
            if (prefs.getBoolean(SNAPSHOT_GAME_OVERLAY_READY, false)) {
                val overlay = ShizukuOnlyExecutor.execute("device_config get game_overlay " + gamePackage)
                if (overlay.ok && !containsOverlayMode(overlay.output, expectedOverlayMode)) drift = true
            }
            if (target == Mode.PERFORMANCE) {
                if (prefs.getBoolean(SNAPSHOT_DOZE_READY, false)) {
                    val list = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
                    if (list.ok && !containsExactPackage(list.output, gamePackage)) drift = true
                }
                if (prefs.getBoolean(SNAPSHOT_INACTIVE_READY, false)) {
                    val inactive = ShizukuOnlyExecutor.execute("am get-inactive " + gamePackage)
                    val actual = if (inactive.ok) parseInactiveFlag(inactive.output.trim()) else null
                    if (actual != null && actual) drift = true
                }
                if (prefs.getBoolean(SNAPSHOT_STANDBY_READY, false)) {
                    val standby = ShizukuOnlyExecutor.execute("am get-standby-bucket " + gamePackage)
                    val actual = standby.output.trim().lineSequence().lastOrNull()?.trim()?.substringBefore(' ')?.lowercase()
                    val bucket = if (standby.ok) normalizeStandbyBucket(actual) else null
                    if (bucket != null && bucket != "active") drift = true
                }
                if (GameModePerformanceTweaks.hasActiveDrift(context)) drift = true
            } else {
                val baselineBrightness = snapshotValue(prefs, "system", "screen_brightness")?.toIntOrNull()
                if (baselineBrightness != null && baselineBrightness > 100) {
                    val mode = readSetting("system", "screen_brightness_mode")
                    val brightness = readSetting("system", "screen_brightness")
                    if (mode.ok && mode.output.trim() != "0") drift = true
                    if (brightness.ok && brightness.output.trim().toIntOrNull()?.let { it != 100 } == true) drift = true
                }
            }
        }

        if (!drift) return null
        android.util.Log.w("GameSuiteCoreEngine", "Active " + target.title + " tweak drift detected; attempting verified recovery.")
        return runCatching { apply(context, target, recoveryPass = true) }.getOrElse {
            ApplyResult(false, "Core Engine gagal memulihkan " + target.title + ": " + (it.message ?: it.javaClass.simpleName))
        }
    }

    private fun containsOverlayMode(raw: String, expectedModeId: String): Boolean =
        raw.trim().takeUnless { it.isBlank() || it == "null" }
            ?.split(':')
            ?.any { segment ->
                Regex("""(?:^|,)\s*mode\s*=\s*""" + Regex.escape(expectedModeId) + """(?:,|$)""")
                    .containsMatchIn(segment)
            } == true

    @Synchronized
    fun apply(context: Context, target: Mode, recoveryPass: Boolean = false): ApplyResult {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = currentMode(context)
        val gamePackage = detectCurrentGamePackage(context)
        if (target == Mode.BALANCED && previous == Mode.BALANCED &&
            !prefs.getBoolean(SNAPSHOT_READY, false)
        ) {
            prefs.edit().remove(PENDING_MODE).apply()
            return ApplyResult(true, "Balanced sudah aktif.")
        }

        val uid = ShizukuOnlyExecutor.execute("id -u")
        if (!uid.ok || uid.output.trim() != "2000") {
            return ApplyResult(
                false,
                uid.reason ?: "Game Mode membutuhkan Shizuku dengan UID shell 2000. Root tidak digunakan."
            )
        }
        // Keep the requested destination visible until every required write/restore verifies.
        prefs.edit().putString(PENDING_MODE, target.name).apply()

        var snapshotCapturedNow = false
        var restorationWarnings = emptyList<String>()

        if (target == Mode.BALANCED) {
            if (!prefs.getBoolean(SNAPSHOT_READY, false)) {
                prefs.edit().putString(ACTIVE_MODE, Mode.BALANCED.name).remove(PENDING_MODE).apply()
                return ApplyResult(true, "Balanced aktif sebagai mode default. Belum ada tweak profil yang perlu dipulihkan.")
            }

            val restored = restoreSnapshot(context, prefs)
            if (!restored.success) {
                // Do not report Balanced while any owned tweak is still left behind.
                // PENDING_MODE keeps the watchdog retrying this exact restoration.
                return restored.copy(
                    success = false,
                    message = "Balanced menunggu pemulihan penuh. Core Engine akan mencoba memperbaiki nilai yang tertinggal.",
                    warnings = restored.warnings
                )
            }

            prefs.edit()
                .putString(ACTIVE_MODE, Mode.BALANCED.name)
                .remove(PENDING_MODE)
                .putBoolean(SNAPSHOT_READY, false)
                .remove(SNAPSHOT_GAME_PACKAGE)
                .remove(SNAPSHOT_GAME_OVERLAY)
                .remove(SNAPSHOT_GAME_OVERLAY_READY)
                .remove(SNAPSHOT_DOZE_READY)
                .remove(SNAPSHOT_DOZE_WHITELISTED)
                .remove(SNAPSHOT_INACTIVE_READY)
                .remove(SNAPSHOT_INACTIVE)
                .remove(SNAPSHOT_STANDBY_READY)
                .remove(SNAPSHOT_STANDBY_BUCKET)
                .remove(SNAPSHOT_DND_READY)
                .remove(SNAPSHOT_DND_FILTER)
                .remove(SNAPSHOT_DND_POLICY_READY)
                .remove(SNAPSHOT_DND_POLICY_CATEGORIES)
                .remove(SNAPSHOT_DND_POLICY_CALL_SENDERS)
                .remove(SNAPSHOT_DND_POLICY_MESSAGE_SENDERS)
                .remove(SNAPSHOT_DND_POLICY_VISUALS)
                .remove(SNAPSHOT_DND_POLICY_CONVERSATIONS)
                .apply()
            return restored.copy(message = "Balanced aktif. Pengaturan awal berhasil dipulihkan.")
        }

        if (!prefs.getBoolean(SNAPSHOT_READY, false)) {
            val captured = captureSnapshot(context, prefs, gamePackage)
            if (!captured.success) return captured
            snapshotCapturedNow = true
        } else {
            val oldPackage = prefs.getString(SNAPSHOT_GAME_PACKAGE, null)
            val switchingGame = gamePackage != null && gamePackage != oldPackage
            val restored = restoreSnapshot(context, prefs)
            if (!restored.success) {
                val detail = if (switchingGame) {
                    "Perpindahan game dibatalkan"
                } else {
                    "Penerapan ${target.title} ditahan"
                }
                return ApplyResult(
                    false,
                    "$detail karena baseline mode sebelumnya belum pulih sepenuhnya. Core Engine akan mencoba lagi.",
                    warnings = restored.warnings
                )
            } else if (switchingGame) {
                prefs.edit().putBoolean(SNAPSHOT_READY, false).apply()
                val captured = captureSnapshot(context, prefs, gamePackage)
                if (!captured.success) return captured
                snapshotCapturedNow = true
            }
        }

        val extensionSnapshotWarnings = if (snapshotCapturedNow) {
            captureExtendedSnapshot(context, prefs, gamePackage)
        } else {
            emptyList()
        }
        val applied = mutableListOf<String>()
        val warnings = (extensionSnapshotWarnings + restorationWarnings).toMutableList()
        val lowPowerValue = if (target == Mode.BATTERY_SAVER) "1" else "0"

        if (!applyLowPowerMode(context, lowPowerValue)) {
            val restored = restoreSnapshot(context, prefs)
            if (restored.success) {
                prefs.edit().putString(ACTIVE_MODE, Mode.BALANCED.name).remove(PENDING_MODE).apply()
            }
            val reason = if (restored.success) {
                "Android tidak mengonfirmasi Battery Saver melalui PowerManager. Snapshot berhasil dikembalikan; Balanced dipulihkan."
            } else {
                "Android tidak mengonfirmasi Battery Saver dan sebagian baseline belum pulih. Recovery tetap tertunda."
            }
            return ApplyResult(
                false,
                reason,
                warnings = restored.warnings + "PowerManager.isPowerSaveMode tidak cocok dengan target $lowPowerValue"
            )
        }
        applied.add(
            if (target == Mode.PERFORMANCE) {
                "Android Battery Saver OFF · PowerManager terverifikasi"
            } else {
                "Android Battery Saver ON · PowerManager terverifikasi"
            }
        )

        if (target == Mode.PERFORMANCE) {
            val adaptiveSnapshot = snapshotValue(prefs, "global", ADAPTIVE_BATTERY_KEY)
            if (adaptiveSnapshot != null) {
                if (writeAndVerify("global", ADAPTIVE_BATTERY_KEY, "0")) {
                    applied.add("Adaptive Battery OFF · Settings.Global diverifikasi")
                } else warnings.add("Adaptive Battery tidak dapat dimatikan/diverifikasi oleh ROM.")
            } else {
                warnings.add("Adaptive Battery dilewati karena baseline awal tidak tersedia.")
            }
        }

        if (target == Mode.PERFORMANCE) {
            GameModePerformanceTweaks.apply(context, gamePackage, applied, warnings)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val fixed = ShizukuOnlyExecutor.execute("cmd power set-fixed-performance-mode-enabled true")
                if (fixed.ok) {
                    prefs.edit().putBoolean(FIXED_PERFORMANCE_OWNED, true).apply()
                    applied.add("Fixed Performance Mode · Power HAL menerima permintaan CPU/GPU")
                    warnings.add("Fixed Performance Mode dapat menaikkan suhu; thermal protection Android tetap aktif dan tidak dimatikan.")
                } else {
                    warnings.add(
                        "Fixed Performance Mode tidak tersedia/ditolak Power HAL: ${fixed.reason ?: fixed.output}"
                    )
                }
            } else {
                warnings.add("Fixed Performance Mode memerlukan Android 11 atau lebih baru.")
            }
        }

        val gameIntervention = if (gamePackage != null) {
            applyGameIntervention(context, prefs, gamePackage, target)
        } else {
            GameInterventionResult(
                false,
                emptyList(),
                listOf("Tweak GameManager dilewati: package game aktif tidak dapat dideteksi. Berikan Usage Access atau buka panel dari dalam game.")
            )
        }
        applied.addAll(gameIntervention.applied)
        warnings.addAll(gameIntervention.warnings)

        if (target == Mode.PERFORMANCE) {
            if (gamePackage != null) {
                applyGameStandbyPolicies(prefs, gamePackage, applied, warnings)
                // One conservative automatic pass whenever Singularity is activated.
                // Only cached third-party apps are candidates; the active game, launcher,
                // CubeReactor and Android system packages are protected by RamCleaner.
                // RAM cleanup is a launch-time action, never repeated by the watchdog.
                if (!recoveryPass) {
                    val cleaned = runCatching { RamCleaner.cleanAllForGameMode(context, gamePackage) }.getOrNull()
                    when {
                        cleaned == null -> warnings.add("Automatic RAM Cleanup gagal dijalankan; hasil tidak dapat diverifikasi.")
                        cleaned.restrictedByAndroid -> warnings.add("Automatic RAM Cleanup dilewati: Android membatasi penghentian aplikasi latar atau Shizuku UID 2000 belum tersedia.")
                        cleaned.attemptedApps <= 0 -> warnings.add("Automatic RAM Cleanup selesai memindai, tetapi tidak ada aplikasi cached pihak ketiga yang aman untuk dibersihkan.")
                        else -> applied.add(
                            "Automatic RAM Cleanup · ${cleaned.attemptedApps} permintaan pembersihan aplikasi cached · RAM tersedia bertambah ${cleaned.freedMb} MB"
                        )
                    }
                }
            } else {
                warnings.add("Doze whitelist, Standby Active, dan Clean RAM dilewati karena package game tidak terdeteksi.")
            }
            warnings.add(clearOwnedThermalStatusOverride(prefs))
        }

        // ART speed-profile is a one-time, package-scoped AOT optimization.
        // It is persistent by design; Balanced does not undo compiled artifacts.
        if (!recoveryPass && target == Mode.PERFORMANCE && gamePackage != null && gameIntervention.success) {
            val artKey = "art_speed_profile_$gamePackage"
            if (!prefs.getBoolean(artKey, false)) {
                val compile = ShizukuOnlyExecutor.execute("cmd package compile -m speed-profile -f $gamePackage")
                if (!compile.ok || !compile.output.trim().equals("Success", true)) {
                    warnings.add("ART Speed Profile tidak diterapkan: ${compile.reason ?: compile.output.ifBlank { "Android tidak mengembalikan Success" }}")
                } else {
                    val status = ShizukuOnlyExecutor.execute("dumpsys package $gamePackage")
                    val statusLine = status.output.lineSequence().firstOrNull { it.contains("status=") }?.trim()
                    if (status.ok && !statusLine.isNullOrBlank()) {
                        prefs.edit().putBoolean(artKey, true).apply()
                        applied.add("ART Speed Profile · ${gamePackage}")
                        warnings.add("ART Speed Profile adalah optimasi kompilasi tersimpan; Balanced tidak menghapus hasil kompilasi.")
                    } else {
                        warnings.add("ART compile mengembalikan Success tetapi status package tidak dapat diverifikasi; tidak ditandai aktif.")
                    }
                }
            } else {
                applied.add("ART Speed Profile sudah diterapkan sebelumnya · ${gamePackage}")
            }
        }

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
            val rateKeys = listOf("min_refresh_rate", "peak_refresh_rate", "max_refresh_rate", "user_refresh_rate")
            var rateApplied = 0
            rateKeys.forEach { key ->
                if (writeAndVerify("system", key, hz)) {
                    rateApplied++
                    applied.add("Refresh Rate ${key} · ${hz} Hz · read-back OK")
                } else warnings.add("Refresh Rate: ${key} ditolak/tidak didukung ROM; mode daya tetap dipertahankan")
            }
            if (rateApplied == 0) warnings.add("Tidak ada key refresh rate yang dapat diubah; optimasi ini dilewati")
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
            if (writeAndVerify("global", key, "0.5")) {
                animationCount++
                applied.add("System Animation ${key} · 0.5x · read-back OK")
            } else warnings.add("Animasi sistem: ${key} tidak dapat diverifikasi")
        }

        if (prefs.getBoolean(SNAPSHOT_DND_READY, false) &&
            prefs.getBoolean(SNAPSHOT_DND_POLICY_READY, false) && DndController.isGranted(context)
        ) {
            if (DndController.setGameDndOn(context, true)) applied.add("Game DND Priority · notifikasi non-media disenyapkan, audio media/game diizinkan")
            else warnings.add("Game DND ditolak/tidak dapat diverifikasi oleh Android.")
        } else if (!DndController.isGranted(context)) {
            warnings.add("Game DND dilewati: Notification Policy Access belum diberikan; heads-up tetap dimatikan lewat setting sistem jika didukung.")
        } else {
            warnings.add("Game DND dilewati karena baseline filter/policy notifikasi tidak berhasil dicadangkan.")
        }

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
                else warnings.add("Redupkan layar tidak dapat diverifikasi")
            } else {
                warnings.add("Brightness tidak diturunkan: nilainya sudah rendah atau sensor tidak terbaca")
            }
        }

        prefs.edit().putString(ACTIVE_MODE, target.name).remove(PENDING_MODE).apply()
        val warningText = if (warnings.isEmpty()) "" else " Catatan: " + warnings.joinToString("; ") + "."
        return ApplyResult(
            true,
            "${target.title} aktif. ${applied.size} tweak berhasil diterapkan/diverifikasi.$warningText",
            applied,
            warnings
        )
    }

    private fun captureSnapshot(context: Context, prefs: SharedPreferences, gamePackage: String?): ApplyResult {
        val values = linkedMapOf<String, String>()
        (globalKeys.map { "global" to it } + systemKeys.map { "system" to it }).forEach { (namespace, key) ->
            val read = readSetting(namespace, key)
            if (!read.ok) {
                return ApplyResult(false, "Gagal membaca pengaturan awal ${namespace}/${key}. Mode tidak diterapkan agar nilai asli tidak hilang.")
            }
            values[snapshotKey(namespace, key)] = read.output.trim().ifBlank { "null" }
        }

        val editor = prefs.edit()
        values.forEach { (key, value) -> editor.putString(key, value) }
        editor.remove(SNAPSHOT_GAME_OVERLAY)
            .putBoolean(SNAPSHOT_GAME_OVERLAY_READY, false)
        if (gamePackage != null) editor.putString(SNAPSHOT_GAME_PACKAGE, gamePackage)
        else editor.remove(SNAPSHOT_GAME_PACKAGE)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && gamePackage != null) {
            val overlay = ShizukuOnlyExecutor.execute("device_config get game_overlay ${gamePackage}")
            if (overlay.ok) {
                editor.putString(SNAPSHOT_GAME_PACKAGE, gamePackage)
                    .putString(SNAPSHOT_GAME_OVERLAY, overlay.output.trim().ifBlank { "null" })
                    .putBoolean(SNAPSHOT_GAME_OVERLAY_READY, true)
            }
        }

        editor.remove(SNAPSHOT_DOZE_READY)
            .remove(SNAPSHOT_DOZE_WHITELISTED)
            .remove(SNAPSHOT_INACTIVE_READY)
            .remove(SNAPSHOT_INACTIVE)
            .remove(SNAPSHOT_STANDBY_READY)
            .remove(SNAPSHOT_STANDBY_BUCKET)
            .remove(SNAPSHOT_DND_READY)
            .remove(SNAPSHOT_DND_FILTER)
            .remove(SNAPSHOT_DND_POLICY_READY)
            .remove(SNAPSHOT_DND_POLICY_CATEGORIES)
            .remove(SNAPSHOT_DND_POLICY_CALL_SENDERS)
            .remove(SNAPSHOT_DND_POLICY_MESSAGE_SENDERS)
            .remove(SNAPSHOT_DND_POLICY_VISUALS)
            .remove(SNAPSHOT_DND_POLICY_CONVERSATIONS)
            .putBoolean(SNAPSHOT_READY, true)
            .apply()
        captureExtendedSnapshot(context, prefs, gamePackage)
        return ApplyResult(true, "Snapshot pengaturan sistem dan kebijakan sesi tersimpan.")
    }

    /** Captures optional policy baselines for new installs and older persisted Game Mode sessions. */
    private fun captureExtendedSnapshot(context: Context, prefs: SharedPreferences, gamePackage: String?): List<String> {
        val warnings = mutableListOf<String>()
        val editor = prefs.edit()
        val adaptiveKey = snapshotKey("global", ADAPTIVE_BATTERY_KEY)
        if (!prefs.contains(adaptiveKey)) {
            val read = readSetting("global", ADAPTIVE_BATTERY_KEY)
            if (read.ok) editor.putString(adaptiveKey, read.output.trim().ifBlank { "null" })
            else warnings.add("Adaptive Battery baseline tidak dapat dibaca; nilai ini tidak akan diubah.")
        }

        if (gamePackage != null) {
            if (!prefs.contains(SNAPSHOT_GAME_PACKAGE)) editor.putString(SNAPSHOT_GAME_PACKAGE, gamePackage)
            if (!prefs.contains(SNAPSHOT_DOZE_READY)) {
                val whitelist = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
                if (whitelist.ok) {
                    editor.putBoolean(SNAPSHOT_DOZE_READY, true)
                        .putBoolean(SNAPSHOT_DOZE_WHITELISTED, containsExactPackage(whitelist.output, gamePackage))
                } else {
                    editor.putBoolean(SNAPSHOT_DOZE_READY, false)
                    warnings.add("Doze whitelist baseline tidak dapat dibaca; perubahan whitelist dilewati.")
                }
            }
            if (!prefs.contains(SNAPSHOT_INACTIVE_READY)) {
                val inactive = ShizukuOnlyExecutor.execute("am get-inactive ${gamePackage}")
                val rawValue = inactive.output.trim().lineSequence().lastOrNull()?.trim().orEmpty()
                val value = if (inactive.ok) parseInactiveFlag(rawValue) else null
                if (value != null) {
                    editor.putBoolean(SNAPSHOT_INACTIVE_READY, true).putString(SNAPSHOT_INACTIVE, value.toString())
                } else {
                    editor.putBoolean(SNAPSHOT_INACTIVE_READY, false)
                    warnings.add("App inactive baseline tidak dapat dibaca; perubahan standby inactive dilewati.")
                }
            }
            if (!prefs.contains(SNAPSHOT_STANDBY_READY)) {
                val standby = ShizukuOnlyExecutor.execute("am get-standby-bucket ${gamePackage}")
                val value = standby.output.trim().lineSequence().lastOrNull()?.trim()?.substringBefore(' ')?.lowercase()
                if (standby.ok && normalizeStandbyBucket(value) != null) {
                    editor.putBoolean(SNAPSHOT_STANDBY_READY, true).putString(SNAPSHOT_STANDBY_BUCKET, value)
                } else {
                    editor.putBoolean(SNAPSHOT_STANDBY_READY, false)
                    warnings.add("Standby bucket baseline tidak dapat dibaca; perubahan bucket dilewati.")
                }
            }
        } else {
            if (!prefs.contains(SNAPSHOT_DOZE_READY)) {
                editor.putBoolean(SNAPSHOT_DOZE_READY, false)
                warnings.add("Package game aktif tidak terdeteksi; Doze whitelist dan standby dilewati.")
            }
            if (!prefs.contains(SNAPSHOT_INACTIVE_READY)) editor.putBoolean(SNAPSHOT_INACTIVE_READY, false)
            if (!prefs.contains(SNAPSHOT_STANDBY_READY)) editor.putBoolean(SNAPSHOT_STANDBY_READY, false)
        }

        if (!prefs.contains(SNAPSHOT_DND_READY)) {
            val filter = DndController.currentInterruptionFilter(context)
            if (filter != null) editor.putBoolean(SNAPSHOT_DND_READY, true).putInt(SNAPSHOT_DND_FILTER, filter)
            else {
                editor.putBoolean(SNAPSHOT_DND_READY, false)
                warnings.add("Status DND awal tidak dapat dibaca; restore DND tidak tersedia.")
            }
        }
        if (!prefs.contains(SNAPSHOT_DND_POLICY_READY)) {
            val policy = DndController.currentNotificationPolicy(context)
            if (policy != null) {
                editor.putBoolean(SNAPSHOT_DND_POLICY_READY, true)
                    .putInt(SNAPSHOT_DND_POLICY_CATEGORIES, policy.priorityCategories)
                    .putInt(SNAPSHOT_DND_POLICY_CALL_SENDERS, policy.priorityCallSenders)
                    .putInt(SNAPSHOT_DND_POLICY_MESSAGE_SENDERS, policy.priorityMessageSenders)
                    .putInt(SNAPSHOT_DND_POLICY_VISUALS, policy.suppressedVisualEffects)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    editor.putInt(SNAPSHOT_DND_POLICY_CONVERSATIONS, policy.priorityConversationSenders)
                }
            } else {
                editor.putBoolean(SNAPSHOT_DND_POLICY_READY, false)
                warnings.add("DND policy baseline tidak dapat dibaca; pengaturan DND tidak akan diubah.")
            }
        }
        editor.apply()
        return warnings
    }

    private fun restoreSnapshot(context: Context, prefs: SharedPreferences): ApplyResult {
        if (!prefs.getBoolean(SNAPSHOT_READY, false)) return ApplyResult(true, "Tidak ada snapshot mode yang perlu dipulihkan.")
        val warnings = mutableListOf<String>()
        GameModePerformanceTweaks.restore(context, warnings)
        val lowPower = snapshotValue(prefs, "global", "low_power")
        if (!applyLowPowerMode(context, if (lowPower == "1") "1" else "0")) {
            warnings.add("Status Battery Saver belum dapat dipulihkan melalui PowerManager")
        }

        if (prefs.getBoolean(FIXED_PERFORMANCE_OWNED, false)) {
            val fixedOff = ShizukuOnlyExecutor.execute("cmd power set-fixed-performance-mode-enabled false")
            if (fixedOff.ok) prefs.edit().remove(FIXED_PERFORMANCE_OWNED).apply()
            else warnings.add("Fixed Performance Mode gagal dimatikan saat pemulihan: ${fixedOff.reason ?: fixedOff.output}")
        }
        if (prefs.getBoolean(THERMAL_OVERRIDE_OWNED, false)) {
            val reset = ShizukuOnlyExecutor.execute("cmd thermalservice reset")
            val state = ShizukuOnlyExecutor.execute("dumpsys thermalservice")
            val stillOverridden = state.ok && Regex("""(?i)IsStatusOverride\s*:\s*true""").containsMatchIn(state.output)
            if (reset.ok && state.ok && !stillOverridden) prefs.edit().remove(THERMAL_OVERRIDE_OWNED).apply()
            else warnings.add("Thermal Status Override belum berhasil di-reset/diverifikasi; coba Balanced lagi setelah Shizuku siap.")
        }

        val gamePackage = prefs.getString(SNAPSHOT_GAME_PACKAGE, null)
        if (gamePackage != null && prefs.getBoolean(SNAPSHOT_GAME_OVERLAY_READY, false)) {
            val baselineOverlay = prefs.getString(SNAPSHOT_GAME_OVERLAY, "null") ?: "null"
            val standard = ShizukuOnlyExecutor.execute("cmd game mode standard ${gamePackage}")
            val restoreOverlay = writeGameOverlayValue(gamePackage, baselineOverlay)
            val readBack = ShizukuOnlyExecutor.execute("device_config get game_overlay ${gamePackage}")
            val expected = baselineOverlay.trim().ifBlank { "null" }
            val actual = readBack.output.trim().ifBlank { "null" }
            if (!restoreOverlay.ok || !readBack.ok || actual != expected) warnings.add("Game Mode intervention ${gamePackage} gagal dipulihkan")
            if (!standard.ok) warnings.add("GameManager tidak menerima mode standard untuk ${gamePackage}: ${standard.reason ?: standard.output}")
        }
        if (gamePackage != null) restoreGameStandbyPolicies(prefs, gamePackage, warnings)

        (globalKeys.filterNot { it == "low_power" }.map { "global" to it } + systemKeys.map { "system" to it })
            .forEach { (namespace, key) ->
                val original = snapshotValue(prefs, namespace, key) ?: return@forEach
                val current = readSetting(namespace, key)
                val currentValue = current.output.trim().ifBlank { "null" }
                if ((!current.ok || !valuesMatch(original, currentValue)) && !writeAndVerify(namespace, key, original)) {
                    warnings.add("${namespace}/${key} gagal dipulihkan")
                }
            }

        if (prefs.getBoolean(SNAPSHOT_DND_POLICY_READY, false)) {
            val conversations = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                prefs.contains(SNAPSHOT_DND_POLICY_CONVERSATIONS)
            ) prefs.getInt(SNAPSHOT_DND_POLICY_CONVERSATIONS, 0) else null
            val policyRestored = DndController.restoreNotificationPolicy(
                context,
                prefs.getInt(SNAPSHOT_DND_POLICY_CATEGORIES, 0),
                prefs.getInt(SNAPSHOT_DND_POLICY_CALL_SENDERS, 0),
                prefs.getInt(SNAPSHOT_DND_POLICY_MESSAGE_SENDERS, 0),
                prefs.getInt(SNAPSHOT_DND_POLICY_VISUALS, 0),
                conversations
            )
            if (!policyRestored) warnings.add("Notification Policy asli gagal dipulihkan; periksa Notification Policy Access.")
        }
        if (prefs.getBoolean(SNAPSHOT_DND_READY, false)) {
            val filter = prefs.getInt(SNAPSHOT_DND_FILTER, NOTIFICATION_FILTER_ALL)
            if (!DndController.restoreInterruptionFilter(context, filter)) {
                warnings.add("Notification Interruption Filter asli gagal dipulihkan; periksa Notification Policy Access.")
            }
        }

        return if (warnings.isEmpty()) {
            ApplyResult(true, "Semua nilai sistem dan kebijakan game berhasil dikembalikan.",
                applied = listOf("Battery Saver", "Adaptive Battery", "Fixed Performance Mode", "Thermal Override", "GameManager", "Doze whitelist", "App Standby", "Refresh Rate", "Animation scale", "DND", "Brightness"))
        } else ApplyResult(false, "Sebagian pengaturan belum dapat dipulihkan. Mode baru tidak diaktifkan.", warnings = warnings)
    }

    /**
     * Use Android's real PowerManager state as the source of truth. The Settings key alone
     * is not enough: some ROMs accept the write without switching the system Battery Saver.
     */
    private fun applyLowPowerMode(context: Context, value: String): Boolean {
        if (value != "0" && value != "1") return false
        val enabled = value == "1"
        val booleanArg = if (enabled) "true" else "false"

        // ROMs differ: Settings.Global is watched by most PowerManager services,
        // while newer builds expose the matching shell command with a boolean argument.
        ShizukuOnlyExecutor.execute("settings put global low_power ${value}")
        ShizukuOnlyExecutor.execute("cmd power set-mode ${booleanArg}")
        ShizukuOnlyExecutor.execute("cmd power set-mode ${value}")
        if (waitForPowerSaveMode(context, value)) return true

        // Retry both interfaces in reverse order, then trust only PowerManager's live state.
        ShizukuOnlyExecutor.execute("cmd power set-mode ${booleanArg}")
        ShizukuOnlyExecutor.execute("settings put global low_power ${value}")
        return waitForPowerSaveMode(context, value)
    }

    private fun isPowerSaveMode(context: Context): Boolean? =
        runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode
        }.getOrNull()

    private fun waitForPowerSaveMode(context: Context, value: String): Boolean {
        val expected = value == "1"
        repeat(POWER_VERIFY_ATTEMPTS) {
            if (isPowerSaveMode(context) == expected) return true
            try {
                Thread.sleep(POWER_VERIFY_DELAY_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return false
    }

    private data class GameInterventionResult(
        val success: Boolean,
        val applied: List<String> = emptyList(),
        val warnings: List<String> = emptyList()
    )

    /**
     * Detects the game underneath the non-activity Floating Panel. UsageStats is preferred;
     * dumpsys is only a Shizuku shell fallback; privileged root execution is never used.
     */
    private fun detectCurrentGamePackage(context: Context): String? {
        val usagePackage = ForegroundAppDetector.detectUsageStatsOnly(context)
        val validUsagePackage = sanitizeGamePackage(usagePackage, context)
        if (validUsagePackage != null) return validUsagePackage

        // OEMs expose the resumed game in different dumpsys sections. Inspect all
        // candidate lines instead of trusting the first activity-related line.
        val commands = listOf(
            "dumpsys activity activities",
            "dumpsys window windows",
            "dumpsys activity top"
        )
        val packagePattern = Regex("""(?:u\d+\s+)?([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)/""")
        for (command in commands) {
            val dump = ShizukuOnlyExecutor.execute(command)
            if (!dump.ok) continue
            val candidates = dump.output.lineSequence()
                .filter { line ->
                    line.contains("mResumedActivity", true) ||
                        line.contains("topResumedActivity", true) ||
                        line.contains("mCurrentFocus", true) ||
                        line.contains("mFocusedApp", true) ||
                        line.trimStart().startsWith("ACTIVITY ", true)
                }
                .toList()
            for (line in candidates) {
                val match = packagePattern.find(line) ?: continue
                val candidate = sanitizeGamePackage(match.groupValues.getOrNull(1), context) ?: continue
                val launchable = runCatching {
                    context.packageManager.getLaunchIntentForPackage(candidate) != null
                }.getOrDefault(false)
                if (launchable) return candidate
            }
        }
        return null
    }

    private fun sanitizeGamePackage(candidate: String?, context: Context): String? {
        val sanitized = candidate?.let { ShellSafety.sanitizedPackageNameOrNull(it) } ?: return null
        if (sanitized == context.packageName || sanitized.startsWith("com.android.systemui")) return null
        return sanitized
    }

    private fun applyGameIntervention(
        context: Context,
        prefs: SharedPreferences,
        gamePackage: String,
        target: Mode
    ): GameInterventionResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return GameInterventionResult(false, warnings = listOf("GameManager intervention memerlukan Android 12 atau lebih baru; tweak sistem lain tetap diterapkan."))
        }
        if (prefs.getString(SNAPSHOT_GAME_PACKAGE, null) != gamePackage || !prefs.getBoolean(SNAPSHOT_GAME_OVERLAY_READY, false)) {
            return GameInterventionResult(false, warnings = listOf("GameManager dilewati: konfigurasi Game Overlay asli tidak berhasil dicadangkan, jadi aman untuk tidak menimpanya."))
        }

        val current = ShizukuOnlyExecutor.execute("device_config get game_overlay ${gamePackage}")
        if (!current.ok) return GameInterventionResult(false, warnings = listOf("Tidak dapat membaca Game Overlay: ${current.reason ?: current.output}"))
        val original = current.output.trim().ifBlank { "null" }

        // Game Tuner alone owns Performance-mode downscale. Game Mode never adds or changes it.
        val tunerDownscale = target == Mode.PERFORMANCE &&
            context.getSharedPreferences("performance_tuner_${gamePackage}", Context.MODE_PRIVATE)
                .getString("downscale", null)?.toFloatOrNull()?.let { it < 0.999f } == true
        val tunerFpsCap = context.getSharedPreferences("performance_tuner_${gamePackage}", Context.MODE_PRIVATE)
            .getString("game_fps_cap", "default") ?: "default"
        val displayMaximum = runCatching { DisplayController.supportedRefreshRates(context) }
            .getOrDefault(emptyList()).filter { it > 0f }.maxOrNull()?.toInt()
        val allowedFps = when {
            displayMaximum == null -> emptyList()
            displayMaximum >= 120 -> listOf(120, 60, 40, 30)
            displayMaximum >= 90 -> listOf(90, 45, 30)
            else -> listOf(60, 30)
        }
        val maximumFpsTarget = allowedFps.firstOrNull()
        val performanceFpsTarget = when (tunerFpsCap.trim().lowercase()) {
            "0", "disable" -> 0
            "default" -> maximumFpsTarget ?: 0
            else -> tunerFpsCap.toIntOrNull()?.takeIf { it in allowedFps }?.let { requested ->
                if (displayMaximum == null || requested <= displayMaximum) requested else maximumFpsTarget ?: 0
            } ?: (maximumFpsTarget ?: 0)
        }
        val updated = mergeGameOverlay(
            original,
            target,
            preserveTunerDownscale = tunerDownscale,
            performanceFpsTarget = performanceFpsTarget
        )
        val write = writeGameOverlayValue(gamePackage, updated)
        if (!write.ok) return GameInterventionResult(false, warnings = listOf("Game Overlay gagal ditulis: ${write.reason ?: write.output}"))

        val readBack = ShizukuOnlyExecutor.execute("device_config get game_overlay ${gamePackage}")
        if (!readBack.ok || readBack.output.trim() != updated) {
            writeGameOverlayValue(gamePackage, original)
            return GameInterventionResult(false, warnings = listOf("Game Overlay tidak cocok saat dibaca ulang; perubahan dibatalkan."))
        }
        try { Thread.sleep(180L) } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            writeGameOverlayValue(gamePackage, original)
            return GameInterventionResult(false, warnings = listOf("Penerapan GameManager dibatalkan karena proses terinterupsi."))
        }

        val modeName = if (target == Mode.PERFORMANCE) "performance" else "battery"
        val mode = ShizukuOnlyExecutor.execute("cmd game mode ${modeName} ${gamePackage}")
        if (!mode.ok) {
            writeGameOverlayValue(gamePackage, original)
            ShizukuOnlyExecutor.execute("cmd game mode standard ${gamePackage}")
            return GameInterventionResult(false, warnings = listOf("Android menolak GameManager mode ${modeName}: ${mode.reason ?: mode.output}. Konfigurasi awal dipulihkan."))
        }
        val finalRead = ShizukuOnlyExecutor.execute("device_config get game_overlay ${gamePackage}")
        if (!finalRead.ok || finalRead.output.trim() != updated) {
            writeGameOverlayValue(gamePackage, original)
            ShizukuOnlyExecutor.execute("cmd game mode standard ${gamePackage}")
            return GameInterventionResult(false, warnings = listOf("GameManager menerima perintah tetapi konfigurasi tidak bertahan saat verifikasi; perubahan dibatalkan."))
        }

        val applied = mutableListOf<String>()
        if (target == Mode.PERFORMANCE) {
            applied.add("Android GameManager PERFORMANCE · ${gamePackage}")
            applied.add(if (performanceFpsTarget == 0) "FPS intervention default · Game Tuner cap disabled/default" else "FPS cap ${performanceFpsTarget} FPS · refresh rate maksimum / Game Tuner")
            if (tunerDownscale) applied.add("Downscale tetap dikelola Game Tuner · tidak diubah Game Mode")
        } else {
            applied.add("Android GameManager BATTERY · ${gamePackage}")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) applied.add("Game FPS target 60 · jika didukung game/ROM")
        }
        return GameInterventionResult(true, applied, emptyList())
    }

    /** Writes FPS intervention only. Downscale is exclusively owned by Game Tuner. */
    private fun mergeGameOverlay(
        existingRaw: String,
        target: Mode,
        preserveTunerDownscale: Boolean,
        performanceFpsTarget: Int
    ): String {
        val segments = existingRaw.trim().takeUnless { it.isBlank() || it == "null" }
            ?.split(':')?.filter { it.isNotBlank() }?.toMutableList() ?: mutableListOf()
        val modeId = if (target == Mode.PERFORMANCE) "2" else "3"
        val index = segments.indexOfFirst { segment ->
            segment.split(',').any { token ->
                token.substringBefore('=').trim() == "mode" && token.substringAfter('=', "").trim() == modeId
            }
        }
        val values = linkedMapOf<String, String>()
        if (index >= 0) {
            segments[index].split(',').forEach { token ->
                val key = token.substringBefore('=').trim()
                val value = token.substringAfter('=', "").trim()
                if (key.isNotBlank() && value.isNotBlank()) values[key] = value
            }
        }
        values["mode"] = modeId
        if (!preserveTunerDownscale) values.remove("downscaleFactor")
        if (target == Mode.PERFORMANCE) values["fps"] = performanceFpsTarget.toString()
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) values["fps"] = "60"
        val replacement = values.entries.joinToString(",") { "${it.key}=${it.value}" }
        if (index >= 0) segments[index] = replacement else segments.add(replacement)
        return segments.joinToString(":")
    }

    private fun applyGameStandbyPolicies(
        prefs: SharedPreferences,
        gamePackage: String,
        applied: MutableList<String>,
        warnings: MutableList<String>
    ) {
        if (prefs.getBoolean(SNAPSHOT_DOZE_READY, false)) {
            val add = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist +${gamePackage}")
            val read = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
            if (add.ok && read.ok && containsExactPackage(read.output, gamePackage)) applied.add("Doze Whitelist · game dikecualikan dari idle")
            else warnings.add("Doze whitelist gagal diterapkan/diverifikasi: ${add.reason ?: read.reason ?: read.output}")
        } else warnings.add("Doze whitelist dilewati karena baseline awal tidak berhasil dicadangkan.")

        if (prefs.getBoolean(SNAPSHOT_INACTIVE_READY, false)) {
            val set = ShizukuOnlyExecutor.execute("am set-inactive ${gamePackage} false")
            val read = ShizukuOnlyExecutor.execute("am get-inactive ${gamePackage}")
            if (set.ok && read.ok && parseInactiveFlag(read.output.trim()) == false) applied.add("App Standby Active · inactive=false")
            else warnings.add("App Standby Active gagal diterapkan/diverifikasi: ${set.reason ?: read.reason ?: read.output}")
        } else warnings.add("App Standby Active dilewati karena baseline inactive tidak tersedia.")

        if (prefs.getBoolean(SNAPSHOT_STANDBY_READY, false)) {
            val set = ShizukuOnlyExecutor.execute("am set-standby-bucket ${gamePackage} active")
            val read = ShizukuOnlyExecutor.execute("am get-standby-bucket ${gamePackage}")
            val actual = read.output.trim().lineSequence().lastOrNull()?.trim()?.substringBefore(' ')?.lowercase()
            if (set.ok && read.ok && normalizeStandbyBucket(actual) == "active") applied.add("Standby Bucket · ACTIVE")
            else warnings.add("Standby Bucket ACTIVE gagal diterapkan/diverifikasi: ${set.reason ?: read.reason ?: read.output}")
        } else warnings.add("Standby Bucket dilewati karena baseline bucket tidak tersedia.")
    }

    private fun restoreGameStandbyPolicies(prefs: SharedPreferences, gamePackage: String, warnings: MutableList<String>) {
        if (prefs.getBoolean(SNAPSHOT_DOZE_READY, false)) {
            val shouldWhitelist = prefs.getBoolean(SNAPSHOT_DOZE_WHITELISTED, false)
            val set = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist ${if (shouldWhitelist) "+" else "-"}${gamePackage}")
            val read = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
            val actual = read.ok && containsExactPackage(read.output, gamePackage)
            if (!set.ok || !read.ok || actual != shouldWhitelist) warnings.add("Doze whitelist asli gagal dipulihkan untuk ${gamePackage}.")
        }
        if (prefs.getBoolean(SNAPSHOT_INACTIVE_READY, false)) {
            val original = prefs.getString(SNAPSHOT_INACTIVE, null)
            if (original == "true" || original == "false") {
                val set = ShizukuOnlyExecutor.execute("am set-inactive ${gamePackage} ${original}")
                val read = ShizukuOnlyExecutor.execute("am get-inactive ${gamePackage}")
                if (!set.ok || !read.ok || parseInactiveFlag(read.output.trim()) != (original == "true")) warnings.add("App inactive asli gagal dipulihkan untuk ${gamePackage}.")
            }
        }
        if (prefs.getBoolean(SNAPSHOT_STANDBY_READY, false)) {
            val original = normalizeStandbyBucket(prefs.getString(SNAPSHOT_STANDBY_BUCKET, null))
            if (original != null) {
                val set = ShizukuOnlyExecutor.execute("am set-standby-bucket ${gamePackage} ${original}")
                val read = ShizukuOnlyExecutor.execute("am get-standby-bucket ${gamePackage}")
                val actual = read.output.trim().lineSequence().lastOrNull()?.trim()?.substringBefore(' ')?.lowercase()
                if (!set.ok || !read.ok || normalizeStandbyBucket(actual) != original) warnings.add("Standby bucket asli gagal dipulihkan untuk ${gamePackage}.")
            }
        }
    }

    private fun parseInactiveFlag(raw: String): Boolean? {
        val value = Regex("""(?i)(?:Idle\s*=\s*)?(true|false)\s*$""")
            .find(raw.trim())?.groupValues?.get(1) ?: return null
        return value.equals("true", ignoreCase = true)
    }

    private fun normalizeStandbyBucket(raw: String?): String? = when (raw?.trim()?.lowercase()?.substringBefore(' ')) {
        "10", "active" -> "active"
        "20", "working_set", "working-set" -> "working_set"
        "30", "frequent" -> "frequent"
        "40", "rare" -> "rare"
        "45", "restricted" -> "restricted"
        "50", "never" -> "never"
        else -> null
    }

    private fun containsExactPackage(output: String, packageName: String): Boolean =
        Regex("(?<![A-Za-z0-9_.])${Regex.escape(packageName)}(?![A-Za-z0-9_.])").containsMatchIn(output)

    private fun clearOwnedThermalStatusOverride(prefs: SharedPreferences): String {
        if (!prefs.getBoolean(THERMAL_OVERRIDE_OWNED, false)) {
            return "Thermal protection tetap dikelola Android/OEM; status suhu tidak dioverride."
        }
        val reset = ShizukuOnlyExecutor.execute("cmd thermalservice reset")
        val state = ShizukuOnlyExecutor.execute("dumpsys thermalservice")
        val stillOverridden = state.ok &&
            Regex("""(?i)IsStatusOverride\s*:\s*true""").containsMatchIn(state.output)
        if (reset.ok && state.ok && !stillOverridden) {
            prefs.edit().remove(THERMAL_OVERRIDE_OWNED).apply()
            return "Override thermal lama milik CubeReactor dibersihkan; proteksi thermal OEM kembali memegang kendali."
        }
        return "Override thermal lama belum dapat diverifikasi pulih; proteksi suhu tidak akan ditimpa tweak baru."
    }

    private fun writeGameOverlayValue(gamePackage: String, value: String): ShizukuOnlyExecutor.Result {
        val safePackage = ShellSafety.sanitizedPackageNameOrNull(gamePackage)
            ?: return ShizukuOnlyExecutor.Result(false, "", "Package game tidak valid.")
        return if (value.trim().isBlank() || value.trim() == "null") {
            ShizukuOnlyExecutor.execute("device_config delete game_overlay ${safePackage}")
        } else {
            ShizukuOnlyExecutor.execute("device_config put game_overlay ${safePackage} '${value}'")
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
