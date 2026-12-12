package com.gamespace.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

import android.view.Gravity
import android.view.View
import android.widget.ScrollView
class NetworkDetailsActivity : GameSuiteActivity() {
    private val monitor = NetworkMonitor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var monitorActive = false
    private var accent = android.graphics.Color.rgb(255, 49, 91)
    private lateinit var latencyValue: TextView
    private lateinit var qualityValue: TextView
    private lateinit var jitterValue: TextView
    private lateinit var lossValue: TextView
    private lateinit var connectionValue: TextView
    private lateinit var batteryTempValue: TextView
    private lateinit var thermalValue: TextView
    private lateinit var graph: PingHistoryGraph
    private lateinit var updatedAt: TextView

    private val refreshDashboard = object : Runnable {
        override fun run() {
            if (!monitorActive) return
            renderDashboard()
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accent = GameSuiteTheme.color(this)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(24))
        }
        scroll.addView(page)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 28f
            gravity = android.view.Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            background = surface(12, android.graphics.Color.argb(218, 18, 21, 29), .62f)
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(42), dp(40)))
        val titleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        titleBlock.addView(heading("CUBEREACTOR  /  MONITOR", 16f, android.graphics.Color.WHITE))
        titleBlock.addView(caption("LIVE DEVICE TELEMETRY", 8f, accent))
        header.addView(titleBlock, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val refresh = TextView(this).apply {
            text = "RECHECK"
            textSize = 9f
            letterSpacing = .08f
            gravity = android.view.Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            background = surface(10, android.graphics.Color.argb(220, 22, 17, 25), .8f)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                monitor.stop()
                monitor.start(2_400L)
                renderDashboard()
            }
        }
        header.addView(refresh, LinearLayout.LayoutParams(-2, dp(38)))
        page.addView(header, LinearLayout.LayoutParams(-1, dp(48)))

        val hero = panel(18, .92f)
        hero.addView(caption("NETWORK RESPONSE  /  TCP SAMPLE", 9f, accent))
        latencyValue = heading("— ms", 38f, android.graphics.Color.WHITE).apply {
            setPadding(0, dp(5), 0, 0)
        }
        hero.addView(latencyValue)
        qualityValue = heading("WAITING FOR DATA", 10f, android.graphics.Color.LTGRAY)
        qualityValue.setPadding(0, dp(2), 0, dp(8))
        hero.addView(qualityValue)
        hero.addView(View(this).apply {
            setBackgroundColor(android.graphics.Color.argb(72, 210, 220, 235))
        }, LinearLayout.LayoutParams(-1, dp(1)))
        updatedAt = caption("SAMPLING EVERY ~2.4 SECONDS", 8f, android.graphics.Color.rgb(156, 165, 180))
        updatedAt.setPadding(0, dp(9), 0, 0)
        hero.addView(updatedAt)
        page.addView(hero, marginTop(13))

        val metrics = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val jitterCard = metricCard("JITTER", "—", "ms · variability")
        val lossCard = metricCard("TCP FAILURES", "—", "% · recent window")
        val linkCard = metricCard("ACTIVE LINK", "—", "transport")
        jitterValue = jitterCard.second
        lossValue = lossCard.second
        connectionValue = linkCard.second
        metrics.addView(jitterCard.first, LinearLayout.LayoutParams(0, dp(98), 1f).apply { rightMargin = dp(6) })
        metrics.addView(lossCard.first, LinearLayout.LayoutParams(0, dp(98), 1f).apply { rightMargin = dp(6) })
        metrics.addView(linkCard.first, LinearLayout.LayoutParams(0, dp(98), 1f))
        page.addView(metrics, marginTop(9))

        val graphCard = panel(15, .42f)
        graphCard.addView(heading("LATENCY HISTORY", 12f, android.graphics.Color.WHITE))
        graphCard.addView(caption("10 MOST RECENT SUCCESSFUL SAMPLES  ·  ms", 8f, android.graphics.Color.rgb(153, 163, 179)))
        graph = PingHistoryGraph(this).apply { setAccentColor(accent) }
        graphCard.addView(graph, LinearLayout.LayoutParams(-1, dp(126)).apply {
            topMargin = dp(8)
        })
        page.addView(graphCard, marginTop(9))

        val deviceCard = panel(15, .35f)
        deviceCard.addView(heading("DEVICE THERMAL STATE", 12f, android.graphics.Color.WHITE))
        val deviceRows = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(11), 0, 0)
        }
        val tempColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tempColumn.addView(caption("BATTERY SENSOR", 8f, android.graphics.Color.rgb(157, 166, 181)))
        batteryTempValue = heading("N/A", 21f, android.graphics.Color.WHITE)
        tempColumn.addView(batteryTempValue)
        val thermalColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        thermalColumn.addView(caption("ANDROID THERMAL", 8f, android.graphics.Color.rgb(157, 166, 181)))
        thermalValue = heading("UNKNOWN", 15f, android.graphics.Color.WHITE)
        thermalColumn.addView(thermalValue)
        deviceRows.addView(tempColumn, LinearLayout.LayoutParams(0, -2, 1f))
        deviceRows.addView(thermalColumn, LinearLayout.LayoutParams(0, -2, 1f))
        deviceCard.addView(deviceRows)
        page.addView(deviceCard, marginTop(9))

        val note = TextView(this).apply {
            text = "METODE PENGUKURAN\nLatency memakai waktu TCP connect ke 8.8.8.8:53. Ini bukan ICMP ping dan bukan latency langsung ke server game. Jitter dihitung dari selisih antar-sampel berhasil; failure rate berasal dari percobaan koneksi yang gagal. Sensor, jaringan, dan dukungan Android/OEM dapat membatasi data."
            textSize = 9f
            setTextColor(android.graphics.Color.rgb(151, 160, 176))
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(3), dp(12), dp(3), 0)
        }
        page.addView(note)
        setContentView(scroll)
        scroll.alpha = 0f
        scroll.translationY = dp(11).toFloat()
        scroll.animate().alpha(1f).translationY(0f).setDuration(360L)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.35f)).start()
        renderDashboard()
    }

    override fun onStart() {
        super.onStart()
        monitorActive = true
        monitor.start(2_400L)
        mainHandler.removeCallbacks(refreshDashboard)
        mainHandler.post(refreshDashboard)
    }

    override fun onStop() {
        monitorActive = false
        mainHandler.removeCallbacks(refreshDashboard)
        monitor.stop()
        super.onStop()
    }

    override fun onDestroy() {
        monitorActive = false
        mainHandler.removeCallbacksAndMessages(null)
        monitor.stop()
        super.onDestroy()
    }

    private fun renderDashboard() {
        val reading = monitor.latest()
        latencyValue.text = reading.pingMs?.let { "~$it ms" } ?: "— ms"
        qualityValue.text = when (reading.quality) {
            PingMonitor.PingQuality.GOOD -> "LINK QUALITY  /  GOOD"
            PingMonitor.PingQuality.OK -> "LINK QUALITY  /  MODERATE"
            PingMonitor.PingQuality.BAD -> "LINK QUALITY  /  HIGH LATENCY"
            PingMonitor.PingQuality.UNKNOWN -> if (monitor.history().isEmpty()) "MEASURING LINK…" else "LINK QUALITY  /  UNKNOWN"
        }
        jitterValue.text = reading.jitterMs?.let { "$it" } ?: "—"
        lossValue.text = if (monitor.history().isEmpty()) "—" else "${reading.packetLossPercent}"
        connectionValue.text = connectionType()
        graph.submit(monitor.history())
        val tenths = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        batteryTempValue.text = if (tenths in 100..1_200) String.format(Locale.US, "%.1f°C", tenths / 10f) else "N/A"
        thermalValue.text = thermalStatus()
        updatedAt.text = "LIVE UPDATE  ·  ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())}"
    }

    private fun connectionType(): String {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return "OFFLINE"
        val caps = manager.getNetworkCapabilities(network) ?: return "UNKNOWN"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "MOBILE"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            else -> "OTHER"
        }
    }

    private fun thermalStatus(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "UNSUPPORTED"
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        return when (power.currentThermalStatus) {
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

    private fun panel(radius: Int, emphasis: Float) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(13), dp(14), dp(13))
        background = surface(radius, android.graphics.Color.argb(228, 12, 15, 22), emphasis)
    }

    private fun surface(radius: Int, fill: Int, emphasis: Float) =
        GameSuiteLineDrawable(accent, dp(radius).toFloat(), fill, emphasis)

    private fun heading(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
        letterSpacing = .035f
    }

    private fun caption(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        letterSpacing = .11f
    }

    private fun metricCard(title: String, initial: String, hint: String): Pair<View, TextView> {
        val box = panel(12, .24f)
        box.addView(caption(title, 7.5f, android.graphics.Color.rgb(154, 164, 180)))
        val value = heading(initial, 18f, android.graphics.Color.WHITE).apply { setPadding(0, dp(7), 0, dp(2)) }
        box.addView(value)
        box.addView(caption(hint, 7f, android.graphics.Color.rgb(132, 142, 158)))
        return box to value
    }

    private fun marginTop(value: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(value) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + .5f).toInt()
}

