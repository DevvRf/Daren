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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.UUID

class GameListActivity : AppCompatActivity() {

    private lateinit var store: GameProfileStore
    private lateinit var adapter: GameListAdapter
    private val pingTracker = PingTracker()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var pingUpdatesActive = false
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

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

        val recycler = findViewById<RecyclerView>(R.id.recyclerGames)
        val listManager = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        recycler.layoutManager = listManager
        androidx.recyclerview.widget.LinearSnapHelper().attachToRecyclerView(recycler)
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val focusY = rv.height / 2f
                for (index in 0 until rv.childCount) {
                    val child = rv.getChildAt(index) ?: continue
                    val childCenter = (child.top + child.bottom) / 2f
                    val distance = kotlin.math.abs(childCenter - focusY) / (rv.height / 2f).coerceAtLeast(1f)
                    val emphasis = (1f - distance.coerceIn(0f, 1f))
                    val scale = 0.90f + emphasis * 0.10f
                    child.scaleX = scale
                    child.scaleY = scale
                    child.alpha = 0.58f + emphasis * 0.42f
                }
            }
        })
        adapter = GameListAdapter(store.loadAll(), packageManager) { profile ->
            val intent = Intent(this, RunDashboardActivity::class.java)
            intent.putExtra(RunDashboardActivity.EXTRA_GAME_ID, profile.id)
            startActivity(intent)
        }
        recycler.adapter = adapter

        findViewById<Button>(R.id.btnOpenSettings).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        findViewById<Button>(R.id.btnGameLab).setOnClickListener {
            startActivity(Intent(this, TouchTestActivity::class.java))
        }
        findViewById<Button>(R.id.btnDeviceInfo).setOnClickListener {
            startActivity(Intent(this, DeviceInfoActivity::class.java))
        }
        findViewById<Button>(R.id.btnRuntimeCompiler).setOnClickListener {
            startActivity(Intent(this, RuntimeCompilerActivity::class.java))
        }
        findViewById<Button>(R.id.btnDisplayController).setOnClickListener {
            startActivity(Intent(this, DisplayControllerActivity::class.java))
        }
        findViewById<Button>(R.id.btnRamCleaner).setOnClickListener {
            startActivity(Intent(this, RamCleanerActivity::class.java))
        }
        findViewById<Button>(R.id.btnAddGame).setOnClickListener {
            showAddGameDialog()
        }
        findViewById<Button>(R.id.btnNetworkDetails).setOnClickListener {
            startActivity(Intent(this, NetworkDetailsActivity::class.java))
        }
        findViewById<Button>(R.id.btnThermalDetails).setOnClickListener {
            startActivity(Intent(this, ThermalDetailsActivity::class.java))
        }
        findViewById<Button>(R.id.btnModeHub).setOnClickListener {
            startActivity(Intent(this, ModeHubActivity::class.java))
        }
        findViewById<Button>(R.id.btnLibraryPreferences).setOnClickListener {
            startActivity(Intent(this, LibraryPreferencesActivity::class.java))
        }
        findViewById<TextView>(R.id.navGameLab).setOnClickListener { startActivity(Intent(this, TouchTestActivity::class.java)) }
        findViewById<TextView>(R.id.navMode).setOnClickListener { startActivity(Intent(this, ModeHubActivity::class.java)) }
        findViewById<TextView>(R.id.navSettings).setOnClickListener { startActivity(Intent(this, MainActivity::class.java)) }
        findViewById<TextView>(R.id.navMonitor).setOnClickListener { startActivity(Intent(this, NetworkDetailsActivity::class.java)) }
        findViewById<TextView>(R.id.navAbout).setOnClickListener {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Game Suite V2")
                .setMessage("Gaming Control Center\nTelemetry displays only measurements available from Android and the device. Unsupported values are shown as N/A.")
                .setPositiveButton("OK", null).show()
        }

        findViewById<TextView>(R.id.txtGameCount).text = "${store.loadAll().size} GAMES"
        ensureMonitorServiceRunning()
    }

    override fun onResume() {
        super.onResume()
        val currentGames = store.loadAll()
        adapter.submitList(currentGames)
        findViewById<TextView>(R.id.txtGameCount).text = "${currentGames.size} GAMES"
        val quality = LibraryAnimationSettings.get(this)
        findViewById<PingRadarView>(R.id.pingRadar).start(quality)
        findViewById<NeonXView>(R.id.neonX).start(quality)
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

    override fun onPause() {
        pingUpdatesActive = false
        uiHandler.removeCallbacks(pingUiUpdate)
        pingTracker.stop()
        findViewById<PingRadarView>(R.id.pingRadar).stop()
        findViewById<NeonXView>(R.id.neonX).stop()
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

    private fun ensureMonitorServiceRunning() {
        val intent = Intent(this, GameMonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    private fun showAddGameDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val nameInput = EditText(this).apply { hint = getString(R.string.hint_game_name) }
        val pkgInput = EditText(this).apply { hint = "Package name (wajib)" }
        container.addView(nameInput)
        container.addView(pkgInput)

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_add_game_title)
            .setView(container)
            .setPositiveButton("Tambah") { _, _ ->
                val name = nameInput.text.toString().trim()
                val pkg = pkgInput.text.toString().trim()

                if (name.isEmpty() || pkg.isEmpty()) {
                    Toast.makeText(this, "Nama dan package name wajib diisi", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val installedAppLabel = try {
                    val appInfo = packageManager.getApplicationInfo(pkg, 0)
                    packageManager.getApplicationLabel(appInfo).toString()
                } catch (e: PackageManager.NameNotFoundException) {
                    null
                }

                if (installedAppLabel == null) {
                    Toast.makeText(
                        this,
                        "Aplikasi tidak tersedia — package '$pkg' tidak ditemukan di perangkat ini.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setPositiveButton
                }

                val profile = GameProfile(
                    id = UUID.randomUUID().toString(),
                    displayName = name,
                    packageName = pkg
                )
                store.upsert(profile)
                val games = store.loadAll()
                adapter.submitList(games)
                findViewById<TextView>(R.id.txtGameCount).text = "${games.size} GAMES"
                Toast.makeText(this, "Ditambahkan: $installedAppLabel terdeteksi", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}
