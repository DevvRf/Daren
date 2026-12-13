package com.gamespace.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.content.Context
import android.widget.TextView
import android.widget.Toast
import android.widget.Button
import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class GameListActivity : GameSuiteActivity() {
    private lateinit var store: GameProfileStore
    private lateinit var adapter: GameListAdapter
    private val pingTracker = PingTracker()
    private val statsReader by lazy { SystemStatsReader(applicationContext) }
    private val statsExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var statsReadInFlight = false
    private val uiHandler = Handler(Looper.getMainLooper())
    private var pingUpdatesActive = false
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var cardActivationView: CubeReactorScanView? = null
    private var cardActivationAnimator: ValueAnimator? = null
    private var galaxyTransitionHost: FrameLayout? = null
    private var transitionInProgress = false
    private var lastCenteredPosition = RecyclerView.NO_POSITION

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val tenths = intent?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            val value = findViewById<TextView>(R.id.txtBatteryTempValue)
            val status = findViewById<TextView>(R.id.txtThermalStatus)
            val sidebar = findViewById<TextView>(R.id.txtLibraryThermal)
            if (tenths >= 0) {
                val celsius = tenths / 10f
                value.text = String.format(java.util.Locale.US, "%.1f°C", celsius)
                status.text = "ANDROID · ${thermalStatusLabel()}"
                sidebar.text = String.format(java.util.Locale.US, "BATTERY TEMP  •  %.1f°C", celsius)
            } else {
                value.text = "N/A"
                status.text = "BATTERY N/A · ${thermalStatusLabel()}"
                sidebar.text = "BATTERY TEMP  •  N/A"
            }
        }
    }

    private val deviceStatsPulse = object : Runnable {
        override fun run() {
            if (!pingUpdatesActive || isFinishing || isDestroyed) return
            if (!statsReadInFlight) {
                statsReadInFlight = true
                statsExecutor.execute {
                    val snapshot = runCatching { statsReader.snapshot(null) }.getOrNull()
                    uiHandler.post {
                        statsReadInFlight = false
                        if (!pingUpdatesActive || snapshot == null) return@post
                        findViewById<TextView>(R.id.txtLibraryCpu).text =
                            snapshot.cpuUsagePercent?.let {
                                "CPU  " + "%.0f".format(java.util.Locale.US, it) + "%"
                            } ?: "CPU  N/A"
                        val ramPercent = if (snapshot.ramTotalMb > 0L) {
                            snapshot.ramUsedMb * 100f / snapshot.ramTotalMb
                        } else null
                        findViewById<TextView>(R.id.txtLibraryRam).text =
                            ramPercent?.let {
                                "RAM  " + "%.0f".format(java.util.Locale.US, it) + "%"
                            } ?: "RAM  N/A"
                        val hz = DisplayController.currentRefreshRate(this@GameListActivity)
                        findViewById<TextView>(R.id.txtLibraryRefreshRate).text =
                            hz?.let {
                                "DISPLAY  " + "%.0f".format(java.util.Locale.US, it) + " Hz"
                            } ?: "DISPLAY  N/A"
                    }
                }
            }
            uiHandler.postDelayed(this, 2400L)
        }
    }

    private val pingUiUpdate = object : Runnable {
        override fun run() {
            if (!pingUpdatesActive) return
            val reading = pingTracker.latest()
            val ping = findViewById<TextView>(R.id.txtPingValue)
            val quality = findViewById<TextView>(R.id.txtPingQuality)
            val network = findViewById<TextView>(R.id.txtLibraryNetwork)
            findViewById<PingRadarView>(R.id.pingRadar).setReading(reading)
            findViewById<PingHistoryGraph>(R.id.libraryPingGraph).submit(pingTracker.history())
            if (reading.ms != null) {
                ping.text = "${reading.ms} ms"
                val label = when (reading.quality) {
                    PingMonitor.PingQuality.GOOD -> "GOOD"
                    PingMonitor.PingQuality.OK -> "MODERATE"
                    PingMonitor.PingQuality.BAD -> "HIGH LATENCY"
                    PingMonitor.PingQuality.UNKNOWN -> "UNKNOWN"
                }
                quality.text = label
                network.text = "NETWORK  •  ${reading.ms} ms  /  $label"
            } else {
                ping.text = "N/A"
                quality.text = "TEST UNAVAILABLE"
                network.text = "NETWORK  •  UNAVAILABLE"
            }
            uiHandler.postDelayed(this, 1500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game_list)

        store = GameProfileStore(this)
        findViewById<TextView>(R.id.btnLibraryThemeStudio).apply {
            tag = "gs-line-button"
            setOnClickListener {
                if (PremiumFeatureAccess.requireUnlocked(this@GameListActivity, PremiumFeature.THEME_STUDIO)) {
                    GameSuiteTheme.showPicker(this@GameListActivity) { applyLibraryAccent() }
                }
            }
        }

        val recycler = findViewById<RecyclerView>(R.id.recyclerGames)
        // Cards animate their own selection state; disable the default cross-fades to avoid
        // stacked RecyclerView and ViewPropertyAnimator transitions while snapping.
        recycler.itemAnimator = null
        recycler.setHasFixedSize(true)
        recycler.setItemViewCacheSize(5)
        val listManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        recycler.layoutManager = listManager
        val snapHelper = androidx.recyclerview.widget.LinearSnapHelper()
        snapHelper.attachToRecyclerView(recycler)
        fun recordCardMove(position: Int) {
            if (position == RecyclerView.NO_POSITION) return
            lastCenteredPosition = position
        }
        fun updateCenteredSelection() {
            val snapped = snapHelper.findSnapView(listManager) ?: return
            val position = recycler.getChildAdapterPosition(snapped)
            if (position != RecyclerView.NO_POSITION) {
                adapter.setSelectedPosition(position)
                recordCardMove(position)
            }
        }
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val snapped = snapHelper.findSnapView(listManager) ?: return
                recordCardMove(rv.getChildAdapterPosition(snapped))
            }
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) updateCenteredSelection()
                else adapter.setSelectedPosition(RecyclerView.NO_POSITION)
            }
        })
        val sessionProfiles = store.loadAll()
        val preselectedGameId = intent.getStringExtra(EXTRA_PRESELECTED_GAME_ID)
        val authorizedProfile = sessionProfiles.firstOrNull { it.id == preselectedGameId }
        if (authorizedProfile == null || !EnergyCoreStore.hasActiveSession(this, authorizedProfile.id)) {
            Toast.makeText(this, "Session Control memerlukan sesi game aktif dari Home Library.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        adapter = GameListAdapter(
            sessionProfiles,
            packageManager,
            onCardTap = { }
        ) { profile ->
            launchWithGalaxyTransition(profile)
        }
        recycler.adapter = adapter
        recycler.post {
            val selectedPosition = sessionProfiles.indexOfFirst { it.id == preselectedGameId }
            if (selectedPosition >= 0) recycler.scrollToPosition(selectedPosition)
            recycler.post { updateCenteredSelection() }
        }

        findViewById<Button>(R.id.btnGameLab).apply {
            tag = "gs-line-button"
            setOnClickListener { startActivity(Intent(this@GameListActivity, GameLabActivity::class.java)) }
        }
        findViewById<Button>(R.id.btnNetworkDetails).setOnClickListener {
            startActivity(Intent(this, NetworkDetailsActivity::class.java))
        }
        findViewById<Button>(R.id.btnThermalDetails).setOnClickListener {
            startActivity(Intent(this, ThermalDetailsActivity::class.java))
        }
        findViewById<TextView>(R.id.navMonitor).setOnClickListener { startActivity(Intent(this, NetworkDetailsActivity::class.java)) }
        findViewById<TextView>(R.id.navProtection).apply {
            tag = "gs-nav-button"
            setOnClickListener { startActivity(Intent(this@GameListActivity, GameProtectionActivity::class.java)) }
        }
        findViewById<TextView>(R.id.navAbout).apply {
            tag = "gs-nav-button"
            setOnClickListener { startActivity(Intent(this@GameListActivity, LibraryAboutActivity::class.java)) }
        }
        findViewById<TextView>(R.id.navMonitor).tag = "gs-nav-button"
        findViewById<TextView>(R.id.navProtection).tag = "gs-nav-button"
        findViewById<TextView>(R.id.navAmbientSpace).tag = "gs-nav-button"

        findViewById<TextView>(R.id.navAmbientSpace).setOnClickListener {
            startActivity(Intent(this, AmbientSpaceActivity::class.java))
        }

        findViewById<TextView>(R.id.navMusicLibrary).apply {
            tag = "gs-nav-button"
            setOnClickListener { startActivity(Intent(this@GameListActivity, MusicLibraryActivity::class.java)) }
        }

        ensureMonitorServiceRunning()
    }

    override fun onResume() {
        super.onResume()
        val currentGames = store.loadAll()
        adapter.submitList(currentGames)
        applyLibraryAccent()
        val quality = LibraryAnimationSettings.get(this)
        findViewById<PingRadarView>(R.id.pingRadar).start(quality)
        findViewById<GsHologramView>(R.id.neonX).start(quality)
        if (!pingUpdatesActive) {
            pingUpdatesActive = true
            pingTracker.start(5000L)
            uiHandler.post(pingUiUpdate)
            uiHandler.removeCallbacks(deviceStatsPulse)
            uiHandler.post(deviceStatsPulse)
        }
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = registerReceiver(batteryReceiver, filter)
            sticky?.let { batteryReceiver.onReceive(this, it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener == null) {
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
                    val label = thermalStatusLabel(status)
                    findViewById<TextView>(R.id.txtThermalStatus).text = "ANDROID · $label"
                    findViewById<ThermalStatusGaugeView>(R.id.thermalGauge).setThermalStatus(status)
                }
                power.addThermalStatusListener(mainExecutor, thermalListener!!)
            }
        } catch (_: Exception) {
            findViewById<TextView>(R.id.txtBatteryTempValue).text = "N/A"
            findViewById<TextView>(R.id.txtThermalStatus).text = "THERMAL · UNAVAILABLE"
        }
    }

    private fun applyLibraryAccent() {
        val accent = GameSuiteTheme.color(this)
        val brand = findViewById<TextView>(R.id.txtLibraryBrand)
        brand.setTextColor(accent)
        brand.setShadowLayer(3f, 0f, 0f, android.graphics.Color.argb(74, android.graphics.Color.red(accent), android.graphics.Color.green(accent), android.graphics.Color.blue(accent)))
        findViewById<TextView>(R.id.btnLibraryThemeStudio).tag = "gs-line-button"
        findViewById<TextView>(R.id.navLibrary).background = GameSuiteLineDrawable(accent, 8f * resources.displayMetrics.density, android.graphics.Color.argb(126, 17, 19, 26), 0.85f)
        findViewById<TextView>(R.id.navLibrary).setTextColor(android.graphics.Color.WHITE)
        adapter.setAccentColor(accent)
        findViewById<PingHistoryGraph>(R.id.libraryPingGraph).setAccentColor(accent)
        fun surface(viewId: Int, radiusDp: Float, fill: Int, emphasis: Float) {
            findViewById<View>(viewId).background = GameSuiteLineDrawable(
                accent, radiusDp * resources.displayMetrics.density, fill, emphasis
            )
        }
        surface(R.id.cardLibraryTelemetry, 16f, android.graphics.Color.argb(226, 14, 17, 24), 0.42f)
        surface(R.id.cardThermal, 12f, android.graphics.Color.argb(218, 18, 21, 29), 0.28f)
        surface(R.id.cardNetwork, 12f, android.graphics.Color.argb(218, 18, 21, 29), 0.28f)
        surface(R.id.txtLibraryNetwork, 10f, android.graphics.Color.argb(210, 18, 21, 28), 0.20f)
        surface(R.id.txtLibraryThermal, 10f, android.graphics.Color.argb(210, 18, 21, 28), 0.20f)
        GameSuiteTheme.applyTree(findViewById(android.R.id.content), accent)
    }

    private fun launchWithGalaxyTransition(profile: GameProfile) {
        if (transitionInProgress || isFinishing || isDestroyed) return
        transitionInProgress = true

        val root = findViewById<FrameLayout>(android.R.id.content)
        val host = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            alpha = 0f
        }
        val scene = CubeReactorScanView(this, profile.displayName, "GAME PROFILE ACTIVATION")
        cardActivationView = scene
        host.addView(scene, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        root.addView(host, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        galaxyTransitionHost = host
        host.animate().alpha(1f).setDuration(140L)
            .setInterpolator(DecelerateInterpolator(1.4f)).start()

        CubeReactorSfx.playCardSelect(this)
        var cancelled = false
        cardActivationAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = CubeReactorScanView.DURATION_MS
            interpolator = DecelerateInterpolator(1.05f)
            addUpdateListener { scene.progress = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    cardActivationAnimator = null
                    if (!cancelled) finishGameCardTransition(profile)
                }
            })
            start()
        }
    }

    private fun finishGameCardTransition(profile: GameProfile) {
        if (!transitionInProgress) return
        val canOpen = !isFinishing && !isDestroyed
        removeGalaxyTransition(stopAudio = false)
        if (!canOpen) return
        val intent = Intent(this, RunDashboardActivity::class.java).apply {
            putExtra(RunDashboardActivity.EXTRA_GAME_ID, profile.id)
            putExtra(RunDashboardActivity.EXTRA_REVEAL_FROM_GALAXY, true)
        }
        // The four-second AI scan has completed; open the selected game profile.
        startActivityWithoutDefaultTransition(intent)
    }

    private fun removeGalaxyTransition(stopAudio: Boolean = true) {
        val transitionWasActive = cardActivationAnimator != null ||
            cardActivationView != null || galaxyTransitionHost != null
        cardActivationAnimator?.removeAllUpdateListeners()
        cardActivationAnimator?.cancel()
        cardActivationAnimator = null
        cardActivationView = null
        if (stopAudio && transitionWasActive) CubeReactorSfx.stop()
        val host = galaxyTransitionHost
        if (host != null) {
            (host.parent as? ViewGroup)?.removeView(host)
        }
        galaxyTransitionHost = null
        transitionInProgress = false
    }

    override fun onPause() {
        removeGalaxyTransition()
        pingUpdatesActive = false
        uiHandler.removeCallbacks(pingUiUpdate)
        uiHandler.removeCallbacks(deviceStatsPulse)
        pingTracker.stop()
        findViewById<PingRadarView>(R.id.pingRadar).stop()
        findViewById<GsHologramView>(R.id.neonX).stop()
        try { unregisterReceiver(batteryReceiver) } catch (_: IllegalArgumentException) { }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            thermalListener?.let { power.removeThermalStatusListener(it) }
        }
        thermalListener = null
        super.onPause()
    }

    private fun thermalStatusLabel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            findViewById<ThermalStatusGaugeView>(R.id.thermalGauge).setThermalStatus(null)
            return "UNSUPPORTED"
        }
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        return thermalStatusLabel(power.currentThermalStatus)
    }

    private fun thermalStatusLabel(status: Int): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "UNSUPPORTED"
        findViewById<ThermalStatusGaugeView>(R.id.thermalGauge).setThermalStatus(status)
        return when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "NORMAL"
            PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
            PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
            PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
            PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
            else -> "UNKNOWN"
        }
    }

    override fun onDestroy() {
        statsExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun ensureMonitorServiceRunning() {
        val intent = Intent(this, GameMonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    companion object {
        const val EXTRA_PRESELECTED_GAME_ID = "com.gamespace.app.extra.PRESELECTED_GAME_ID"
    }
}
