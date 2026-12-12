package com.gamespace.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import java.util.concurrent.Executors

/** User-facing controls for app persistence and Shizuku self-protection. */
class GameProtectionActivity : GameSuiteActivity() {
    private val io = Executors.newSingleThreadExecutor()
    private var refreshing = false
    private lateinit var masterSwitch: SwitchCompat
    private val featureSwitches = mutableMapOf<GameProtectionController.Feature, SwitchCompat>()
    private val featureStatus = mutableMapOf<GameProtectionController.Feature, TextView>()
    private lateinit var batteryStatus: TextView
    private lateinit var bootSwitch: SwitchCompat
    private lateinit var taskSwitch: SwitchCompat

    private val bg = 0xFF090D16.toInt()
    private val cardColor = 0xFF141C29.toInt()
    private val accent = 0xFFFF4268.toInt()
    private val mainText = 0xFFF0F3F8.toInt()
    private val muted = 0xFF98A5B8.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        refreshBatteryStatus()
        refreshSwitches()
    }

    override fun onResume() {
        super.onResume()
        if (::batteryStatus.isInitialized) refreshBatteryStatus()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setBackgroundColor(bg)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(actionButton("‹  LIBRARY") { finish() }, LinearLayout.LayoutParams(dp(104), dp(40)))
        top.addView(label("APP PROTECTION", mainText, 18f, true),
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(14) })
        root.addView(top)
        root.addView(label("PERSISTENCE  /  SHIZUKU CONTROL  /  ROM GUIDE", muted, 9f), margin(bottom = 10))

        val scroll = ScrollView(this).apply { isFillViewport = false; clipToPadding = false }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(18))
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        body.addView(infoCard(
            "DEVICE RELIABILITY",
            "Pengaturan ini membantu CUBEREACTOR bertahan dari pembatasan baterai dan task manager OEM. Android tetap dapat menghentikan proses karena kebijakan sistem, force-stop, memori, atau pembatasan vendor."
        ), margin(bottom = 9))

        val batteryCard = card()
        batteryCard.addView(label("BATTERY OPTIMIZATION EXEMPTION", accent, 11f, true))
        batteryStatus = label("Memeriksa status…", mainText, 13f, true).apply {
            setPadding(0, dp(7), 0, dp(7))
        }
        batteryCard.addView(batteryStatus)
        batteryCard.addView(label(
            "Permintaan pengecualian membuka konfirmasi sistem Android. CUBEREACTOR tidak dapat memberi dirinya izin ini secara diam-diam.",
            muted, 10f
        ))
        batteryCard.addView(actionButton("REQUEST EXEMPTION") { requestBatteryExemption() }, margin(top = 10))
        body.addView(batteryCard, margin(bottom = 9))

        val startupCard = card()
        startupCard.addView(label("STARTUP & TASK RECOVERY", accent, 11f, true))
        bootSwitch = addSwitchRow(
            startupCard, "Auto-Start on Boot",
            "Mulai Game Monitor setelah perangkat selesai boot. Tidak membuka layar aplikasi.",
            GameProtectionController.isAutoStartOnBootEnabled(this)
        ) { enabled ->
            GameProtectionController.setAutoStartOnBootEnabled(this, enabled)
            Toast.makeText(this, if (enabled) "Auto-Start on Boot aktif" else "Auto-Start on Boot nonaktif", Toast.LENGTH_SHORT).show()
        }
        addDivider(startupCard)
        taskSwitch = addSwitchRow(
            startupCard, "Restart on Task Removed",
            "Meminta Game Monitor tetap dimulai ulang ketika task CUBEREACTOR disapu dari Recent Apps, selama Android mengizinkan.",
            GameProtectionController.isRestartOnTaskRemovedEnabled(this)
        ) { enabled ->
            GameProtectionController.setRestartOnTaskRemovedEnabled(this, enabled)
            Toast.makeText(this, if (enabled) "Task recovery aktif" else "Task recovery nonaktif", Toast.LENGTH_SHORT).show()
        }
        body.addView(startupCard, margin(bottom = 9))

        val selfCard = card()
        selfCard.addView(label("SELF PROTECTION VIA SHIZUKU", accent, 11f, true))
        selfCard.addView(label(
            "Kebijakan diterapkan untuk package CUBEREACTOR sendiri, bukan package game. Setiap perubahan menyimpan nilai awal dan diverifikasi sebelum ditandai aktif.",
            muted, 10f
        ), margin(top = 5, bottom = 7))
        masterSwitch = addSwitchRow(
            selfCard, "Enable Self Protection",
            "Aktifkan atau pulihkan tiga perlindungan di bawah sekaligus.",
            GameProtectionController.allFeaturesEnabled(this)
        ) { enabled -> if (!refreshing) runFeatureBatch(enabled) }
        addDivider(selfCard)

        GameProtectionController.Feature.values().forEach { feature ->
            val copy = featureCopy(feature)
            val status = label(
                if (GameProtectionController.isFeatureEnabled(this, feature)) "ENABLED · status akan diverifikasi" else "OFF",
                muted, 9f
            )
            featureStatus[feature] = status
            val toggle = addSwitchRow(
                selfCard, copy.first, copy.second,
                GameProtectionController.isFeatureEnabled(this, feature)
            ) { enabled -> if (!refreshing) runFeatureChange(feature, enabled) }
            featureSwitches[feature] = toggle
            selfCard.addView(status.apply { setPadding(dp(13), 0, 0, dp(5)) })
            if (feature != GameProtectionController.Feature.BACKGROUND_EXECUTION) addDivider(selfCard)
        }
        selfCard.addView(actionButton("CONNECT / CHECK SHIZUKU") { connectShizuku() }, margin(top = 10))
        body.addView(selfCard, margin(bottom = 9))

        val guide = card()
        guide.addView(label("ROM WHITELIST GUIDE", accent, 11f, true))
        guide.addView(label(
            "Nama menu berbeda pada setiap merek dan versi Android. Cari opsi yang setara; tidak semua ROM menyediakan semuanya.",
            muted, 10f
        ), margin(top = 5, bottom = 8))
        guide.addView(guideStep("01", "APP BATTERY", "Settings → Apps → CUBEREACTOR → Battery / App battery usage → pilih Unrestricted atau Allow background activity jika tersedia."))
        guide.addView(guideStep("02", "LOCK RECENT APPS", "Buka Recent Apps. Pada ROM yang mendukung, tekan-tahan kartu CUBEREACTOR atau gunakan ikon gembok / swipe-down untuk mengunci aplikasi agar tidak ikut dibersihkan oleh tombol Clear All."))
        guide.addView(guideStep("03", "AUTOSTART", "Cari Settings → Apps → Special app access / Auto-start / Startup manager, lalu izinkan CUBEREACTOR. Nama dan lokasi menu mengikuti ROM."))
        guide.addView(guideStep("04", "BACKGROUND LIMITS", "Periksa Battery Saver, Sleeping apps, Deep sleeping apps, atau Background restrictions. Keluarkan CUBEREACTOR dari daftar pembatasan bila memang tersedia."))
        guide.addView(label(
            "Panduan ini manual dan bukan jaminan. Lock Recent Apps dan Autostart hanya tersedia pada sebagian ROM; Android tetap memiliki kendali akhir atas proses.",
            muted, 10f
        ), margin(top = 7))
        body.addView(guide)

        setContentView(root)
    }

    private fun runFeatureChange(feature: GameProtectionController.Feature, enabled: Boolean) {
        featureSwitches[feature]?.isEnabled = false
        masterSwitch.isEnabled = false
        io.execute {
            val result = runCatching {
                GameProtectionController.setFeatureEnabled(this, feature, enabled)
            }.getOrElse { GameProtectionController.Result(false, it.message ?: "Operasi gagal.") }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                featureSwitches[feature]?.isEnabled = true
                masterSwitch.isEnabled = true
                refreshSwitches()
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun runFeatureBatch(enabled: Boolean) {
        masterSwitch.isEnabled = false
        featureSwitches.values.forEach { it.isEnabled = false }
        io.execute {
            val result = runCatching {
                GameProtectionController.setAllFeaturesEnabled(this, enabled)
            }.getOrElse { GameProtectionController.Result(false, it.message ?: "Operasi gagal.") }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                masterSwitch.isEnabled = true
                featureSwitches.values.forEach { it.isEnabled = true }
                refreshSwitches()
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshSwitches() {
        refreshing = true
        featureSwitches.forEach { (feature, toggle) ->
            toggle.isChecked = GameProtectionController.isFeatureEnabled(this, feature)
            featureStatus[feature]?.text = if (toggle.isChecked) {
                "ENABLED · auto-recovery dipantau saat Game Monitor berjalan"
            } else "OFF"
        }
        masterSwitch.isChecked = GameProtectionController.allFeaturesEnabled(this)
        bootSwitch.isChecked = GameProtectionController.isAutoStartOnBootEnabled(this)
        taskSwitch.isChecked = GameProtectionController.isRestartOnTaskRemovedEnabled(this)
        refreshing = false
    }

    private fun refreshBatteryStatus() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        batteryStatus.text = if (power.isIgnoringBatteryOptimizations(packageName)) {
            "EXEMPT · Android tidak mengoptimalkan baterai CUBEREACTOR"
        } else "NOT EXEMPT · optimasi baterai masih berlaku"
    }

    private fun requestBatteryExemption() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (power.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Battery optimization exemption sudah aktif.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:" + packageName)
            })
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Halaman pengaturan baterai tidak tersedia pada ROM ini.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun connectShizuku() {
        when (ShizukuManager.refreshStatus(this, autoBind = false).state) {
            ShizukuManager.ConnectionState.NOT_INSTALLED ->
                Toast.makeText(this, "Install Shizuku terlebih dahulu.", Toast.LENGTH_LONG).show()
            ShizukuManager.ConnectionState.NOT_RUNNING -> {
                if (!ShizukuManager.openShizukuApp(this)) {
                    Toast.makeText(this, "Mulai layanan Shizuku melalui Wireless debugging atau root.", Toast.LENGTH_LONG).show()
                }
            }
            ShizukuManager.ConnectionState.PERMISSION_REQUIRED -> ShizukuManager.requestPermission()
            ShizukuManager.ConnectionState.READY ->
                Toast.makeText(this, "Shizuku siap.", Toast.LENGTH_SHORT).show()
            else -> Toast.makeText(this, ShizukuManager.lastError() ?: "Periksa koneksi Shizuku.", Toast.LENGTH_LONG).show()
        }
    }

    private fun featureCopy(feature: GameProtectionController.Feature): Pair<String, String> = when (feature) {
        GameProtectionController.Feature.DOZE_WHITELIST ->
            "Doze Whitelist" to "Meminta Android mengecualikan CUBEREACTOR dari idle Doze."
        GameProtectionController.Feature.STANDBY_ACTIVE ->
            "Standby ACTIVE" to "Menjaga app inactive=false dan standby bucket ACTIVE."
        GameProtectionController.Feature.BACKGROUND_EXECUTION ->
            "Background Execution" to "Meminta AppOps RUN_ANY_IN_BACKGROUND=allow."
    }

    private fun guideStep(number: String, title: String, description: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(7), dp(4), dp(7))
            gravity = Gravity.TOP
        }
        row.addView(label(number, accent, 13f, true), LinearLayout.LayoutParams(dp(34), -2))
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(label(title, mainText, 11f, true))
        copy.addView(label(description, muted, 10f), margin(top = 3))
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    private fun infoCard(title: String, description: String): View = card().apply {
        addView(label(title, accent, 11f, true))
        addView(label(description, muted, 10f), margin(top = 6))
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(13), dp(12), dp(13), dp(12))
        background = GameSuiteLineDrawable(accent, dp(13).toFloat(), cardColor, 0.45f)
    }

    private fun addSwitchRow(
        parent: LinearLayout, title: String, description: String, initial: Boolean,
        onChanged: (Boolean) -> Unit
    ): SwitchCompat {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(8), dp(1), dp(8))
        }
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(label(title, mainText, 12f, true))
        copy.addView(label(description, muted, 9f), margin(top = 3))
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = SwitchCompat(this).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, enabled ->
                if (!refreshing) onChanged(enabled)
            }
        }
        row.addView(toggle, LinearLayout.LayoutParams(dp(54), dp(40)))
        parent.addView(row)
        return toggle
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(0xFF354253.toInt()) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(3); bottomMargin = dp(3) })
    }

    private fun actionButton(textValue: String, action: () -> Unit) = Button(this).apply {
        text = textValue
        textSize = 9f
        isAllCaps = false
        setTextColor(mainText)
        background = GameSuiteLineDrawable(accent, dp(9).toFloat(), 0xFF202838.toInt(), 0.8f)
        setOnClickListener { action() }
    }

    private fun label(value: String, color: Int, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun margin(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(top); bottomMargin = dp(bottom)
    }
}