class ThermalDetailsActivity : GameSuiteActivity() {
    private var power: PowerManager? = null
    private var listener: PowerManager.OnThermalStatusChangedListener? = null
    private lateinit var statusText: TextView
    private lateinit var historyText: TextView
    private val history = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(28,24,28,24); setBackgroundColor(0xFF08080B.toInt()) }
        root.addView(TextView(this).apply { text="THERMAL DETAILS"; textSize=20f; setTextColor(0xFFFF1744.toInt()) })
        statusText=TextView(this).apply { textSize=16f; setTextColor(-1) }
        historyText=TextView(this).apply { textSize=12f; setTextColor(0xFFAAAAAA.toInt()) }
        root.addView(statusText)
        root.addView(TextView(this).apply { text="Android thermal status is a device-reported condition, not a CPU temperature in °C. Battery temperature is a separate sensor reading."; textSize=12f; setTextColor(0xFFAAAAAA.toInt()) })
        root.addView(historyText)
        setContentView(root)
        power=getSystemService(Context.POWER_SERVICE) as PowerManager
        updateStatus(if(Build.VERSION.SDK_INT>=29) power!!.currentThermalStatus else -1)
    }
    override fun onStart() {
        super.onStart()
        if(Build.VERSION.SDK_INT>=29) {
            listener=PowerManager.OnThermalStatusChangedListener { updateStatus(it) }
            power?.addThermalStatusListener(mainExecutor, listener!!)
        }
    }
    private fun updateStatus(value: Int) {
        val label=if(Build.VERSION.SDK_INT<29) "UNSUPPORTED ON THIS ANDROID VERSION" else when(value) {
            PowerManager.THERMAL_STATUS_NONE -> "NORMAL"; PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"; PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"; PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"; PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"; PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"; PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"; else -> "UNKNOWN"
        }
        statusText.text="Current Android thermal status: $label"
        val stamp=SimpleDateFormat("HH:mm:ss",Locale.getDefault()).format(Date())
        val entry="$stamp  ·  $label"
        if(history.lastOrNull()!=entry) { history.add(entry); if(history.size>20)history.removeAt(0) }
        historyText.text="Recent status changes:\n"+history.joinToString("\n")
    }
    override fun onStop() {
        if(Build.VERSION.SDK_INT>=29) listener?.let { power?.removeThermalStatusListener(it) }
        listener=null
        super.onStop()
    }
}

