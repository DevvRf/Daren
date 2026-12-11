package com.gamespace.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Real RAM cleanup. Uses ActivityManager on Android 13 and earlier, and an
 * explicitly requested Shizuku/root `am force-stop` on Android 14+ where the
 * public API cannot stop other apps. Never targets the active game, Game Suite,
 * the launcher, or system apps. Memory change is measured before and after.
 */
object RamCleaner {

    data class BackgroundApp(
        val packageName: String,
        val label: String,
        val estimatedMb: Long
    )

    data class CleanResult(
        val attemptedApps: Int,
        val availableBeforeMb: Long,
        val availableAfterMb: Long,
        val restrictedByAndroid: Boolean = false
    ) {
        val freedMb: Long get() = (availableAfterMb - availableBeforeMb).coerceAtLeast(0L)
    }

    /** Android 14+ limits killBackgroundProcesses() to the calling app itself. */
    fun isThirdPartyCleanupRestricted(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** Shizuku/root can provide an explicit shell stop on Android 14+ devices. */
    fun canCleanThirdPartyApps(): Boolean =
        !isThirdPartyCleanupRestricted() || PrivilegedExec.isAvailable()

    /** Game Mode is gated by Shizuku UID 2000; never use a root fallback here. */
    private fun canCleanThirdPartyAppsForGameMode(): Boolean =
        !isThirdPartyCleanupRestricted() || runCatching {
            val uid = ShizukuOnlyExecutor.execute("id -u")
            uid.ok && uid.output.trim() == "2000"
        }.getOrDefault(false)

    private fun memInfo(context: Context): ActivityManager.MemoryInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info
    }

    fun availableMb(context: Context): Long = memInfo(context).availMem / (1024 * 1024)

    /**
     * Lists background apps using real per-process memory reads
     * (Debug.MemoryInfo via ActivityManager), sorted by actual usage.
     * Only processes Android itself reports as backgrounded are included.
     */
    private fun protectedPackages(context: Context, extraProtected: Set<String> = emptySet()): Set<String> {
        val protected = mutableSetOf(
            context.packageName,
            "android",
            "com.android.systemui",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.phone",
            "com.android.providers.media",
            "com.android.providers.downloads"
        )

        protected.addAll(extraProtected)

        // Never offer the currently selected game for cleanup.
        val activeGamePackage = GameSessionManager.currentProfileId?.let { activeId ->
            GameProfileStore(context).loadAll().firstOrNull { it.id == activeId }?.packageName
        }
        activeGamePackage?.let(protected::add)

        // Keep every package registered as the device's Home/launcher app.
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        @Suppress("DEPRECATION")
        context.packageManager.queryIntentActivities(homeIntent, 0)
            .mapNotNullTo(protected) { it.activityInfo?.packageName }

        // The running foreground task is excluded by IMPORTANCE_CACHED filtering.
        // Game Mode additionally protects its exact active game package via extraProtected.
        return protected
    }

    private fun isSystemOrProtectedPackage(packageName: String, protected: Set<String>): Boolean {
        if (packageName in protected || packageName == "android") return true
        // Keep Android framework/UI packages out of the cleaner. This is deliberately
        // conservative: only ordinary third-party cached apps are candidates.
        return packageName.startsWith("com.android.") ||
            packageName.startsWith("com.miui.systemui") ||
            packageName.startsWith("com.miui.securitycenter")
    }

    fun listBackgroundApps(context: Context): List<BackgroundApp> =
        listBackgroundAppsInternal(context, emptySet(), shizukuOnly = false)

