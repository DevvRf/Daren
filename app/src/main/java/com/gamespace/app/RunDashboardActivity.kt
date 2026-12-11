package com.gamespace.app

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Landscape game detail page with a gesture-driven launch control. */
class RunDashboardActivity : GameSuiteActivity() {

    companion object {
        const val EXTRA_GAME_ID = "game_id"
        const val EXTRA_REVEAL_FROM_GALAXY = "reveal_from_galaxy"
    }

    private lateinit var store: GameProfileStore
    private lateinit var profile: GameProfile
    private lateinit var statsReader: SystemStatsReader
    private lateinit var swipeSfx: SwipeLaunchSfx
    private val pingTracker = PingTracker()
    private val handler = Handler(Looper.getMainLooper())
    private var launching = false
    private var swipeSoundActive = false
    private var dashboardActive = false
    private var statsRefresh: Runnable? = null
    private var settingsTransitionHost: android.widget.FrameLayout? = null
    private var settingsTransitionVideo: android.widget.VideoView? = null
    private var settingsTransitionFallback: Runnable? = null
    private var settingsTransitionInProgress = false

    private lateinit var txtCpu: TextView
    private lateinit var txtTemp: TextView
    private lateinit var txtPing: TextView
    private lateinit var txtGameStatus: TextView
    private lateinit var swipeLaunch: SwipeLaunchView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_run_dashboard)
        if (intent.getBooleanExtra(EXTRA_REVEAL_FROM_GALAXY, false) &&
            android.animation.ValueAnimator.areAnimatorsEnabled()) {
            val reveal = (findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0)
            reveal.alpha = 0f
            reveal.post {
                reveal.animate().cancel()
                reveal.animate()
                    .alpha(1f)
                    .setDuration(440L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.25f))
                    .start()
            }
        }
        store = GameProfileStore(this)
        val gameId = intent.getStringExtra(EXTRA_GAME_ID)
        profile = store.loadAll().firstOrNull { it.id == gameId } ?: run {
            finish()
            return
        }
        statsReader = SystemStatsReader(this)
        swipeSfx = SwipeLaunchSfx(this)

        findViewById<TextView>(R.id.txtGameName).text = profile.displayName
        findViewById<TextView>(R.id.txtPackage).text = profile.packageName ?: "Package belum ditentukan"
        txtCpu = findViewById(R.id.txtCpu)
        txtTemp = findViewById(R.id.txtTemp)
        txtPing = findViewById(R.id.txtPing)
        txtGameStatus = findViewById(R.id.txtGameStatus)
        swipeLaunch = findViewById(R.id.swipeLaunch)

        findViewById<ImageView>(R.id.imgGameIcon).setImageDrawable(resolveGameIcon())
        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnBack).contentDescription = "Kembali ke Library"
        findViewById<android.widget.Button>(R.id.btnGameSuite).setOnClickListener {
            openSettingsWithCinematicTransition()
        }

        val launchAvailable = resolveLaunchIntent() != null
        swipeLaunch.isEnabledForLaunch = launchAvailable
        if (!launchAvailable) {
            txtGameStatus.text = "GAME TIDAK TERINSTALL / TIDAK BISA DILUNCURKAN"
            txtGameStatus.setTextColor(android.graphics.Color.rgb(255, 170, 75))
        }

        swipeLaunch.listener = object : SwipeLaunchView.Listener {
            override fun onSwipeStarted() {
                if (launching || !launchAvailable) return
                swipeSoundActive = true
                swipeSfx.start()
            }

            override fun onSwipeProgress(progress: Float) {
                if (swipeSoundActive) swipeSfx.progress(progress)
            }

            override fun onSwipeCancelled() {
                swipeSoundActive = false
                swipeSfx.cancel()
            }

            override fun onSwipeCompleted() {
                if (launching) return
                swipeSoundActive = false
                swipeSfx.complete()
                launchGameWithProfile()
            }
        }

    }

    private fun openSettingsWithCinematicTransition() {
        if (settingsTransitionInProgress || isFinishing || isDestroyed) return
        settingsTransitionInProgress = true
        val root = findViewById<android.widget.FrameLayout>(android.R.id.content)
        val host = android.widget.FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        val video = android.widget.VideoView(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        settingsTransitionHost = host
        settingsTransitionVideo = video
        host.addView(video, android.widget.FrameLayout.LayoutParams(-1, -1))

        val brand = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.START
        }
        brand.addView(TextView(this).apply {
            text = "GAME SUITE"
            textSize = 13f
            letterSpacing = 0.18f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.WHITE)
        })
        brand.addView(TextView(this).apply {
            text = "PLAYER LOADOUT  /  SYSTEM CONFIGURATION"
            textSize = 7.5f
            letterSpacing = 0.12f
            setTextColor(android.graphics.Color.rgb(157, 174, 195))
            setPadding(0, dp(3), 0, 0)
        })
        host.addView(brand, android.widget.FrameLayout.LayoutParams(-2, -2,
            android.view.Gravity.TOP or android.view.Gravity.START).apply {
            topMargin = dp(24)
            marginStart = dp(28)
        })
        root.addView(host, android.widget.FrameLayout.LayoutParams(-1, -1))

        video.setOnPreparedListener { player ->
            if (settingsTransitionVideo !== video || isFinishing || isDestroyed) return@setOnPreparedListener
            player.isLooping = false
            player.setVolume(0f, 0f)
            video.start()
        }
        video.setOnCompletionListener { finishSettingsTransition() }
        video.setOnErrorListener { _, what, extra ->
            android.util.Log.w("GameSuiteSettingsTransition", "Settings MP4 failed ($what/$extra)")
            finishSettingsTransition()
            true
        }
        video.setVideoURI(android.net.Uri.parse("android.resource://$packageName/${R.raw.gamesuite_settings_transition}"))
        settingsTransitionFallback = Runnable { finishSettingsTransition() }.also {
            handler.postDelayed(it, 3_200L)
        }
    }

    private fun finishSettingsTransition() {
        if (!settingsTransitionInProgress) return
        settingsTransitionFallback?.let(handler::removeCallbacks)
        settingsTransitionFallback = null
        try { settingsTransitionVideo?.stopPlayback() } catch (_: Exception) { }
        settingsTransitionVideo = null
        settingsTransitionHost?.let { host -> (host.parent as? android.view.ViewGroup)?.removeView(host) }
        settingsTransitionHost = null
        settingsTransitionInProgress = false
        if (isFinishing || isDestroyed) return
        val intent = Intent(this, GameSettingsActivity::class.java).apply {
            putExtra(GameSettingsActivity.EXTRA_GAME_ID, profile.id)
            putExtra(GameSettingsActivity.EXTRA_REVEAL_FROM_DEPLOY, true)
        }
        startActivityWithoutDefaultTransition(intent)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun resolveGameIcon(): Drawable? {
        val pkg = profile.packageName ?: return null
        return try {
            packageManager.getApplicationIcon(pkg)
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveLaunchIntent(): Intent? {
        val pkg = profile.packageName ?: return null
        return try {
            packageManager.getLaunchIntentForPackage(pkg)
        } catch (_: Exception) {
            null
        }
    }

    private fun launchGameWithProfile() {
        if (launching) return
        val pkg = profile.packageName
        if (pkg == null) {
            showLaunchFailure("Game ini belum punya package name")
            return
        }
        val launchIntent = resolveLaunchIntent()
        if (launchIntent == null) {
            showLaunchFailure("Game belum terinstall atau tidak punya launch activity")
            return
        }

        launching = true
        swipeLaunch.isEnabledForLaunch = false
        txtGameStatus.text = "MENYIAPKAN GAME SESSION..."
        txtGameStatus.setTextColor(android.graphics.Color.rgb(255, 65, 100))

        // Preserve the existing per-game profile/session and intro-overlay path.
        try {
            GameSessionManager.applyProfile(this, profile)
            GameLaunchIntroOverlay.arm(this, pkg, profile.displayName)
            startActivity(launchIntent)
        } catch (e: Exception) {
            GameLaunchIntroOverlay.clear(this)
            GameSessionManager.revertAll(this)
            launching = false
            swipeLaunch.isEnabledForLaunch = true
            showLaunchFailure("Gagal membuka game: ${e.message ?: "unknown error"}")
        }
    }

    private fun showLaunchFailure(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        txtGameStatus.text = "GAME BELUM SIAP DILUNCURKAN"
        txtGameStatus.setTextColor(android.graphics.Color.rgb(255, 170, 75))
        swipeLaunch.reset()
    }

    private fun startStatsRefresh() {
        statsRefresh?.let { handler.removeCallbacks(it) }
        val runnable = object : Runnable {
            override fun run() {
                if (!dashboardActive || isFinishing || isDestroyed) return
                val snap = statsReader.snapshot(null)
                txtCpu.text = snap.cpuUsagePercent?.let { "%.0f%%".format(it) } ?: "N/A"
                txtTemp.text = when {
                    snap.cpuTempC != null -> "CPU %.1f°C".format(snap.cpuTempC)
                    snap.batteryTempC != null -> "BAT %.1f°C".format(snap.batteryTempC)
                    else -> "N/A"
                }

                val ping = pingTracker.latest()
                txtPing.text = ping.ms?.let { "$it ms" } ?: "N/A"
                val color = when (ping.quality) {
                    PingMonitor.PingQuality.GOOD -> android.graphics.Color.rgb(76, 230, 160)
                    PingMonitor.PingQuality.OK -> android.graphics.Color.rgb(245, 190, 70)
                    PingMonitor.PingQuality.BAD -> android.graphics.Color.rgb(255, 75, 85)
                    PingMonitor.PingQuality.UNKNOWN -> getColor(R.color.text_secondary)
                }
                txtPing.setTextColor(color)
                handler.postDelayed(this, 1500L)
            }
        }
        statsRefresh = runnable
        handler.post(runnable)
    }

    override fun onPause() {
        dashboardActive = false
        if (settingsTransitionInProgress) removeSettingsTransition()
        statsRefresh?.let { handler.removeCallbacks(it) }
        statsRefresh = null
        pingTracker.stop()
        if (::profile.isInitialized) findViewById<GsHologramView>(R.id.profileNeonX).stop()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::profile.isInitialized) {
            dashboardActive = true
            pingTracker.start(intervalMs = 2500L)
            startStatsRefresh()
            findViewById<GsHologramView>(R.id.profileNeonX).start(LibraryAnimationSettings.get(this))
        }
    }

    private fun removeSettingsTransition() {
        settingsTransitionFallback?.let(handler::removeCallbacks)
        settingsTransitionFallback = null
        runCatching { settingsTransitionVideo?.stopPlayback() }
        settingsTransitionVideo = null
        settingsTransitionHost?.let { host -> (host.parent as? android.view.ViewGroup)?.removeView(host) }
        settingsTransitionHost = null
        settingsTransitionInProgress = false
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        statsRefresh = null
        dashboardActive = false
        pingTracker.stop()
        if (::swipeSfx.isInitialized) swipeSfx.release()
        super.onDestroy()
    }
}
