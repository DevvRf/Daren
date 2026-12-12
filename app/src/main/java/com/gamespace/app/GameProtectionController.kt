package com.gamespace.app

import android.content.Context

/** User-controlled background protections for CubeReactor itself. */
object GameProtectionController {
    enum class Feature(val key: String, val title: String) {
        DOZE_WHITELIST("doze_whitelist", "Doze Whitelist"),
        STANDBY_ACTIVE("standby_active", "Standby ACTIVE"),
        BACKGROUND_EXECUTION("background_execution", "Background Execution")
    }

    data class Result(val success: Boolean, val message: String)

    private const val PREFS = "gamesuite_app_protection"
    private const val AUTO_START_BOOT = "auto_start_on_boot"
    private const val RESTART_TASK_REMOVED = "restart_on_task_removed"

    fun isAutoStartOnBootEnabled(context: Context) = prefs(context).getBoolean(AUTO_START_BOOT, false)
    fun setAutoStartOnBootEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(AUTO_START_BOOT, enabled).apply()
    }
    fun isRestartOnTaskRemovedEnabled(context: Context) = prefs(context).getBoolean(RESTART_TASK_REMOVED, false)
    fun setRestartOnTaskRemovedEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(RESTART_TASK_REMOVED, enabled).apply()
    }
    fun isFeatureEnabled(context: Context, feature: Feature) =
        prefs(context).getBoolean("enabled_" + feature.key, false)
    fun anyFeatureEnabled(context: Context) = Feature.values().any { isFeatureEnabled(context, it) }
    fun allFeaturesEnabled(context: Context) = Feature.values().all { isFeatureEnabled(context, it) }

    @Synchronized
    fun setFeatureEnabled(context: Context, feature: Feature, enabled: Boolean): Result {
        val ready = requireShizukuShell()
        if (!ready.success) return ready
        val p = prefs(context)
        val pkg = context.packageName
        if (enabled) {
            if (!p.getBoolean("enabled_" + feature.key, false) && !captureBaseline(p, feature, pkg)) {
                return Result(false, "Baseline " + feature.title + " gagal dibaca; perubahan tidak diterapkan.")
            }
            val applied = applyFeature(feature, pkg)
            if (applied.success) {
                p.edit().putBoolean("enabled_" + feature.key, true).apply()
            } else {
                val rollback = restoreFeature(p, feature, pkg)
                if (rollback.success) {
                    p.edit().remove(feature.key + "_ready")
                        .remove(feature.key + "_baseline_a")
                        .remove(feature.key + "_baseline_b")
                        .apply()
                } else {
                    p.edit().putBoolean(feature.key + "_recovery_pending", true).apply()
                }
                return Result(false, applied.message + " Rollback: " + rollback.message)
            }
            return applied
        }
        if (!p.getBoolean("enabled_" + feature.key, false) &&
            !p.getBoolean(feature.key + "_recovery_pending", false)
        ) return Result(true, feature.title + " sudah nonaktif.")
        val restored = restoreFeature(p, feature, pkg)
        if (restored.success) {
            val prefix = feature.key
            p.edit().remove("enabled_" + prefix).remove(prefix + "_ready")
                .remove(prefix + "_recovery_pending")
                .remove(prefix + "_baseline_a").remove(prefix + "_baseline_b").apply()
        }
        return restored
    }

    @Synchronized
    fun setAllFeaturesEnabled(context: Context, enabled: Boolean): Result {
        val results = Feature.values().map { setFeatureEnabled(context, it, enabled) }
        val failed = results.filterNot { it.success }
        return if (failed.isEmpty()) {
            Result(true, if (enabled) "Self Protection aktif; semua kebijakan terverifikasi."
            else "Self Protection nonaktif; nilai awal berhasil dipulihkan.")
        } else Result(false, results.joinToString(" ") { it.message })
    }

    /** Rechecks only protections the user enabled and repairs any drift. */
    @Synchronized
    fun repairEnabledFeatures(context: Context): List<String> {
        val p = prefs(context)
        val hasPendingRollback = Feature.values().any {
            p.getBoolean(it.key + "_recovery_pending", false)
        }
        if ((!anyFeatureEnabled(context) && !hasPendingRollback) || !requireShizukuShell().success) {
            return emptyList()
        }
        val repaired = mutableListOf<String>()
        Feature.values().forEach { feature ->
            if (p.getBoolean(feature.key + "_recovery_pending", false)) {
                val rollback = restoreFeature(p, feature, context.packageName)
                if (rollback.success) {
                    p.edit().remove(feature.key + "_recovery_pending").remove(feature.key + "_ready")
                        .remove(feature.key + "_baseline_a").remove(feature.key + "_baseline_b").apply()
                    repaired.add(feature.title + " rollback")
                } else android.util.Log.w("GameSuiteProtection", "Rollback " + feature.key + " failed: " + rollback.message)
                return@forEach
            }
            if (!isFeatureEnabled(context, feature)) return@forEach
            if (readFeatureActive(feature, context.packageName) == false) {
                val result = applyFeature(feature, context.packageName)
                if (result.success) repaired.add(feature.title)
                else android.util.Log.w("GameSuiteProtection", "Repair " + feature.key + " failed: " + result.message)
            }
        }
        return repaired
    }

    private fun captureBaseline(
        p: android.content.SharedPreferences,
        feature: Feature,
        pkg: String
    ): Boolean {
        val prefix = feature.key
        if (p.getBoolean(prefix + "_ready", false)) return true
        val editor = p.edit()
        when (feature) {
            Feature.DOZE_WHITELIST -> {
                val read = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
                if (!read.ok) return false
                editor.putBoolean(prefix + "_baseline_a", containsExactPackage(read.output, pkg))
            }
            Feature.STANDBY_ACTIVE -> {
                val inactive = ShizukuOnlyExecutor.execute("am get-inactive " + pkg)
                val bucket = ShizukuOnlyExecutor.execute("am get-standby-bucket " + pkg)
                val inactiveValue = parseInactive(inactive.output)
                val bucketValue = parseBucket(bucket.output)
                if (!inactive.ok || !bucket.ok || inactiveValue == null || bucketValue == null) return false
                editor.putString(prefix + "_baseline_a", inactiveValue.toString())
                    .putString(prefix + "_baseline_b", bucketValue)
            }
            Feature.BACKGROUND_EXECUTION -> {
                val read = ShizukuOnlyExecutor.execute("cmd appops get " + pkg + " RUN_ANY_IN_BACKGROUND")
                val mode = if (read.ok) parseAppOp(read.output)
                    ?: if (read.output.contains("No operations", true)) "default" else null else null
                if (mode == null) return false
                editor.putString(prefix + "_baseline_a", mode)
            }
        }
        editor.putBoolean(prefix + "_ready", true).apply()
        return true
    }

    private fun applyFeature(feature: Feature, pkg: String): Result = when (feature) {
        Feature.DOZE_WHITELIST -> {
            val set = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist +" + pkg)
            val read = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
            val ok = set.ok && read.ok && containsExactPackage(read.output, pkg)
            Result(ok, if (ok) "Doze Whitelist aktif dan terverifikasi."
            else "Doze Whitelist ditolak/tidak terverifikasi: " + (set.reason ?: read.reason ?: read.output))
        }
        Feature.STANDBY_ACTIVE -> {
            val inactiveSet = ShizukuOnlyExecutor.execute("am set-inactive " + pkg + " false")
            val bucketSet = ShizukuOnlyExecutor.execute("am set-standby-bucket " + pkg + " active")
            val inactiveRead = ShizukuOnlyExecutor.execute("am get-inactive " + pkg)
            val bucketRead = ShizukuOnlyExecutor.execute("am get-standby-bucket " + pkg)
            val ok = inactiveSet.ok && bucketSet.ok && inactiveRead.ok && bucketRead.ok &&
                parseInactive(inactiveRead.output) == false && parseBucket(bucketRead.output) == "active"
            Result(ok, if (ok) "Standby ACTIVE terverifikasi (inactive=false, bucket=active)."
            else "Standby ACTIVE ditolak/tidak terverifikasi: " + (inactiveSet.reason ?: bucketSet.reason ?: inactiveRead.reason ?: bucketRead.output))
        }
        Feature.BACKGROUND_EXECUTION -> {
            val set = ShizukuOnlyExecutor.execute("cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow")
            val read = ShizukuOnlyExecutor.execute("cmd appops get " + pkg + " RUN_ANY_IN_BACKGROUND")
            val ok = set.ok && read.ok && parseAppOp(read.output) == "allow"
            Result(ok, if (ok) "Background Execution diizinkan dan terverifikasi."
            else "Background Execution ditolak/tidak terverifikasi: " + (set.reason ?: read.reason ?: read.output))
        }
    }

    private fun restoreFeature(
        p: android.content.SharedPreferences,
        feature: Feature,
        pkg: String
    ): Result {
        val prefix = feature.key
        if (!p.getBoolean(prefix + "_ready", false)) {
            return Result(false, "Baseline " + feature.title + " tidak tersedia; nilai awal tidak akan ditebak.")
        }
        return when (feature) {
            Feature.DOZE_WHITELIST -> {
                val original = p.getBoolean(prefix + "_baseline_a", false)
                val set = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist " + (if (original) "+" else "-") + pkg)
                val read = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
                val ok = set.ok && read.ok && containsExactPackage(read.output, pkg) == original
                Result(ok, if (ok) "Doze Whitelist dikembalikan ke nilai awal." else "Nilai awal Doze Whitelist gagal diverifikasi.")
            }
            Feature.STANDBY_ACTIVE -> {
                val inactive = p.getString(prefix + "_baseline_a", null)
                val bucket = p.getString(prefix + "_baseline_b", null)
                if (inactive !in listOf("true", "false") || bucket == null) {
                    return Result(false, "Baseline Standby tidak lengkap; pemulihan dibatalkan.")
                }
                val setInactive = ShizukuOnlyExecutor.execute("am set-inactive " + pkg + " " + inactive)
                val setBucket = ShizukuOnlyExecutor.execute("am set-standby-bucket " + pkg + " " + bucket)
                val readInactive = ShizukuOnlyExecutor.execute("am get-inactive " + pkg)
                val readBucket = ShizukuOnlyExecutor.execute("am get-standby-bucket " + pkg)
                val ok = setInactive.ok && setBucket.ok && readInactive.ok && readBucket.ok &&
                    parseInactive(readInactive.output)?.toString() == inactive && parseBucket(readBucket.output) == bucket
                Result(ok, if (ok) "Standby dikembalikan ke nilai awal." else "Nilai awal Standby gagal diverifikasi.")
            }
            Feature.BACKGROUND_EXECUTION -> {
                val original = p.getString(prefix + "_baseline_a", null)
                    ?: return Result(false, "Baseline Background Execution tidak tersedia.")
                val set = ShizukuOnlyExecutor.execute("cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND " + original)
                val read = ShizukuOnlyExecutor.execute("cmd appops get " + pkg + " RUN_ANY_IN_BACKGROUND")
                val ok = set.ok && read.ok && parseAppOp(read.output) == original
                Result(ok, if (ok) "Background Execution dikembalikan ke nilai awal." else "Nilai awal Background Execution gagal diverifikasi.")
            }
        }
    }

    private fun readFeatureActive(feature: Feature, pkg: String): Boolean? = when (feature) {
        Feature.DOZE_WHITELIST -> {
            val read = ShizukuOnlyExecutor.execute("cmd deviceidle whitelist")
            if (read.ok) containsExactPackage(read.output, pkg) else null
        }
        Feature.STANDBY_ACTIVE -> {
            val inactive = ShizukuOnlyExecutor.execute("am get-inactive " + pkg)
            val bucket = ShizukuOnlyExecutor.execute("am get-standby-bucket " + pkg)
            if (!inactive.ok || !bucket.ok) null
            else parseInactive(inactive.output) == false && parseBucket(bucket.output) == "active"
        }
        Feature.BACKGROUND_EXECUTION -> {
            val read = ShizukuOnlyExecutor.execute("cmd appops get " + pkg + " RUN_ANY_IN_BACKGROUND")
            if (read.ok) parseAppOp(read.output)?.equals("allow", true) else null
        }
    }

    private fun requireShizukuShell(): Result {
        if (!ShizukuManager.hasPermission()) return Result(false, "Shizuku belum READY atau izin CubeReactor belum diberikan.")
        val uid = ShizukuOnlyExecutor.execute("id -u")
        return if (uid.ok && uid.output.trim() == "2000") Result(true, "Shizuku shell siap.")
        else Result(false, "Self Protection membutuhkan Shizuku UID shell 2000. Root fallback tidak digunakan.")
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun containsExactPackage(output: String, pkg: String) =
        Regex("(?<![A-Za-z0-9_.])" + Regex.escape(pkg) + "(?![A-Za-z0-9_.])").containsMatchIn(output)

    private fun parseInactive(output: String): Boolean? =
        Regex("(?i)(?:Idle\\s*=\\s*)?(true|false)\\s*$")
            .find(output.trim())?.groupValues?.getOrNull(1)?.equals("true", true)

    private fun parseBucket(output: String): String? {
        val token = Regex("(?i)\\b(active|working_set|working-set|frequent|rare|restricted|never|10|20|30|40|45|50)\\b")
            .findAll(output).lastOrNull()?.groupValues?.getOrNull(1)?.lowercase() ?: return null
        return when (token) {
            "10", "active" -> "active"
            "20", "working_set", "working-set" -> "working_set"
            "30", "frequent" -> "frequent"
            "40", "rare" -> "rare"
            "45", "restricted" -> "restricted"
            "50", "never" -> "never"
            else -> null
        }
    }

    private fun parseAppOp(output: String): String? =
        Regex("(?im)^\\s*RUN_ANY_IN_BACKGROUND\\s*:\\s*(allow|ignore|deny|default|foreground|errored|prompt)\\b")
            .find(output)?.groupValues?.getOrNull(1)?.lowercase()
}
