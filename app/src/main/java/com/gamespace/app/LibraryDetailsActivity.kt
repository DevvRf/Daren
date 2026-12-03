package com.gamespace.app

import android.content.Context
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

class NetworkDetailsActivity : GameSuiteActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val history = mutableListOf<Long>()
    private lateinit var value: TextView
    private lateinit var historyText: TextView
    private lateinit var graph: PingHistoryGraph
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(28,24,28,24); setBackgroundColor(0xFF08080B.toInt()) }
        value = TextView(this).apply { text="TCP LATENCY: N/A"; textSize=24f; setTextColor(-1) }
        historyText = TextView(this).apply { setTextColor(0xFFAAAAAA.toInt()); textSize=13f }
        graph = PingHistoryGraph(this).apply { layoutParams=LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,150) }
        val run = Button(this).apply { text="TEST NOW"; setOnClickListener { runTest() } }
        root.addView(TextView(this).apply { text="NETWORK DETAILS"; textSize=20f; setTextColor(0xFFFF1744.toInt()) })
        root.addView(value); root.addView(TextView(this).apply { text="Method: TCP connect handshake to 8.8.8.8:53. This is not ICMP and is not the latency to a specific game server."; setTextColor(0xFFAAAAAA.toInt()); textSize=12f })
        root.addView(TextView(this).apply { text="Connection: ${connectionType()}"; setTextColor(0xFFAAAAAA.toInt()) })
        root.addView(run); root.addView(graph); root.addView(historyText); setContentView(root)
        runTest()
    }
    private fun runTest() { value.text="TESTING…"; executor.execute { val r=PingMonitor.measure(); runOnUiThread {
        if (r.ms != null) { history.add(r.ms); if(history.size>20)history.removeAt(0); value.text="${r.ms} ms · ${r.quality}" }
        else value.text="N/A · CONNECTION FAILED"
        historyText.text="Recent real samples (ms):\n" + if(history.isEmpty()) "No successful samples" else history.joinToString("   ·   ")
        graph.submit(history)
    } } }
    private fun connectionType(): String {
        val cm=getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network=cm.activeNetwork ?: return "Offline / unavailable"
        val caps=cm.getNetworkCapabilities(network) ?: return "Unknown"
        return when { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"; caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"; else -> "Other" }
    }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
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
