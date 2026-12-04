package com.gamespace.app

import android.app.Application

/** Initializes Shizuku binder monitoring once for the lifetime of the app process. */
class GameSuiteApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ShizukuManager.initialize(this)
    }
}
