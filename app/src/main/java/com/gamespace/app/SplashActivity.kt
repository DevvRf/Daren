package com.gamespace.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.ActivityCompat

/** Original six-second galaxy descent; shared in-app background is intentionally disabled here. */
class SplashActivity : GameSuiteActivity() {
    override val repeatAmbientBackground: Boolean = false
    private val handler = Handler(Looper.getMainLooper())
    private var continueRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        setContentView(R.layout.activity_splash)
        NotificationPermissionHelper.requestOnce(this)

        val logo = findViewById<ImageView>(R.id.logoSplash)
        val brand = findViewById<TextView>(R.id.brandSplash)
        val subtitle = findViewById<TextView>(R.id.subtitleSplash)
        val progress = findViewById<View>(R.id.splashProgress)
        val galaxy = findViewById<GalaxySplashView>(R.id.galaxySplash)

        logo.alpha = 0f
        logo.scaleX = 0.55f
        logo.scaleY = 0.55f
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(1150L).start()
        brand.alpha = 0f
        brand.translationX = -dp(22).toFloat()
        brand.animate().alpha(1f).translationX(0f).setStartDelay(320L).setDuration(900L).start()
        subtitle.alpha = 0f
        subtitle.animate().alpha(1f).setStartDelay(720L).setDuration(800L).start()

        progress.scaleX = 0f
        progress.pivotX = 0f
        progress.animate().scaleX(1f).setDuration(SPLASH_DURATION_MS)
            .setInterpolator(LinearInterpolator()).start()

        galaxy.progress = 0f
        GameSuiteSfx.play(this)
        continueRunnable = Runnable {
            if (!isFinishing && !isDestroyed) {
                val setupPrefs = getSharedPreferences("gamesuite_first_run", MODE_PRIVATE)
                val setupAlreadyCompleted = setupPrefs.getBoolean("access_setup_complete", false)
                // Always verify the actual grants. The completion flag is informational only;
                // a permission revoked in Android Settings must return to the initial gate.
                val accessReadyNow = hasAllFirstRunAccess()
                if (accessReadyNow && !setupAlreadyCompleted) {
                    setupPrefs.edit().putBoolean("access_setup_complete", true).apply()
                }
                val destination = if (accessReadyNow) GameListActivity::class.java
                    else PermissionGateActivity::class.java
                startActivity(Intent(this, destination))
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                finish()
            }
        }.also { handler.postDelayed(it, SPLASH_DURATION_MS) }
    }

    private fun hasAllFirstRunAccess(): Boolean {
        ShizukuManager.refreshStatus(this, autoBind = true)
        val shizukuOk = ShizukuManager.areRuntimeProcessesReady()
        val micOk = ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return android.provider.Settings.canDrawOverlays(this) &&
            shizukuOk && ForegroundAppDetector.hasUsageAccess(this) &&
            DndController.isGranted(this) && BrightnessController.isGranted(this) && micOk
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        continueRunnable?.let(handler::removeCallbacks)
        continueRunnable = null
        GameSuiteSfx.stop()
        super.onDestroy()
    }

    companion object { private const val SPLASH_DURATION_MS = 6000L }
}
