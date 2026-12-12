package com.gamespace.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View

/** Full-screen ArcCube reactor ignition before the app's first interactive screen. */
class SplashActivity : GameSuiteActivity() {
    override val repeatAmbientBackground: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private var continueRunnable: Runnable? = null
    private var destinationOpened = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        ArkCubeBootSequence.reset()
        setContentView(R.layout.activity_splash)
        applyFullscreenLayout()
        GameLaunchSfx.play(this, INTRO_DURATION_MS)
        continueRunnable = Runnable { continueToDestination() }.also {
            handler.postDelayed(it, INTRO_DURATION_MS + 260L)
        }
    }

    private fun applyFullscreenLayout() {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        applyImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.post { applyFullscreenLayout() }
    }

    private fun continueToDestination() {
        if (destinationOpened || isFinishing || isDestroyed) return
        destinationOpened = true
        continueRunnable?.let(handler::removeCallbacks)
        continueRunnable = null
        ArkCubeBootSequence.finish()
        val setupPrefs = getSharedPreferences("gamesuite_first_run", MODE_PRIVATE)
        val setupAlreadyCompleted = setupPrefs.getBoolean("access_setup_complete", false)
        val guideCompleted = setupPrefs.getBoolean("library_codex_complete", false)
        val accessReadyNow = hasAllFirstRunAccess()
        if (accessReadyNow && !setupAlreadyCompleted) {
            setupPrefs.edit().putBoolean("access_setup_complete", true).apply()
        }
        val destination = if (accessReadyNow && setupAlreadyCompleted && guideCompleted)
            GameListActivity::class.java else PermissionGateActivity::class.java
        startActivity(Intent(this, destination))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    private fun hasAllFirstRunAccess(): Boolean {
        ShizukuManager.refreshStatus(this, autoBind = true)
        val shizukuOk = ShizukuManager.areRuntimeProcessesReady()
        return android.provider.Settings.canDrawOverlays(this) &&
            shizukuOk && ForegroundAppDetector.hasUsageAccess(this) &&
            DndController.isGranted(this) && BrightnessController.isGranted(this)
    }

    override fun onDestroy() {
        continueRunnable?.let(handler::removeCallbacks)
        continueRunnable = null
        GameLaunchSfx.stop()
        super.onDestroy()
    }

    companion object {
        private const val INTRO_DURATION_MS = 7_800L
    }
}
