package com.gamespace.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.VideoView
import androidx.core.app.ActivityCompat

/** Video-based six-second spaceship arrival. Video playback is independent of animator scale. */
class SplashActivity : GameSuiteActivity() {
    override val repeatAmbientBackground: Boolean = false
    private val handler = Handler(Looper.getMainLooper())
    private var continueRunnable: Runnable? = null
    private var splashVideo: VideoView? = null
    private var destinationOpened = false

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

        val video = findViewById<VideoView>(R.id.splashVideo)
        splashVideo = video
        video.setVideoURI(Uri.parse("android.resource://$packageName/${R.raw.gamesuite_splash_ship}"))
        video.setOnPreparedListener { player: MediaPlayer ->
            player.isLooping = false
            player.setVolume(0f, 0f)
            GameSuiteSfx.play(this)
            video.start()
        }
        video.setOnCompletionListener { continueToDestination() }
        video.setOnErrorListener { _, _, _ ->
            continueToDestination()
            true
        }

        // Safety fallback in case a device decoder stalls or cannot open the bundled MP4.
        continueRunnable = Runnable { continueToDestination() }.also {
            handler.postDelayed(it, VIDEO_FALLBACK_MS)
        }
    }

    private fun continueToDestination() {
        if (destinationOpened || isFinishing || isDestroyed) return
        destinationOpened = true
        continueRunnable?.let(handler::removeCallbacks)
        continueRunnable = null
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
        val micOk = ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return android.provider.Settings.canDrawOverlays(this) &&
            shizukuOk && ForegroundAppDetector.hasUsageAccess(this) &&
            DndController.isGranted(this) && BrightnessController.isGranted(this) && micOk
    }

    override fun onDestroy() {
        continueRunnable?.let(handler::removeCallbacks)
        continueRunnable = null
        runCatching { splashVideo?.stopPlayback() }
        splashVideo = null
        GameSuiteSfx.stop()
        super.onDestroy()
    }

    companion object { private const val VIDEO_FALLBACK_MS = 7_500L }
}