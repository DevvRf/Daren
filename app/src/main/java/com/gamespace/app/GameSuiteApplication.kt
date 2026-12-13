package com.gamespace.app

import android.app.Application

/** Initializes Shizuku binder monitoring once for the lifetime of the app process. */
class GameSuiteApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ShizukuManager.initialize(this)
        RewardedUnlockManager.initialize(this)
        val appContext = applicationContext
        Thread({
            runCatching {
                if (!ColorFilterManager.restoreLegacyThermalMatrixIfNeeded(appContext)) {
                    // Shizuku may attach shortly after Application startup. Retry once
                    // after its existing readiness wait; no Shizuku implementation changes.
                    ShizukuManager.awaitReady(6_000L)
                    ColorFilterManager.restoreLegacyThermalMatrixIfNeeded(appContext)
                }
            }.onFailure {
                android.util.Log.w("GameSuiteLegacyDisplayMatrix", "Legacy display-matrix cleanup deferred", it)
            }
        }, "GameSuite-LegacyDisplayMatrixCleanup").apply {
            isDaemon = true
            start()
        }
    }
}
