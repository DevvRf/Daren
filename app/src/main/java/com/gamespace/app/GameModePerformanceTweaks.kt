package com.gamespace.app

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build

/**
 * Six additional, reversible Performance-only tweaks.
 * Every shell change is read back before it is reported as applied.
 */
object GameModePerformanceTweaks {
    private const val PREFS = "gamesuite_performance_extra_tweaks"
    private const val READY = "snapshot_ready"
    private const val PACKAGE = "snapshot_package"
    private const val UID = "snapshot_uid"
    private const val DYNAMIC_POWER_READY = "dynamic_power_ready"
    private const val DYNAMIC_POWER_VALUE = "dynamic_power_value"
    private const val DATA_SAVER_READY = "data_saver_ready"
    private const val DATA_SAVER_VALUE = "data_saver_value"
    private const val APP_IDLE_READY = "app_idle_ready"
    private const val APP_IDLE_VALUE = "app_idle_value"
    private const val APP_OP_READY = "app_op_ready"
    private const val APP_OP_VALUE = "app_op_value"
    private const val HIBERNATION_READY = "hibernation_ready"
    private const val HIBERNATION_VALUE = "hibernation_value"
    private const val APP_OP = "RUN_ANY_IN_BACKGROUND"
    private const val WIFI_LOCK_TAG = "GameSuite:PerformanceLowLatency"

    @Volatile
    private var wifiLock: WifiManager.WifiLock? = null

    fun apply(
        context: Context,
        gamePackage: String?,
        applied: MutableList<String>,
        warnings: MutableList<String>
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedPackage = prefs.getString(PACKAGE, null)
        if (prefs.getBoolean(READY, false) && savedPackage != gamePackage) {
            restore(context, warnings)
            if (prefs.getBoolean(READY, false)) {
                warnings.add("Enam tweak tambahan belum dipulihkan dari game sebelumnya; perubahan baru dilewati.")
                return
            }
        }

        if (!prefs.getBoolean(READY, false)) {
            capture(gamePackage, prefs, warnings)
        }

        if (prefs.getBoolean(DYNAMIC_POWER_READY, false)) {
            val write = ShizukuOnlyExecutor.execute("settings put global dynamic_power_savings_enabled 0")
            val read = ShizukuOnlyExecutor.execute("settings get global dynamic_power_savings_enabled")
            if (write.ok && read.ok && read.output.trim() == "0") {
                applied.add("Adaptive Power Saver OFF · pemicu hemat daya adaptif dinonaktifkan dan diverifikasi")
            } else {
                warnings.add("Adaptive Power Saver tidak dapat dimatikan/diverifikasi pada ROM ini.")
            }
        } else {
            warnings.add("Adaptive Power Saver dilewati karena nilai awal tidak berhasil dibaca.")
        }

        applyWifiLowLatency(context, applied, warnings)

        if (gamePackage.isNullOrBlank()) {
            warnings.add("Empat tweak tambahan berbasis game dilewati karena package game aktif tidak terdeteksi.")
            return
        }

        val uid = prefs.getInt(UID, -1)
        if (uid <= 0) {
            warnings.add("Tweak berbasis UID dilewati karena UID game tidak berhasil dibaca.")
        } else {
            applyUidWhitelist(
                prefs, uid, "restrict-background-whitelist", DATA_SAVER_READY,
                "Game Data Saver Allowlist",
                "game dikecualikan dari pembatasan data latar", applied, warnings
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                applyUidWhitelist(
                    prefs, uid, "app-idle-whitelist", APP_IDLE_READY,
                    "Temporary App Idle Allowlist",
                    "game dikecualikan dari pembatasan idle UID selama allowlist berlaku", applied, warnings
                )
            } else {
                warnings.add("Temporary App Idle Allowlist memerlukan Android 11 atau lebih baru.")
            }
        }

        if (prefs.getBoolean(APP_OP_READY, false)) {
            val set = ShizukuOnlyExecutor.execute("cmd appops set " + gamePackage + " " + APP_OP + " allow")
            val read = ShizukuOnlyExecutor.execute("cmd appops get " + gamePackage + " " + APP_OP)
            if (set.ok && read.ok && parseAppOpMode(read.output) == "allow") {
                applied.add("Background Execution AppOp · RUN_ANY_IN_BACKGROUND=allow")
            } else {
                warnings.add("Background Execution AppOp tidak dapat diubah/diverifikasi: " + (set.reason ?: read.reason ?: read.output))
            }
        } else {
            warnings.add("Background Execution AppOp dilewati karena mode asli tidak berhasil dicadangkan.")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && prefs.getBoolean(HIBERNATION_READY, false)) {
            val set = ShizukuOnlyExecutor.execute("cmd app_hibernation set-state " + gamePackage + " false")
            val read = ShizukuOnlyExecutor.execute("cmd app_hibernation get-state " + gamePackage)
            if (set.ok && read.ok && parseBoolean(read.output) == false) {
                applied.add("App Hibernation OFF · game tidak masuk status hibernasi")
            } else {
                warnings.add("App Hibernation OFF ditolak/tidak terverifikasi: " + (set.reason ?: read.reason ?: read.output))
            }
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            warnings.add("App Hibernation OFF memerlukan Android 12 atau lebih baru.")
        } else {
            warnings.add("App Hibernation OFF dilewati karena status asli tidak berhasil dicadangkan.")
        }
    }

