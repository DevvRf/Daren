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
import android.widget.Button
import android.media.SoundPool
import android.media.AudioAttributes
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class GameListActivity : GameSuiteActivity() {

    private lateinit var store: GameProfileStore
    private lateinit var adapter: GameListAdapter
    private val pingTracker = PingTracker()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var pingUpdatesActive = false
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var cardSoundPool: SoundPool? = null
    private var cardMoveSoundId: Int = 0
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
                status.text = "BATTERY SENSOR · ANDROID THERMAL: ${thermalStatusLabel()}"
                sidebar.text = String.format(java.util.Locale.US, "BATTERY TEMP  •  %.1f°C", celsius)
            } else {
                value.text = "N/A"
                status.text = "BATTERY SENSOR N/A · ANDROID THERMAL: ${thermalStatusLabel()}"
                sidebar.text = "BATTERY TEMP  •  N/A"
            }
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
                quality.text = "TCP TEST UNAVAILABLE"
                network.text = "NETWORK  •  UNAVAILABLE"
            }
            uiHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game_list)

        store = GameProfileStore(this)
        cardSoundPool = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        cardMoveSoundId = cardSoundPool?.load(this, R.raw.swipe_start, 1) ?: 0
        findViewById<TextView>(R.id.btnLibraryThemeStudio).setOnClickListener {
            GameSuiteTheme.showPicker(this) { applyLibraryAccent() }
        }

        val recycler = findViewById<RecyclerView>(R.id.recyclerGames)
        val listManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        recycler.layoutManager = listManager
        val snapHelper = androidx.recyclerview.widget.LinearSnapHelper()
        snapHelper.attachToRecyclerView(recycler)
        fun recordCardMove(position: Int) {
            if (position == RecyclerView.NO_POSITION) return
            if (lastCenteredPosition != RecyclerView.NO_POSITION && lastCenteredPosition != position && cardMoveSoundId != 0) {
                cardSoundPool?.play(cardMoveSoundId, 0.28f, 0.28f, 1, 0, 1.0f)
            }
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
        adapter = GameListAdapter(store.loadAll(), packageManager) { profile ->
            val intent = Intent(this, RunDashboardActivity::class.java)
            intent.putExtra(RunDashboardActivity.EXTRA_GAME_ID, profile.id)
            startActivity(intent)
        }
        recycler.adapter = adapter
        recycler.post { updateCenteredSelection() }

        findViewById<Button>(R.id.btnGameLab).setOnClickListener {
            startActivity(Intent(this, TouchTestActivity::class.java))
        }
        findViewById<Button>(R.id.btnAddGame).setOnClickListener {
            startActivity(Intent(this, AddGameActivity::class.java))
        }
        findViewById<Button>(R.id.btnNetworkDetails).setOnClickListener {
            startActivity(Intent(this, NetworkDetailsActivity::class.java))
        }
        findViewById<Button>(R.id.btnThermalDetails).setOnClickListener {
            startActivity(Intent(this, ThermalDetailsActivity::class.java))
        }
        findViewById<TextView>(R.id.navMonitor).setOnClickListener { startActivity(Intent(this, NetworkDetailsActivity::class.java)) }
        findViewById<TextView>(R.id.navAbout).setOnClickListener {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Game Suite V2")
                .setMessage("Gaming Control Center\nTelemetry displays only measurements available from Android and the device. Unsupported values are shown as N/A.")
                .setPositiveButton("OK", null).show()
        }

        findViewById<TextView>(R.id.navAmbientSpace).setOnClickListener {
            startActivity(Intent(this, AmbientSpaceActivity::class.java))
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
        }
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = registerReceiver(batteryReceiver, filter)
            sticky?.let { batteryReceiver.onReceive(this, it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener == null) {
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
                    val label = thermalStatusLabel(status)
                    findViewById<TextView>(R.id.txtThermalStatus).text = "BATTERY SENSOR · ANDROID THERMAL: $label"
                    findViewById<ThermalStatusGaugeView>(R.id.thermalGauge).setThermalStatus(status)
                }
                power.addThermalStatusListener(mainExecutor, thermalListener!!)
            }
        } catch (_: Exception) {
            findViewById<TextView>(R.id.txtBatteryTempValue).text = "N/A"
            findViewById<TextView>(R.id.txtThermalStatus).text = "BATTERY SENSOR UNAVAILABLE"
        }
    }

    private fun applyLibraryAccent() {
        val accent = GameSuiteTheme.color(this)
        val brand = findViewById<TextView>(R.id.txtLibraryBrand)
        brand.setTextColor(accent)
        brand.setShadowLayer(9f, 0f, 0f, accent)
        findViewById<TextView>(R.id.btnLibraryThemeStudio).apply {
            setTextColor(accent)
            backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        findViewById<Button>(R.id.btnAddGame).backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        findViewById<TextView>(R.id.navAmbientSpace).setTextColor(accent)
        adapter.setAccentColor(accent)
        GameSuiteTheme.applyTree(findViewById(android.R.id.content), accent)
    }

    override fun onPause() {
        pingUpdatesActive = false
        uiHandler.removeCallbacks(pingUiUpdate)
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
        try { cardSoundPool?.release() } catch (_: Exception) { }
        cardSoundPool = null
        super.onDestroy()
    }

    private fun ensureMonitorServiceRunning() {
        val intent = Intent(this, GameMonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

}