class LibraryPreferencesActivity : GameSuiteActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,24,24,24); setBackgroundColor(0xFF08080B.toInt()) }
        root.addView(TextView(this).apply { text="ANIMATION QUALITY"; textSize=20f; setTextColor(0xFFFF1744.toInt()) })
        root.addView(TextView(this).apply { text="Controls decorative Library effects only. Live measurements and essential state changes remain active."; setTextColor(0xFFAAAAAA.toInt()) })
        val current=LibraryAnimationSettings.get(this)
        LibraryAnimationSettings.Quality.values().forEach { q ->
            root.addView(Button(this).apply { text="${q.name}  ${if(q==current) "✓ SELECTED" else ""}"; setOnClickListener { LibraryAnimationSettings.set(this@LibraryPreferencesActivity,q); recreate() } })
        }
        setContentView(root)
    }
}

class ModeHubActivity : GameSuiteActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,24,24,24); setBackgroundColor(0xFF08080B.toInt()) }
        root.addView(TextView(this).apply { text="GAME MODES"; textSize=22f; setTextColor(0xFFFF1744.toInt()) })
        root.addView(TextView(this).apply { text="Pilih game untuk membuka pengaturan grafis/per-game yang sudah tersedia. Pengaturan Android tidak menjamin perubahan pada engine internal setiap game."; setTextColor(0xFFAAAAAA.toInt()) })
        val store=GameProfileStore(this)
        store.loadAll().forEach { profile -> root.addView(Button(this).apply { text=profile.displayName; setOnClickListener { startActivity(android.content.Intent(this@ModeHubActivity,GameCustomizeActivity::class.java).putExtra(GameCustomizeActivity.EXTRA_GAME_ID,profile.id)) } }) }
        setContentView(root)
    }
}
