package com.gamespace.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

/** Splash runs on every cold start; the permission walkthrough is first-run only. */
class SplashActivity : GameSuiteActivity() {
    override val repeatAmbientBackground: Boolean = false
    private val handler = Handler(Looper.getMainLooper())
    private var continueRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val logo = findViewById<ImageView>(R.id.logoSplash)
        val brand = findViewById<TextView>(R.id.brandSplash)
        val subtitle = findViewById<TextView>(R.id.subtitleSplash)
        val progress = findViewById<View>(R.id.splashProgress)

        logo.alpha = 0f
        logo.scaleX = 0.72f
        logo.scaleY = 0.72f
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(1500L).setInterpolator(DecelerateInterpolator(1.5f)).start()

        brand.alpha = 0f
        brand.translationY = dp(12).toFloat()
        brand.animate().alpha(1f).translationY(0f).setStartDelay(180L)
            .setDuration(1150L).setInterpolator(DecelerateInterpolator(1.4f)).start()

        subtitle.alpha = 0f
        subtitle.translationY = dp(8).toFloat()
        subtitle.animate().alpha(1f).translationY(0f).setStartDelay(650L).setDuration(1050L).start()

        progress.scaleX = 0f
        progress.pivotX = 0f
        progress.animate().scaleX(1f).setStartDelay(250L).setDuration(3300L)
            .setInterpolator(DecelerateInterpolator(1.1f)).start()

        // Keep the existing splash sound. The game-entry intro has its own separate engine SFX.
        GameSuiteSfx.play(this)
        continueRunnable = Runnable {
            if (!isFinishing && !isDestroyed) {
                val setupPrefs = getSharedPreferences("gamesuite_first_run", MODE_PRIVATE)
                val setupAlreadyCompleted = setupPrefs.getBoolean("access_setup_complete", false)
                val accessReadyNow = setupAlreadyCompleted || hasAllFirstRunAccess()
                if (accessReadyNow && !setupAlreadyCompleted) {
                    setupPrefs.edit().putBoolean("access_setup_complete", true).apply()
                }
                val destination = if (accessReadyNow) GameListActivity::class.java
                    else PermissionGateActivity::class.java
                startActivity(Intent(this, destination))
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                finish()
            }
        }.also { handler.postDelayed(it, 4000L) }
    }

    private fun hasAllFirstRunAccess(): Boolean {
        val shizukuOk = ShizukuManager.hasPermission()
        if (shizukuOk) ShizukuManager.ensureServiceBound(this)
        val micOk = ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return android.provider.Settings.canDrawOverlays(this) &&
            shizukuOk &&
            ForegroundAppDetector.hasUsageAccess(this) &&
            DndController.isGranted(this) &&
            BrightnessController.isGranted(this) &&
            micOk
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        continueRunnable?.let(handler::removeCallbacks)
        continueRunnable = null
        super.onDestroy()
    }
}