    private fun listBackgroundAppsInternal(
        context: Context,
        extraProtected: Set<String>,
        shizukuOnly: Boolean
    ): List<BackgroundApp> {
        if (shizukuOnly && !canCleanThirdPartyAppsForGameMode()) return emptyList()
        if (!shizukuOnly && !canCleanThirdPartyApps()) return emptyList()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pm = context.packageManager
        val protected = protectedPackages(context, extraProtected)
        val processes = am.runningAppProcesses ?: return emptyList()
        val backgroundProcesses = processes.filter {
            it.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED &&
                it.pkgList.isNotEmpty() &&
                it.pkgList.none { pkg -> isSystemOrProtectedPackage(pkg, protected) }
        }
        if (backgroundProcesses.isEmpty()) return emptyList()

        val pids = backgroundProcesses.map { it.pid }.toIntArray()
        val memInfos = try { am.getProcessMemoryInfo(pids) } catch (_: Exception) { null }

        return backgroundProcesses.mapIndexedNotNull { index, proc ->
            val pkg = proc.pkgList.firstOrNull() ?: return@mapIndexedNotNull null
            if (isSystemOrProtectedPackage(pkg, protected)) return@mapIndexedNotNull null
            val appInfo = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { null }
                ?: return@mapIndexedNotNull null
            // Exclude preinstalled/system packages even if they happen to be cached.
            if ((appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) {
                return@mapIndexedNotNull null
            }
            val label = try { pm.getApplicationLabel(appInfo).toString() } catch (_: Exception) { pkg }
            val mb = memInfos?.getOrNull(index)?.totalPss?.div(1024L) ?: 0L
            BackgroundApp(pkg, label, mb)
        }.distinctBy { it.packageName }.sortedByDescending { it.estimatedMb }
    }

    private fun stopBackground(
        context: Context,
        packageName: String,
        protected: Set<String>,
        shizukuOnly: Boolean = false
    ): Boolean {
        val safePackage = ShellSafety.sanitizedPackageNameOrNull(packageName) ?: return false
        if (safePackage != packageName || isSystemOrProtectedPackage(packageName, protected)) return false
        return try {
            if (isThirdPartyCleanupRestricted()) {
                val marker = "GAMESUITE_FORCE_STOP_OK:$safePackage"
                if (shizukuOnly) {
                    val result = ShizukuOnlyExecutor.execute("am force-stop $safePackage && echo $marker")
                    result.ok && result.output.contains(marker)
                } else {
                    if (!PrivilegedExec.isAvailable()) return false
                    PrivilegedExec.run("am force-stop $safePackage && echo $marker")?.contains(marker) == true
                }
            } else {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                am.killBackgroundProcesses(packageName)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Stops one explicitly selected, unprotected background app. */
    fun killBackground(context: Context, packageName: String): Boolean =
        stopBackground(context, packageName, protectedPackages(context))

    /**
     * Cleans every listed background app with the supported method for this OS,
     * then returns the REAL before/after available-memory difference.
     */
    fun cleanAllDetailed(context: Context): CleanResult {
        val before = availableMb(context)
        if (!canCleanThirdPartyApps()) {
            return CleanResult(0, before, before, restrictedByAndroid = true)
        }
        val candidates = listBackgroundApps(context)
        val protected = protectedPackages(context)
        val attempted = candidates.count { app -> stopBackground(context, app.packageName, protected) }
        // Give Android time to reclaim memory before reading the real post-cleanup value.
        try { Thread.sleep(450L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        val after = availableMb(context)
        return CleanResult(attempted, before, after)
    }

    /**
     * One automatic cleanup pass when Singularity is activated. Only cached third-party
     * applications are considered; the active game is explicitly protected. Android 14+
     * uses Shizuku UID 2000, never a root fallback. Repeated periodic force-stops are
     * intentionally avoided because Android should manage newly cached apps afterwards.
     */
    fun cleanAllForGameMode(context: Context, activeGamePackage: String): CleanResult {
        val before = availableMb(context)
        val safeGame = ShellSafety.sanitizedPackageNameOrNull(activeGamePackage)
        if (safeGame == null || !canCleanThirdPartyAppsForGameMode()) {
            return CleanResult(0, before, before, restrictedByAndroid = true)
        }
        val protectedExtra = setOf(safeGame)
        val candidates = listBackgroundAppsInternal(context, protectedExtra, shizukuOnly = true)
        val protected = protectedPackages(context, protectedExtra)
        val attempted = candidates.count { app ->
            stopBackground(context, app.packageName, protected, shizukuOnly = true)
        }
        try { Thread.sleep(450L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        val after = availableMb(context)
        return CleanResult(attempted, before, after)
    }

    /** Compatibility wrapper for existing callers; result is measured, never estimated. */
    fun cleanAll(context: Context): Long = cleanAllDetailed(context).freedMb
}