    private fun capture(
        gamePackage: String?,
        prefs: android.content.SharedPreferences,
        warnings: MutableList<String>
    ) {
        val editor = prefs.edit()
            .putString(PACKAGE, gamePackage)
            .putBoolean(DYNAMIC_POWER_READY, false)
            .putBoolean(DATA_SAVER_READY, false)
            .putBoolean(APP_IDLE_READY, false)
            .putBoolean(APP_OP_READY, false)
            .putBoolean(HIBERNATION_READY, false)

        val dynamicPower = ShizukuOnlyExecutor.execute("settings get global dynamic_power_savings_enabled")
        if (dynamicPower.ok) {
            editor.putBoolean(DYNAMIC_POWER_READY, true)
                .putString(DYNAMIC_POWER_VALUE, dynamicPower.output.trim().ifBlank { "null" })
        } else {
            warnings.add("Baseline Adaptive Power Saver tidak dapat dibaca.")
        }

        if (!gamePackage.isNullOrBlank()) {
            val uidResult = ShizukuOnlyExecutor.execute("cmd package list packages -U " + gamePackage)
            val uid = Regex("""uid:(\d+)""").find(uidResult.output)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (uidResult.ok && uid != null && uid > 0) {
                editor.putInt(UID, uid)

                val dataList = ShizukuOnlyExecutor.execute("cmd netpolicy list restrict-background-whitelist")
                if (dataList.ok) {
                    editor.putBoolean(DATA_SAVER_READY, true)
                        .putBoolean(DATA_SAVER_VALUE, containsUid(dataList.output, uid))
                } else warnings.add("Baseline Data Saver allowlist tidak dapat dibaca.")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val idleList = ShizukuOnlyExecutor.execute("cmd netpolicy list app-idle-whitelist")
                    if (idleList.ok) {
                        editor.putBoolean(APP_IDLE_READY, true)
                            .putBoolean(APP_IDLE_VALUE, containsUid(idleList.output, uid))
                    } else warnings.add("Baseline App Idle allowlist tidak dapat dibaca.")
                }
            } else {
                editor.remove(UID)
                warnings.add("UID game tidak dapat dideteksi untuk pengecualian jaringan/idle.")
            }

            val appOp = ShizukuOnlyExecutor.execute("cmd appops get " + gamePackage + " " + APP_OP)
            val appOpValue = if (appOp.ok) parseAppOpMode(appOp.output)
                ?: if (appOp.output.contains("No operations", true)) "default" else null else null
            if (appOpValue != null) {
                editor.putBoolean(APP_OP_READY, true).putString(APP_OP_VALUE, appOpValue)
            } else warnings.add("Baseline AppOps RUN_ANY_IN_BACKGROUND tidak dapat dibaca.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val hibernation = ShizukuOnlyExecutor.execute("cmd app_hibernation get-state " + gamePackage)
                val hibernationValue = if (hibernation.ok) parseBoolean(hibernation.output) else null
                if (hibernationValue != null) {
                    editor.putBoolean(HIBERNATION_READY, true)
                        .putBoolean(HIBERNATION_VALUE, hibernationValue)
                } else warnings.add("Baseline App Hibernation tidak dapat dibaca.")
            }
        } else {
            editor.remove(UID)
            warnings.add("Package game tidak terdeteksi saat mengambil baseline tweak tambahan.")
        }

