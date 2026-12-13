package com.gamespace.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View

/** Full-screen CubeReactor plasma ignition before the app's first interactive screen. */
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
        CubeReactorSfx.playStartup(this)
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

        // Use the original ignition splash only for a selected game-session handoff.
        if (intent.getBooleanExtra(EXTRA_SESSION_HANDOFF, false)) {
            val selectedGameId = intent.getStringExtra(EXTRA_SELECTED_GAME_ID)
            if (selectedGameId != null && EnergyCoreStore.hasActiveSession(this, selectedGameId)) {
                startActivity(Intent(this, GameListActivity::class.java).apply {
                    putExtra(GameListActivity.EXTRA_PRESELECTED_GAME_ID, selectedGameId)
                })
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                finish()
                return
            }
        }

        // Any legacy direct entry returns to the new portrait home.
        startActivity(Intent(this, HomeActivity::class.java))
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
        CubeReactorSfx.stop()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SESSION_HANDOFF = "com.gamespace.app.extra.SESSION_HANDOFF"
        const val EXTRA_SELECTED_GAME_ID = "com.gamespace.app.extra.SELECTED_GAME_ID"
        private const val INTRO_DURATION_MS = 4_000L
    }
}
