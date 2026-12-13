package com.gamespace.app

import android.content.Intent
import android.app.AlertDialog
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
        const val EXTRA_AUTO_LAUNCH = "auto_launch_after_detail_swipe"
    }

    private lateinit var store: GameProfileStore
    private lateinit var profile: GameProfile
    private lateinit var statsReader: SystemStatsReader
    private lateinit var swipeSfx: SwipeLaunchSfx
    private val pingTracker = PingTracker()
    private val handler = Handler(Looper.getMainLooper())
    private var launching = false
    private var energyAdInProgress = false
    private var launchAvailable = false
    private var sessionChargeApplied = false
    private lateinit var energyCapsule: EnergyCapsuleView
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
        if (!EnergyCoreStore.hasActiveSession(this, profile.id)) {
            Toast.makeText(this, "Game belum memiliki sesi Energy Core aktif. Mulai dari Home Library.", Toast.LENGTH_LONG).show()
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
        energyCapsule = findViewById(R.id.energyCapsule)
        energyCapsule.setEnergy(EnergyCoreStore.state(this).percent, false)

        findViewById<ImageView>(R.id.imgGameIcon).setImageDrawable(resolveGameIcon())
        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnBack).contentDescription = "Kembali ke Library"
        findViewById<android.widget.Button>(R.id.btnGameSuite).setOnClickListener {
            openSettingsWithCinematicTransition()
        }

        launchAvailable = resolveLaunchIntent() != null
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
                checkEnergyThenLaunch()
            }
        }

        if (intent.getBooleanExtra(EXTRA_AUTO_LAUNCH, false)) {
            swipeLaunch.post { checkEnergyThenLaunch() }
        }
    }

    private fun checkEnergyThenLaunch() {
        if (launching || energyAdInProgress || !::profile.isInitialized) return
        if (!launchAvailable) {
            showLaunchFailure("Game belum terinstall atau tidak punya launch activity")
            return
        }
        when (EnergyCoreStore.beginSession(this, profile.id)) {
            EnergyLaunchResult.STARTED -> {
                sessionChargeApplied = true
                energyCapsule.setEnergy(EnergyCoreStore.state(this).percent, true)
                launchGameWithProfile()
            }
            EnergyLaunchResult.SESSION_ACTIVE -> {
                sessionChargeApplied = false
                energyCapsule.setEnergy(EnergyCoreStore.state(this).percent, true)
                launchGameWithProfile()
            }
            EnergyLaunchResult.NEEDS_REFILL -> showEnergyRefillDialog()
        }
    }

    private fun showEnergyRefillDialog() {
        if (energyAdInProgress || isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle("ENERGY CORE TIDAK CUKUP")
            .setMessage("Isi ulang Energy Core untuk memulai sesi dua jam berikutnya.")
            .setNegativeButton("NANTI", null)
            .setPositiveButton("WATCH AD  ·  +40%") { _, _ ->
                energyAdInProgress = true
                OverlayService.hidePanelForPremiumGate()
                RewardedUnlockManager.showEnergyRefill(this) { success, message ->
                    runOnUiThread {
                        energyAdInProgress = false
                        OverlayService.restorePanelAfterPremiumGate()
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (!success) {
                            swipeLaunch.reset()
                            Toast.makeText(this, message.ifBlank { "Iklan belum tersedia. Coba lagi nanti." }, Toast.LENGTH_LONG).show()
                            return@runOnUiThread
                        }
                        val charged = EnergyCoreStore.addRewardedEnergy(this)
                        energyCapsule.setEnergy(charged.percent, true)
                        // Refill only: the user can swipe again after the +40% animation completes.
                        swipeLaunch.reset()
                    }
                }
            }
            .show()
    }

    private fun openSettingsWithCinematicTransition() {
        if (isFinishing || isDestroyed) return
        val intent = Intent(this, GameSettingsActivity::class.java).apply {
            putExtra(GameSettingsActivity.EXTRA_GAME_ID, profile.id)
        }
        // Additional settings open immediately, without a cinematic overlay or reveal animation.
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
        energyCapsule.setEnergy(EnergyCoreStore.state(this).percent, true)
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
            if (sessionChargeApplied) {
                EnergyCoreStore.cancelSession(this, profile.id)
                sessionChargeApplied = false
                energyCapsule.setEnergy(EnergyCoreStore.state(this).percent, true)
            }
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
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::profile.isInitialized) {
            energyCapsule.setEnergy(EnergyCoreStore.state(this).percent, true)
            dashboardActive = true
            pingTracker.start(intervalMs = 2500L)
            startStatsRefresh()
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
