package com.gamespace.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.concurrent.thread

/** Landscape per-game hub. Only exposes controls backed by real Android APIs or existing managers. */
class GameSettingsActivity : GameSuiteActivity() {
    companion object {
        const val EXTRA_GAME_ID = "game_id"
        const val EXTRA_REVEAL_FROM_DEPLOY = "reveal_from_deploy"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var profile: GameProfile
    private lateinit var stats: SystemStatsReader
    private lateinit var body: LinearLayout
    private val navButtons = mutableMapOf<Page, Button>()
    private var page = Page.GRAPHICS
    private var batteryRegistered = false
    private var batteryIntent: Intent? = null
    @Volatile private var fpsSampling = false
    private enum class Page { GRAPHICS, PERFORMANCE, BATTERY }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            batteryIntent = intent
            if (page == Page.BATTERY) handler.post { if (!isFinishing && !isDestroyed) renderPage() }
        }
    }

    private val performanceTick = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed || page != Page.PERFORMANCE) return
            val snap = stats.snapshot(null)
            val cpu = snap.cpuUsagePercent
            val ramPercent = if (snap.ramTotalMb > 0) snap.ramUsedMb * 100f / snap.ramTotalMb else null
            body.findViewWithTag<TextView>("cpu_value")?.text = cpu?.let { String.format(Locale.US, "%.0f%%", it) } ?: "N/A"
            body.findViewWithTag<TextView>("gpu_value")?.text = snap.gpuClockMhz?.let { "$it MHz" } ?: "N/A"
            body.findViewWithTag<TextView>("ram_value")?.text = "${snap.ramUsedMb} / ${snap.ramTotalMb} MB"
            body.findViewWithTag<PerfGraphView>("perf_graph")?.pushSample(cpu, ramPercent)
            val pkg = profile.packageName
            if (!fpsSampling && pkg != null && PrivilegedExec.isAvailable()) {
                fpsSampling = true
                thread(name = "gamesuite-fps-sample") {
                    val fps = PrivilegedExec.estimateFps(pkg)
                    runOnUiThread {
                        fpsSampling = false
                        if (!isFinishing && !isDestroyed && page == Page.PERFORMANCE) body.findViewWithTag<TextView>("fps_value")?.text = fps?.let { "$it FPS*" } ?: "N/A"
                    }
                }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val gameId = intent.getStringExtra(EXTRA_GAME_ID)
        profile = GameProfileStore(this).loadAll().firstOrNull { it.id == gameId } ?: run { finish(); return }
        stats = SystemStatsReader(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(0xE908080B.toInt())
        }
        val sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(10), dp(4))
            background = GameSuiteLineDrawable(
                GameSuiteTheme.color(this@GameSettingsActivity), dp(14).toFloat(), 0xE8101118.toInt(), 0.36f
            )
        }
        sidebar.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.cube_reactor_profile)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(7), dp(7), dp(7), dp(14))
            contentDescription = "CubeReactor reactor core"
        }, LinearLayout.LayoutParams(-1, dp(70)))
        listOf(
            Triple("▥", "GRAFIS", Page.GRAPHICS),
            Triple("◉", "PERFORMA", Page.PERFORMANCE),
            Triple("▣", "BATERAI", Page.BATTERY)
        ).forEach { (glyph, label, target) ->
            val item = Button(this).apply {
                text = "$glyph  $label"
                isAllCaps = false
                textSize = 10f
                setTextColor(0xFFBFC0C8.toInt())
                background = GameSuiteTheme.buttonBackground(this@GameSettingsActivity, 9f, 0xCC11131A.toInt(), 0.42f)
                setOnClickListener { page = target; renderPage() }
            }
            navButtons[target] = item
            sidebar.addView(item, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(7) })
        }
        sidebar.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        sidebar.addView(Button(this).apply {
            text = "‹ KEMBALI"
            isAllCaps = false
            textSize = 10f
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, dp(42)))
        root.addView(sidebar, LinearLayout.LayoutParams(dp(126), -1))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(2), dp(2), 0)
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        header.addView(TextView(this).apply {
            text = "CUBEREACTOR  /  ${profile.displayName.uppercase(Locale.getDefault())}"
            textSize = 16f
            setTextColor(0xFFFF1744.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        content.addView(header)
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(8)) }
        scroll.addView(body)
        content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(content, LinearLayout.LayoutParams(0, -1, 1f))
        setContentView(root)
        if (intent.getBooleanExtra(EXTRA_REVEAL_FROM_DEPLOY, false) &&
            android.animation.ValueAnimator.areAnimatorsEnabled()) {
            root.alpha = 0f
            root.translationY = dp(14).toFloat()
            root.scaleX = 0.985f
            root.scaleY = 0.985f
            root.post {
                root.animate().cancel()
                root.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(560L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.35f))
                    .start()
            }
        }
        renderPage()
    }

    private fun renderPage() {
        navButtons.forEach { (target, button) ->
            val selected = target == page
            button.tag = if (selected) "gs-primary-button" else "gs-quiet-button"
            button.setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFFBFC0C8.toInt())
            button.background = GameSuiteLineDrawable(
                GameSuiteTheme.color(this), dp(9).toFloat(),
                if (selected) 0xE51A1B23.toInt() else 0xCC11131A.toInt(),
                if (selected) 1.0f else 0.24f
            )
            button.elevation = 0f
        }
        body.removeAllViews()
        when (page) {
            Page.GRAPHICS -> renderGraphics()
            Page.PERFORMANCE -> renderPerformance()
            Page.BATTERY -> renderBattery()
        }
        handler.removeCallbacks(performanceTick)
        if (page == Page.PERFORMANCE) handler.post(performanceTick)
    }

    private fun renderGraphics() {
        val rates = DisplayController.supportedRefreshRates(this)
        val current = DisplayController.currentRefreshRate(this)
        body.addView(section("GRAFIS & DISPLAY"))
        body.addView(info("Refresh rate layar", String.format(Locale.US, "Saat ini %.1f Hz · pilihan perangkat: %s", current, if (rates.isEmpty()) "tidak terdeteksi" else rates.joinToString { "${it.toInt()} Hz" })))
        body.addView(action("BUKA PERFORMANCE TUNER") {
            startActivity(Intent(this, GamePerformanceActivity::class.java).putExtra(GamePerformanceActivity.EXTRA_GAME_ID, profile.id))
        })
        body.addView(info("FPS cap / Game Mode", "Android tidak menyediakan API publik universal untuk memaksa batas FPS atau mengubah mode internal game. Downscale dan Game Mode intervention tersedia di Performance Tuner jika didukung perangkat."))
        body.addView(action("BUKA PENGATURAN TAMBAHAN GAME") {
            startActivity(Intent(this, GameCustomizeActivity::class.java).putExtra(GameCustomizeActivity.EXTRA_GAME_ID, profile.id))
        })
        body.addView(info("Pengaturan tambahan", "Crosshair, preset warna, auto-apply, dan Performance Tuner dikelola dari pengaturan game. Fitur tuning sistem menggunakan Shizuku saja, tanpa root fallback."))
    }

    private fun renderPerformance() {
        body.addView(section("LIVE PERFORMANCE · SAMPLE 1 DETIK"))
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        metrics.addView(metric("CPU", "N/A", "cpu_value"), LinearLayout.LayoutParams(0, dp(72), 1f))
        metrics.addView(metric("GPU CLOCK", "N/A", "gpu_value"), LinearLayout.LayoutParams(0, dp(72), 1f))
        metrics.addView(metric("RAM", "N/A", "ram_value"), LinearLayout.LayoutParams(0, dp(72), 1f))
        metrics.addView(metric("FPS*", "N/A", "fps_value"), LinearLayout.LayoutParams(0, dp(72), 1f))
        body.addView(metrics)
        body.addView(info("Grafik 60 sampel terakhir", "Garis CPU dan RAM berasal dari pembacaan sistem nyata setiap detik. FPS* adalah estimasi dumpsys gfxinfo melalui Shizuku/root; tanpa akses privileged atau data frame yang tersedia, nilainya N/A. GPU clock juga N/A bila node vendor tidak dapat dibaca."))
        body.addView(PerfGraphView(this).apply { tag = "perf_graph"; setBackgroundColor(0xFF111116.toInt()) }, LinearLayout.LayoutParams(-1, dp(180)))
        body.addView(action("BERSIHKAN RAM · UKUR HASIL NYATA") {
            if (RamCleaner.isThirdPartyCleanupRestricted() &&
                !ShizukuFeatureGate.requireReady(this, "RAM Cleanup")) return@action
            body.addView(info("Status pembersihan", "Memproses aplikasi cached yang aman…"))
            thread(name = "gamesuite-game-settings-ram-clean") {
                val result = RamCleaner.cleanAllDetailed(this)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && page == Page.PERFORMANCE) {
                        Toast.makeText(this, when {
                            result.restrictedByAndroid -> "Android membatasi pembersihan aplikasi lain pada versi ini"
                            result.attemptedApps == 0 -> "Tidak ada aplikasi cached yang aman untuk dihentikan"
                            else -> "${result.attemptedApps} aplikasi diproses · RAM tersedia berubah ${result.freedMb} MB"
                        }, Toast.LENGTH_LONG).show()
                        renderPage()
                    }
                }
            }
        })
        body.addView(section("APLIKASI LATAR YANG DAPAT DIAKSES"))
        val apps = RamCleaner.listBackgroundApps(this)
        if (apps.isEmpty()) body.addView(info("Daftar aplikasi", if (RamCleaner.canCleanThirdPartyApps()) "Tidak ada proses cached pihak ketiga yang aman saat ini." else "Android membatasi akses penghentian aplikasi lain. Tidak ada daftar palsu yang ditampilkan."))
        apps.forEach { app ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(6), dp(6), dp(6)); setBackgroundColor(0xAA17171D.toInt()); layoutParams = LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(5) } }
            line.addView(TextView(this).apply { text = "${app.label} · ${app.estimatedMb} MB"; setTextColor(-1); textSize = 11f }, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(Button(this).apply { text = "HENTIKAN"; textSize = 9f; setOnClickListener {
                if (RamCleaner.isThirdPartyCleanupRestricted() &&
                    !ShizukuFeatureGate.requireReady(this@GameSettingsActivity, "RAM Cleanup")) return@setOnClickListener
                thread(name = "gamesuite-stop-${app.packageName}") {
                    val stopped = RamCleaner.killBackground(this@GameSettingsActivity, app.packageName)
                    runOnUiThread { if (!isFinishing && !isDestroyed) { Toast.makeText(this@GameSettingsActivity, if (stopped) "Permintaan hentikan dikirim" else "Android menolak penghentian proses", Toast.LENGTH_SHORT).show(); if (page == Page.PERFORMANCE) renderPage() } }
                }
            } })
            body.addView(line)
        }
        body.addView(info("Catatan RAM", "Daftar dan hasil berasal dari proses serta pembacaan memori Android. Android dapat membatasi penghentian aplikasi; CUBEREACTOR tidak menjanjikan RAM kosong atau peningkatan FPS."))
    }

    private fun renderBattery() {
        if (!batteryRegistered) {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            batteryRegistered = true
            batteryIntent = registerReceiver(batteryReceiver, filter)
        }
        val i = batteryIntent
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val temp = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it >= 0 }?.let { String.format(Locale.US, "%.1f°C", it / 10f) } ?: "N/A"
        val voltage = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.2f V", it / 1000f) } ?: "N/A"
        val health = when (i?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "BAIK"; BatteryManager.BATTERY_HEALTH_OVERHEAT -> "OVERHEAT"; BatteryManager.BATTERY_HEALTH_DEAD -> "DEAD"; BatteryManager.BATTERY_HEALTH_COLD -> "COLD"; BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "OVER VOLTAGE"; else -> "N/A"
        }
        val status = when (i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "MENGISI"; BatteryManager.BATTERY_STATUS_FULL -> "PENUH"; BatteryManager.BATTERY_STATUS_DISCHARGING -> "MENGGUNAKAN BATERAI"; BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "TIDAK MENGISI"; else -> "UNKNOWN"
        }
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val currentMicroAmp = if (android.os.Build.VERSION.SDK_INT >= 21) bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) else Int.MIN_VALUE
        val current = if (currentMicroAmp != Int.MIN_VALUE && currentMicroAmp != 0) String.format(Locale.US, "%.0f mA", currentMicroAmp / 1000f) else "N/A"
        val saver = (getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode
        body.addView(section("BATTERY TELEMETRY"))
        body.addView(metric("LEVEL", if (pct >= 0) "$pct%" else "N/A", "battery_level"))
        body.addView(info("Suhu", temp))
        body.addView(info("Tegangan", voltage))
        body.addView(info("Arus baterai", current))
        body.addView(info("Kesehatan", health))
        body.addView(info("Status", status))
        body.addView(info("Hemat baterai sistem", if (saver) "AKTIF" else "NONAKTIF"))
        body.addView(action("KELOLA HEMAT BATERAI DI ANDROID") {
            try { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        })
        body.addView(info("Kontrol baterai", "Android tidak mengizinkan aplikasi biasa menyalakan/mematikan Battery Saver secara langsung. Tombol di atas membuka pengaturan sistem; status di halaman ini dibaca langsung dari PowerManager."))
    }

    private fun section(text: String) = TextView(this).apply { this.text = text; textSize = 16f; setTextColor(0xFFFF1744.toInt()); typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(0, dp(8), 0, dp(10)) }
    private fun info(label: String, value: String) = TextView(this).apply { text = "$label\n$value"; textSize = 12f; setTextColor(0xFFE8E8EC.toInt()); setPadding(dp(12), dp(10), dp(12), dp(10)); setBackgroundColor(0xAA17171D.toInt()); layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) } }
    private fun metric(label: String, value: String, tagName: String) = TextView(this).apply { tag = tagName; text = "$label\n$value"; textSize = 12f; setTextColor(0xFFFFFFFF.toInt()); setPadding(dp(10), dp(10), dp(8), dp(10)); setBackgroundColor(0xCC1A1A22.toInt()); layoutParams = LinearLayout.LayoutParams(-1, dp(72)).apply { bottomMargin = dp(6) } }
    private fun action(label: String, click: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(0xFFFFFFFF.toInt())
        background = GameSuiteTheme.buttonBackground(this@GameSettingsActivity, 9f, 0xE4101219.toInt(), 0.9f)
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onResume() {
        super.onResume()
        if (page == Page.PERFORMANCE) { handler.removeCallbacks(performanceTick); handler.post(performanceTick) }
    }

    override fun onPause() { handler.removeCallbacks(performanceTick); super.onPause() }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); if (batteryRegistered) try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}; super.onDestroy() }
}