        editor.putBoolean(READY, true).apply()
    }

    private fun applyWifiLowLatency(
        context: Context,
        applied: MutableList<String>,
        warnings: MutableList<String>
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            warnings.add("Wi-Fi Low Latency memerlukan Android 10 atau lebih baru.")
            return
        }
        val held = runCatching {
            synchronized(this) {
                val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    ?: return@synchronized false
                val activeLock = wifiLock ?: wifi.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY,
                    WIFI_LOCK_TAG
                ).also {
                    it.setReferenceCounted(false)
                    wifiLock = it
                }
                if (!activeLock.isHeld) activeLock.acquire()
                activeLock.isHeld
            }
        }.getOrDefault(false)
        if (held) {
            applied.add("Wi-Fi Low Latency Lock · prioritas latensi Wi-Fi diminta (Wi-Fi tersambung, layar menyala, CubeReactor foreground)")
        } else {
            warnings.add("Wi-Fi Low Latency Lock tidak didukung/ditolak oleh Wi-Fi service.")
        }
    }

    private fun applyUidWhitelist(
        prefs: android.content.SharedPreferences,
        uid: Int,
        listType: String,
        readyKey: String,
        label: String,
        description: String,
        applied: MutableList<String>,
        warnings: MutableList<String>
    ) {
        if (!prefs.getBoolean(readyKey, false)) {
            warnings.add(label + " dilewati karena baseline awal tidak berhasil dicadangkan.")
            return
        }
        val list = ShizukuOnlyExecutor.execute("cmd netpolicy list " + listType)
        if (!list.ok) {
            warnings.add(label + " gagal dibaca sebelum perubahan.")
            return
        }
        val already = containsUid(list.output, uid)
        if (!already) ShizukuOnlyExecutor.execute("cmd netpolicy add " + listType + " " + uid)
        val verify = ShizukuOnlyExecutor.execute("cmd netpolicy list " + listType)
        if (verify.ok && containsUid(verify.output, uid)) {
            applied.add(label + " · " + description)
        } else {
            warnings.add(label + " ditolak/tidak terverifikasi.")
        }
    }

    /** Checks Singularity-owned shell tweaks without changing their stored baseline. */
    fun hasActiveDrift(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // No snapshot means no extra tweak from this module was successfully claimed as active.
        if (!prefs.getBoolean(READY, false)) return false

        if (prefs.getBoolean(DYNAMIC_POWER_READY, false)) {
            val dynamic = ShizukuOnlyExecutor.execute("settings get global dynamic_power_savings_enabled")
            if (dynamic.ok && dynamic.output.trim() != "0") return true
        }
        val uid = prefs.getInt(UID, -1)
        if (uid > 0) {
            if (prefs.getBoolean(DATA_SAVER_READY, false)) {
                val list = ShizukuOnlyExecutor.execute("cmd netpolicy list restrict-background-whitelist")
                if (list.ok && !containsUid(list.output, uid)) return true
            }
            if (prefs.getBoolean(APP_IDLE_READY, false)) {
                val list = ShizukuOnlyExecutor.execute("cmd netpolicy list app-idle-whitelist")
                if (list.ok && !containsUid(list.output, uid)) return true
            }
        }
        val pkg = prefs.getString(PACKAGE, null)
        if (!pkg.isNullOrBlank() && prefs.getBoolean(APP_OP_READY, false)) {
            val appOp = ShizukuOnlyExecutor.execute("cmd appops get " + pkg + " " + APP_OP)
            val actual = if (appOp.ok) parseAppOpMode(appOp.output) else null
            if (actual != null && actual != "allow") return true
        }
        if (!pkg.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            prefs.getBoolean(HIBERNATION_READY, false)
        ) {
            val state = ShizukuOnlyExecutor.execute("cmd app_hibernation get-state " + pkg)
            val actual = if (state.ok) parseBoolean(state.output) else null
            if (actual != null && actual) return true
        }
        // WifiLock is an ephemeral Android request, not a persistent tweak state.
        // Android may release it on Wi-Fi/radio or screen-state changes; treating that as
        // global drift causes the 30-second watchdog to restore and reapply every tweak.
        // Do not trigger a full profile transition for this transient lock condition.
        return false
    }

    fun restore(context: Context, warnings: MutableList<String>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        releaseWifiLock()
        if (!prefs.getBoolean(READY, false)) return

        var restored = true
        val originalDynamicPower = prefs.getString(DYNAMIC_POWER_VALUE, null)
        if (prefs.getBoolean(DYNAMIC_POWER_READY, false) && originalDynamicPower != null) {
            val write = if (originalDynamicPower == "null") {
                ShizukuOnlyExecutor.execute("settings delete global dynamic_power_savings_enabled")
            } else {
                ShizukuOnlyExecutor.execute("settings put global dynamic_power_savings_enabled " + originalDynamicPower)
            }
            val read = ShizukuOnlyExecutor.execute("settings get global dynamic_power_savings_enabled")
            val expected = originalDynamicPower
            val actual = read.output.trim().ifBlank { "null" }
            if (!write.ok || !read.ok || actual != expected) {
                restored = false
                warnings.add("Adaptive Power Saver awal gagal dipulihkan.")
            }
        }

        val uid = prefs.getInt(UID, -1)
        if (uid > 0) {
            if (prefs.getBoolean(DATA_SAVER_READY, false)) {
                restored = restoreUidWhitelist(
                    uid, "restrict-background-whitelist",
                    prefs.getBoolean(DATA_SAVER_VALUE, false),
                    "Data Saver allowlist", warnings
                ) && restored
            }
            if (prefs.getBoolean(APP_IDLE_READY, false)) {
                restored = restoreUidWhitelist(
                    uid, "app-idle-whitelist",
                    prefs.getBoolean(APP_IDLE_VALUE, false),
                    "App Idle allowlist", warnings
                ) && restored
            }
        }

        val pkg = prefs.getString(PACKAGE, null)
        if (!pkg.isNullOrBlank() && prefs.getBoolean(APP_OP_READY, false)) {
            val original = prefs.getString(APP_OP_VALUE, null)
            if (!original.isNullOrBlank()) {
                val set = ShizukuOnlyExecutor.execute("cmd appops set " + pkg + " " + APP_OP + " " + original)
                val read = ShizukuOnlyExecutor.execute("cmd appops get " + pkg + " " + APP_OP)
                if (!set.ok || !read.ok || parseAppOpMode(read.output) != original) {
                    restored = false
                    warnings.add("AppOps RUN_ANY_IN_BACKGROUND awal gagal dipulihkan.")
                }
            }
        }

        if (!pkg.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            prefs.getBoolean(HIBERNATION_READY, false)
        ) {
            val original = prefs.getBoolean(HIBERNATION_VALUE, false)
            val set = ShizukuOnlyExecutor.execute("cmd app_hibernation set-state " + pkg + " " + original)
            val read = ShizukuOnlyExecutor.execute("cmd app_hibernation get-state " + pkg)
            if (!set.ok || !read.ok || parseBoolean(read.output) != original) {
                restored = false
                warnings.add("Status App Hibernation awal gagal dipulihkan.")
            }
        }

        if (restored) prefs.edit().clear().apply()
    }

    private fun restoreUidWhitelist(
        uid: Int,
        listType: String,
        shouldBeWhitelisted: Boolean,
        label: String,
        warnings: MutableList<String>
    ): Boolean {
        val list = ShizukuOnlyExecutor.execute("cmd netpolicy list " + listType)
        if (!list.ok) {
            warnings.add(label + " gagal dibaca saat pemulihan.")
            return false
        }
        val already = containsUid(list.output, uid)
        if (already == shouldBeWhitelisted) return true
        val action = if (shouldBeWhitelisted) "add" else "remove"
        val set = ShizukuOnlyExecutor.execute("cmd netpolicy " + action + " " + listType + " " + uid)
        val verify = ShizukuOnlyExecutor.execute("cmd netpolicy list " + listType)
        val ok = set.ok && verify.ok && containsUid(verify.output, uid) == shouldBeWhitelisted
        if (!ok) warnings.add(label + " awal gagal dipulihkan.")
        return ok
    }

    private fun releaseWifiLock() {
        runCatching {
            synchronized(this) {
                val lock = wifiLock
                if (lock?.isHeld == true) lock.release()
                wifiLock = null
            }
        }
    }

    private fun containsUid(output: String, uid: Int): Boolean =
        Regex("""(?<!\d)""" + uid + """(?!\d)""").containsMatchIn(output)

    private fun parseAppOpMode(output: String): String? =
        Regex("""(?im)^\s*""" + APP_OP + """\s*:\s*(allow|ignore|deny|default|foreground|errored|prompt)\b""")
            .find(output)?.groupValues?.getOrNull(1)?.lowercase()

    private fun parseBoolean(output: String): Boolean? =
        Regex("""(?i)\b(true|false)\b""").find(output)?.groupValues?.getOrNull(1)
            ?.equals("true", true)
}
