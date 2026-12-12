package com.gamespace.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Central diagnostics and per-game tuning workspace.
 * Sensor values come from Android/system readers; hidden sensors stay N/A.
 * Display preferences are verified against the active Android display mode.
 */
class GameLabActivity : GameSuiteActivity() {

    private data class LabTool(
        val index: String,
        val title: String,
        val detail: String,
        val iconKind: String,
        val launch: () -> Unit
    )

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val statsExecutor = Executors.newSingleThreadExecutor()
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val commandExecutor = Executors.newSingleThreadExecutor()
    private lateinit var statsReader: SystemStatsReader
    private val accent by lazy { GameSuiteTheme.color(this) }

    private var screenActive = false
    private var statsInFlight = false
    private var networkTestInProgress = false
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

    private lateinit var cpuValue: TextView
    private lateinit var memoryValue: TextView
    private lateinit var batteryValue: TextView
    private lateinit var displayValue: TextView
    private lateinit var cpuDetail: TextView
    private lateinit var memoryDetail: TextView
    private lateinit var batteryDetail: TextView
    private lateinit var displayDetail: TextView
    private lateinit var thermalStatus: TextView
    private lateinit var thermalDetail: TextView
    private lateinit var gpuStatus: TextView
    private lateinit var graph: PerfGraphView
    private lateinit var profileContainer: LinearLayout
    private lateinit var refreshRateStatus: TextView
    private lateinit var refreshRateContainer: LinearLayout
    private lateinit var pingStatus: TextView
    private lateinit var pingButton: TextView

    private val statsPulse = object : Runnable {
        override fun run() {
            if (!screenActive || isFinishing || isDestroyed) return
            readTelemetry()
            handler.postDelayed(this, 2400L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        statsReader = SystemStatsReader(applicationContext)
        setContentView(buildScreen())
        renderGameProfiles()
        renderRefreshRates()
        updateThermalStatus()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun buildScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(9), dp(17), dp(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(5, 8, 14), Color.rgb(13, 11, 18), Color.rgb(5, 8, 14))
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val reactorMark = ImageView(this).apply {
            setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "CubeReactor reactor core"
            background = GameSuiteLineDrawable(accent, dp(9).toFloat(), 0xE9161720.toInt(), 0.9f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        header.addView(reactorMark, LinearLayout.LayoutParams(dp(43), dp(39)))
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        brand.addView(text("CUBEREACTOR", 12f, Color.WHITE, true, 0.10f))
        brand.addView(text("GAME LAB  /  PERFORMANCE & DEVICE TOOLS", 8f, accent, true, 0.10f))
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(text("LIVE DEVICE READOUTS", 8f, 0xFF9AA6B7.toInt(), true, 0.08f))
        header.addView(actionText("‹  LIBRARY", false) { finish() },
            LinearLayout.LayoutParams(dp(105), dp(36)).apply { marginStart = dp(12) })
        root.addView(header, LinearLayout.LayoutParams(-1, dp(43)))
        root.addView(separator(), LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(6)
            bottomMargin = dp(9)
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        content.addView(buildHeroCard(), margin(bottom = 9))
        content.addView(buildTelemetryRow(), margin(bottom = 9))

        val workArea = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        workArea.addView(buildPerformanceWorkbench(),
            LinearLayout.LayoutParams(0, -2, 1.08f).apply { marginEnd = dp(7) })
        workArea.addView(buildToolsPanel(), LinearLayout.LayoutParams(0, -2, 0.92f))
        content.addView(workArea, margin(bottom = 9))

        content.addView(buildTelemetryGraphCard(), margin(bottom = 9))
        content.addView(buildDisplayControlCard(), margin(bottom = 9))
        content.addView(buildNetworkCheckCard())
        content.addView(text(
            "READOUTS ARE DEVICE-REPORTED  •  N/A MEANS ANDROID OR THE VENDOR DOES NOT EXPOSE THAT SENSOR",
            7f, 0xFF727D8C.toInt(), false, 0.08f
        ).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) })
        return root
    }

    private fun buildHeroCard(): View {
        val hero = panel(18, 0xF20C111B.toInt(), 0.9f).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(17), dp(12), dp(17), dp(12))
        }
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(text("GAME CONTROL  /  DEVICE STATUS", 8f, accent, true, 0.14f))
        copy.addView(text("GAME CONTROL ROOM", 24f, Color.WHITE, true, 0.015f), margin(top = 3))
        copy.addView(text(
            "Inspect the device, diagnose weak points, and tune each game from one workspace.",
            9f, 0xFFAAB4C2.toInt(), false, 0f
        ), margin(top = 4))
        hero.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))

        val badge = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GameSuiteLineDrawable(accent, dp(12).toFloat(), 0xC9161721.toInt(), 0.44f)
        }
        badge.addView(text("GAME LAB", 9f, Color.WHITE, true, 0.13f))
        badge.addView(text("DEVICE TOOLKIT", 7f, accent, true, 0.11f), margin(top = 3))
        hero.addView(badge, LinearLayout.LayoutParams(dp(142), dp(55)))
        return hero
    }

    private fun buildTelemetryRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val cpu = metricCard("CPU LOAD", "--", "Sampling system load").also {
            cpuValue = it.first
            cpuDetail = it.second
        }
        val memory = metricCard("MEMORY", "--", "Used / total RAM").also {
            memoryValue = it.first
            memoryDetail = it.second
        }
        val battery = metricCard("BATTERY", "--", "Level / temperature").also {
            batteryValue = it.first
            batteryDetail = it.second
        }
        val display = metricCard("DISPLAY", "--", "Current refresh rate").also {
            displayValue = it.first
            displayDetail = it.second
        }
        listOf(cpu, memory, battery, display).forEachIndexed { index, item ->
            row.addView(item.third, LinearLayout.LayoutParams(0, dp(78), 1f).apply {
                if (index < 3) marginEnd = dp(7)
            })
        }
        return row
    }

    private fun metricCard(title: String, value: String, detail: String): Triple<TextView, TextView, View> {
        val card = panel(12, 0xE9121722.toInt(), 0.34f).apply {
            setPadding(dp(11), dp(9), dp(10), dp(8))
        }
        card.addView(text(title, 8f, 0xFF98A5B7.toInt(), true, 0.11f))
        val valueView = text(value, 20f, Color.WHITE, true, 0f)
        card.addView(valueView, margin(top = 3))
        val detailView = text(detail, 7.5f, 0xFF9BA7B7.toInt(), false, 0f)
        card.addView(detailView, margin(top = 1))
        return Triple(valueView, detailView, card)
    }

    private fun buildPerformanceWorkbench(): View {
        val card = panel(16, 0xEC0D121C.toInt(), 0.48f)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title.addView(text("PERFORMANCE WORKBENCH", 9f, Color.WHITE, true, 0.11f))
        title.addView(text("PER-GAME PROFILES", 7f, 0xFF8E9AAC.toInt(), true, 0.12f), margin(top = 2))
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(actionText("＋ ADD GAME", true) {
            startActivity(Intent(this, AddGameActivity::class.java))
        }, LinearLayout.LayoutParams(dp(100), dp(31)))
        card.addView(header)
        card.addView(separator().apply { alpha = 0.65f }, margin(top = 8, bottom = 8))
        profileContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(profileContainer)

        val activeId = GameSessionManager.currentProfileId
        val activeProfile = activeId?.let { id ->
            GameProfileStore(this).loadAll().firstOrNull { it.id == id }
        }
        val session = activeProfile?.displayName ?: "NO ACTIVE GAME SESSION"
        val sessionStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(7))
            background = GameSuiteLineDrawable(accent, dp(9).toFloat(), 0xC9151922.toInt(), 0.25f)
        }
        sessionStrip.addView(text("SESSION", 7f, accent, true, 0.12f))
        sessionStrip.addView(text(session, 8f, 0xFFD9E0EA.toInt(), true, 0f),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        card.addView(sessionStrip, margin(top = 8))
        return card
    }

    private fun renderGameProfiles() {
        if (!::profileContainer.isInitialized) return
        profileContainer.removeAllViews()
        val profiles = GameProfileStore(this).loadAll()
        if (profiles.isEmpty()) {
            profileContainer.addView(text(
                "No game profiles yet. Add a game to create its tuning profile.",
                9f, 0xFF9AA6B7.toInt(), false, 0f
            ).apply { setPadding(dp(4), dp(12), dp(4), dp(12)) })
            return
        }
        profiles.forEachIndexed { index, profile ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(7), dp(7), dp(7))
                background = GameSuiteLineDrawable(
                    accent, dp(11).toFloat(),
                    if (index % 2 == 0) 0xD9161C28.toInt() else 0xC9111620.toInt(),
                    if (profile.id == GameSessionManager.currentProfileId) 0.62f else 0.22f
                )
            }
            val iconFrame = FrameLayout(this).apply {
                background = rounded(0xFF222B39.toInt(), dp(9).toFloat())
            }
            val icon = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                val drawable = profile.packageName?.let { pkg ->
                    runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()
                }
                if (drawable != null) setImageDrawable(drawable)
                else {
                    setImageDrawable(null)
                    background = rounded(0xFF222B39.toInt(), dp(9).toFloat())
                }
                contentDescription = profile.displayName + " icon"
            }
            iconFrame.addView(icon, FrameLayout.LayoutParams(-1, -1).apply {
                setMargins(dp(5), dp(5), dp(5), dp(5))
            })
            row.addView(iconFrame, LinearLayout.LayoutParams(dp(37), dp(37)))
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), 0, dp(5), 0)
            }
            info.addView(text(profile.displayName, 9.5f, Color.WHITE, true, 0f),
                LinearLayout.LayoutParams(-1, -2))
            info.addView(text(profile.packageName ?: "PACKAGE NOT SET", 7f,
                0xFF8996A7.toInt(), false, 0f), margin(top = 3))
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(actionText("TUNE  ›", false) {
                openPerformanceTuner(profile.id)
            }, LinearLayout.LayoutParams(dp(72), dp(31)))
            row.setOnClickListener { openPerformanceTuner(profile.id) }
            profileContainer.addView(row, margin(bottom = 6))
        }
    }

    private fun openPerformanceTuner(gameId: String) {
        startActivity(Intent(this, GamePerformanceActivity::class.java).apply {
            putExtra(GamePerformanceActivity.EXTRA_GAME_ID, gameId)
        })
    }

    private fun buildToolsPanel(): View {
        val card = panel(16, 0xEC0D121C.toInt(), 0.48f)
        val toolsHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toolsHeading.addView(HudLineIconView(this, "wrench", accent), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(7) })
        toolsHeading.addView(text("FIELD TOOLS", 9f, Color.WHITE, true, 0.12f))
        card.addView(toolsHeading)
        card.addView(text("DIAGNOSTICS  /  CONTROL MODULES", 7f, 0xFF8E9AAC.toInt(), true, 0.10f),
            margin(top = 2, bottom = 8))

        val tools = listOf(
            LabTool("01", "TOUCH LAB", "Multitouch & response sample", "touch") { launchModule(TouchTestActivity::class.java) },
            LabTool("02", "NETWORK INTEL", "Latency & connection details", "net") { launchModule(NetworkDetailsActivity::class.java) },
            LabTool("03", "THERMAL GUARD", "Android thermal state & sensors", "thermal") { launchModule(ThermalDetailsActivity::class.java) },
            LabTool("04", "DISPLAY CONTROL", "Actual refresh mode & settings", "display") { launchModule(DisplayControllerActivity::class.java) },
            LabTool("05", "DEVICE PASSPORT", "Hardware & Android details", "device") { launchModule(DeviceInfoActivity::class.java) },
            LabTool("06", "RAM MANAGER", "Memory overview & cleanup", "ram") { launchModule(RamCleanerActivity::class.java) },
            LabTool("07", "CROSSHAIR STUDIO", "Shape, color & size editor", "aim") { launchModule(CrosshairEditorActivity::class.java) },
            LabTool("08", "AMBIENT SPACE", "Offline ambience & sound", "ambient") { launchModule(AmbientSpaceActivity::class.java) },
            LabTool("09", "ACCESS MANAGER", "Shizuku & Root access status", "gear") { launchModule(AccessManagerActivity::class.java) }
        )
        tools.chunked(2).forEachIndexed { rowIndex, pair ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { columnIndex, tool ->
                line.addView(toolTile(tool), LinearLayout.LayoutParams(0, dp(70), 1f).apply {
                    if (columnIndex == 0) marginEnd = dp(6)
                })
            }
            if (pair.size == 1) line.addView(View(this), LinearLayout.LayoutParams(0, dp(66), 1f))
            card.addView(line, margin(bottom = if (rowIndex == tools.chunked(2).lastIndex) 0 else 6))
        }

        card.addView(separator().apply { alpha = 0.55f }, margin(top = 8, bottom = 7))
        val thermalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val thermalInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        thermalInfo.addView(text("THERMAL GUARD", 7f, accent, true, 0.12f))
        thermalDetail = text("Reading available temperature sensors…", 7f, 0xFF9AA6B7.toInt())
        thermalInfo.addView(thermalDetail, margin(top = 3))
        thermalRow.addView(thermalInfo, LinearLayout.LayoutParams(0, -2, 1f))
        thermalStatus = text("CHECKING", 10f, Color.WHITE, true, 0.05f)
        thermalRow.addView(thermalStatus)
        card.addView(thermalRow)
        gpuStatus = text("GPU CLOCK  ·  CHECKING", 7f, 0xFF8A96A6.toInt())
        card.addView(gpuStatus, margin(top = 5))
        return card
    }

    private fun toolTile(tool: LabTool): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(6), dp(7), dp(6))
            background = GameSuiteLineDrawable(accent, dp(10).toFloat(), 0xD9151B26.toInt(), 0.24f)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                animate().scaleX(0.985f).scaleY(0.985f).setDuration(75L).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                    tool.launch()
                }.start()
            }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(HudLineIconView(this, tool.iconKind, accent), LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(6) })
        top.addView(text(tool.index, 7f, accent, true, 0.12f),
            LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(text("OPEN  ↗", 6.5f, 0xFF8591A2.toInt(), true, 0.07f))
        tile.addView(top)
        tile.addView(text(tool.title, 8.5f, Color.WHITE, true, 0.06f), margin(top = 3))
        tile.addView(text(tool.detail, 6.5f, 0xFF94A0B0.toInt(), false, 0f), margin(top = 2))
        return tile
    }

    private fun buildTelemetryGraphCard(): View {
        val card = panel(15, 0xE90C111B.toInt(), 0.38f)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("LIVE PERFORMANCE TRACE", 9f, Color.WHITE, true, 0.12f),
            LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(text("REAL SAMPLES  /  60-POINT WINDOW", 7f, accent, true, 0.08f))
        card.addView(header)
        graph = PerfGraphView(this).apply {
            background = rounded(0x99101622.toInt(), dp(9).toFloat())
        }
        card.addView(graph, LinearLayout.LayoutParams(-1, dp(76)).apply {
            topMargin = dp(8)
        })
        val legend = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        legend.addView(dotLegend(0xFF5CF2C0.toInt(), "CPU LOAD"),
            LinearLayout.LayoutParams(-2, -2))
        legend.addView(dotLegend(0xFF3AA7FF.toInt(), "RAM USED"),
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(16) })
        legend.addView(text("Refreshes while this screen is open", 7f, 0xFF7E8999.toInt()),
            LinearLayout.LayoutParams(0, -2, 1f).apply { gravity = Gravity.END })
        card.addView(legend, margin(top = 6))
        return card
    }

    private fun buildDisplayControlCard(): View {
        val card = panel(15, 0xE90C111B.toInt(), 0.38f)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(text("DISPLAY FREQUENCY", 9f, Color.WHITE, true, 0.11f))
        heading.addView(text("ACTUAL SCREEN MODE  /  SYSTEM-WIDE CONTROL", 7f,
            0xFF8D9AAC.toInt(), true, 0.08f), margin(top = 2))
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(actionText("RESET DEFAULT", false) { confirmResetRefreshRate() },
            LinearLayout.LayoutParams(dp(112), dp(31)))
        card.addView(header)
        refreshRateStatus = text("Reading supported display modes…", 8f, 0xFFD5DDE8.toInt())
        card.addView(refreshRateStatus, margin(top = 7, bottom = 6))
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        refreshRateContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scroll.addView(refreshRateContainer)
        card.addView(scroll, LinearLayout.LayoutParams(-1, dp(37)))
        card.addView(text(
            "Refresh rate is a screen setting, not a guarantee of in-game FPS. Apply requires Shizuku or Root access.",
            7f, 0xFF808C9C.toInt()
        ), margin(top = 6))
        return card
    }

    private fun renderRefreshRates() {
        if (!::refreshRateContainer.isInitialized) return
        refreshRateContainer.removeAllViews()
        val rates = runCatching { DisplayController.supportedRefreshRates(this) }.getOrDefault(emptyList())
        if (rates.isEmpty()) {
            refreshRateStatus.text = "No supported refresh mode reported by Android."
            return
        }
        val actual = DisplayController.currentRefreshRate(this)
        rates.forEach { rate ->
            val isActive = actual != null && kotlin.math.abs(actual - rate) < 1.1f
            refreshRateContainer.addView(actionText(
                (if (isActive) "✓ " else "") + rate.toInt().toString() + " Hz", isActive
            ) { confirmApplyRefreshRate(rate) }, LinearLayout.LayoutParams(dp(82), dp(32)).apply {
                marginEnd = dp(6)
            })
        }
        updateDisplayReadout()
    }

    private fun confirmApplyRefreshRate(rate: Float) {
        if (!PrivilegedExec.isAvailable()) {
            AlertDialog.Builder(this)
                .setTitle("SYSTEM ACCESS REQUIRED")
                .setMessage("Izinkan CUBEREACTOR melalui Shizuku atau Root untuk mengubah preferensi refresh rate sistem.")
                .setNegativeButton("TUTUP", null)
                .setPositiveButton("ACCESS MANAGER") { _, _ ->
                    startActivity(Intent(this, AccessManagerActivity::class.java))
                }
                .show()
            return
        }
        val current = DisplayController.currentRefreshRate(this) ?: rate
        RefreshRateConfirmDialog.show(this, current, rate) { complete ->
            commandExecutor.execute {
                val result = DisplayController.applySystemWideRefreshRate(this, rate)
                handler.post {
                    if (isFinishing || isDestroyed) return@post
                    complete(result.preferenceVerified, result.actualRefreshRate)
                    val actual = result.actualRefreshRate
                    refreshRateStatus.text = when {
                        !result.preferenceVerified -> "Request not saved  ·  system preference was not verified"
                        result.actualMatchesRequest -> "Active display verified  ·  %.0f Hz".format(Locale.US, actual)
                        else -> "Preference saved  ·  Android currently displays %.0f Hz".format(Locale.US, actual ?: 0f)
                    }
                    updateDisplayReadout()
                    renderRefreshRates()
                }
            }
        }
    }

    private fun applyRefreshRate(rate: Float) {
        val result = DisplayController.applySystemWideRefreshRate(this, rate)
        refreshRateStatus.text = if (result.preferenceVerified) {
            "Preference saved  ·  active display " +
                (result.actualRefreshRate?.let { "%.0f Hz".format(Locale.US, it) } ?: "unknown")
        } else "Android did not confirm the requested display preference"
        updateDisplayReadout()
        renderRefreshRates()
    }

    private fun confirmResetRefreshRate() {
        if (!PrivilegedExec.isAvailable()) {
            startActivity(Intent(this, AccessManagerActivity::class.java))
            return
        }
        AlertDialog.Builder(this)
            .setTitle("RESET DISPLAY MODE?")
            .setMessage("Remove the preferred min/max refresh-rate values and return control to Android/OEM defaults?")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("RESTORE") { _, _ -> resetRefreshRate() }
            .show()
    }

    private fun resetRefreshRate() {
        refreshRateStatus.text = "Restoring Android defaults…"
        setDisplayControlsEnabled(false)
        commandExecutor.execute {
            val restored = runCatching { DisplayController.resetSystemWideRefreshRate(this) }.getOrDefault(false)
            val actual = runCatching { DisplayController.currentRefreshRate(this) }.getOrNull()
            handler.post {
                if (isFinishing || isDestroyed) return@post
                setDisplayControlsEnabled(true)
                refreshRateStatus.text = if (restored) {
                    "System preferences reset  ·  current " +
                        (actual?.let { "%.1f Hz".format(Locale.US, it) } ?: "unknown")
                } else {
                    "Reset not confirmed  ·  original display preferences were not reported as restored"
                }
                updateDisplayReadout()
            }
        }
    }

    private fun setDisplayControlsEnabled(enabled: Boolean) {
        if (::refreshRateContainer.isInitialized) {
            for (i in 0 until refreshRateContainer.childCount) {
                refreshRateContainer.getChildAt(i).isEnabled = enabled
            }
        }
    }

    private fun buildNetworkCheckCard(): View {
        val card = panel(15, 0xE90C111B.toInt(), 0.38f)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        details.addView(text("QUICK NETWORK CHECK", 9f, Color.WHITE, true, 0.12f))
        pingStatus = text("Ready  ·  TCP connect-time sample to a public resolver",
            7.5f, 0xFF9AA7B8.toInt())
        details.addView(pingStatus, margin(top = 3))
        row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
        pingButton = actionText("RUN TEST", true) { runQuickNetworkTest() }
        row.addView(pingButton, LinearLayout.LayoutParams(dp(105), dp(34)).apply {
            marginStart = dp(9)
        })
        card.addView(row)
        card.addView(text(
            "This is a real TCP connection-time approximation, not ICMP ping. Open Network Intel for rolling jitter and failure-rate measurements.",
            7f, 0xFF7E8A9A.toInt()
        ), margin(top = 6))
        return card
    }

    private fun runQuickNetworkTest() {
        if (networkTestInProgress) return
        networkTestInProgress = true
        pingButton.isEnabled = false
        pingButton.text = "TESTING…"
        pingStatus.text = "Collecting four real connection samples…"
        networkExecutor.execute {
            val samples = mutableListOf<Long>()
            var failures = 0
            for (index in 0 until 4) {
                if (Thread.currentThread().isInterrupted) {
                    failures += (4 - index)
                    break
                }
                val result = runCatching { PingMonitor.measure() }.getOrNull()
                if (result?.ms != null) samples.add(result.ms) else failures++
                if (index < 3) {
                    try {
                        Thread.sleep(220L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        failures += (3 - index)
                        break
                    }
                }
            }
            val sorted = samples.sorted()
            val median = when (sorted.size) {
                0 -> null
                1 -> sorted[0]
                2 -> (sorted[0] + sorted[1]) / 2
                else -> (sorted[1] + sorted[2]) / 2
            }
            val jitter = if (samples.size >= 2) {
                samples.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average().toLong()
            } else null
            handler.post {
                networkTestInProgress = false
                if (isFinishing || isDestroyed) return@post
                pingButton.isEnabled = true
                pingButton.text = "RUN TEST"
                pingStatus.text = if (median == null) {
                    "UNAVAILABLE  ·  all TCP connection attempts failed"
                } else {
                    "~" + median + " ms median  ·  jitter ~" +
                        (jitter?.let { it.toString() + " ms" } ?: "N/A") +
                        "  ·  " + failures + "/4 failed"
                }
            }
        }
    }

    private fun readTelemetry() {
        if (statsInFlight || !::statsReader.isInitialized) return
        statsInFlight = true
        statsExecutor.execute {
            val snapshot = runCatching { statsReader.snapshot(null) }.getOrNull()
            val batteryIntent = runCatching {
                applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            val batteryLevel = batteryIntent?.let { intent ->
                val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) (level * 100f / scale).toInt().coerceIn(0, 100) else null
            }
            handler.post {
                statsInFlight = false
                if (!screenActive || isFinishing || isDestroyed || snapshot == null) return@post

                cpuValue.text = snapshot.cpuUsagePercent?.let {
                    "%.0f%%".format(Locale.US, it)
                } ?: "--"
                cpuDetail.text = if (snapshot.cpuUsagePercent != null) {
                    "Live processor load"
                } else {
                    "Sampling baseline…"
                }
                val ramPercent = if (snapshot.ramTotalMb > 0L) {
                    snapshot.ramUsedMb * 100f / snapshot.ramTotalMb
                } else null
                memoryValue.text = ramPercent?.let {
                    "%.0f%%".format(Locale.US, it)
                } ?: "--"
                memoryDetail.text = snapshot.ramUsedMb.toString() + " / " +
                    snapshot.ramTotalMb + " MB"
                batteryValue.text = batteryLevel?.let { it.toString() + "%" } ?: "--"
                batteryDetail.text = snapshot.batteryTempC?.let {
                    "Battery %.1f°C".format(Locale.US, it)
                } ?: "Battery temperature n/a"

                updateDisplayReadout()
                thermalStatus.text = currentThermalLabel()
                thermalDetail.text = when {
                    snapshot.cpuTempC != null ->
                        "CPU %.1f°C".format(Locale.US, snapshot.cpuTempC)
                    snapshot.batteryTempC != null ->
                        "CPU sensor N/A  ·  BAT %.1f°C".format(Locale.US, snapshot.batteryTempC)
                    else -> "Thermal sensor not exposed"
                }
                gpuStatus.text = snapshot.gpuClockMhz?.let {
                    "GPU CLOCK  ·  " + it + " MHz"
                } ?: "GPU CLOCK  ·  NOT EXPOSED BY DRIVER"
                graph.pushSample(snapshot.cpuUsagePercent, ramPercent)
            }
        }
    }

    private fun updateDisplayReadout() {
        if (!::displayValue.isInitialized) return
        val hz = runCatching { DisplayController.currentRefreshRate(this) }.getOrNull()
        displayValue.text = hz?.let { "%.0f Hz".format(Locale.US, it) } ?: "--"
        val requested = DisplayController.storedPreference(this)
        displayDetail.text = requested?.let { "REQUESTED %.0f Hz  ·  ACTIVE MODE".format(Locale.US, it) }
            ?: "Android active display mode"
    }

    private fun updateThermalStatus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (::thermalStatus.isInitialized) {
                thermalStatus.text = "UNSUPPORTED"
                thermalDetail.text = "Requires Android 10+ thermal API"
            }
            return
        }
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        thermalStatus.text = thermalLabel(power.currentThermalStatus)
    }

    private fun currentThermalLabel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "UNSUPPORTED"
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        return thermalLabel(power.currentThermalStatus)
    }

    private fun thermalLabel(status: Int): String = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> "NORMAL"
        PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
        PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
        PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
        PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
        else -> "UNKNOWN"
    }

    private fun launchModule(activity: Class<*>) {
        runCatching { startActivity(Intent(this, activity)) }
            .onFailure {
                Toast.makeText(this, "Module could not open: " +
                    (it.message ?: "unknown error"), Toast.LENGTH_LONG).show()
            }
    }

    private fun panel(radius: Int, fill: Int, emphasis: Float): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GameSuiteLineDrawable(accent, dp(radius).toFloat(), fill, emphasis)
        }

    private fun text(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean = false,
        spacing: Float = 0f
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        letterSpacing = spacing
        includeFontPadding = false
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun actionText(label: String, primary: Boolean, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 8f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(if (primary) Color.WHITE else 0xFFDCE3EC.toInt())
            background = GameSuiteLineDrawable(
                accent, dp(9).toFloat(),
                if (primary) 0xEF35101B.toInt() else 0xC91A202C.toInt(),
                if (primary) 1.02f else 0.38f
            )
            tag = "gs-line-button"
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun separator(): View = View(this).apply {
        setBackgroundColor(0x493D4654)
    }

    private fun dotLegend(color: Int, label: String): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = View(this).apply { background = rounded(color, dp(5).toFloat()) }
        item.addView(dot, LinearLayout.LayoutParams(dp(6), dp(6)))
        item.addView(text(label, 7f, 0xFFB4BECC.toInt(), true, 0.04f),
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(5) })
        return item
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(color)
    }

    private fun margin(
        top: Int = 0,
        bottom: Int = 0,
        start: Int = 0,
        end: Int = 0
    ) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(top)
        bottomMargin = dp(bottom)
        marginStart = dp(start)
        marginEnd = dp(end)
    }

    override fun onResume() {
        super.onResume()
        screenActive = true
        handler.removeCallbacks(statsPulse)
        handler.post(statsPulse)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener == null) {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
                if (::thermalStatus.isInitialized) thermalStatus.text = thermalLabel(status)
            }
            runCatching { power.addThermalStatusListener(mainExecutor, thermalListener!!) }
                .onFailure { thermalListener = null }
        }
        if (::profileContainer.isInitialized) renderGameProfiles()
        renderRefreshRates()
    }

    override fun onPause() {
        screenActive = false
        handler.removeCallbacks(statsPulse)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            thermalListener?.let { listener ->
                runCatching { power.removeThermalStatusListener(listener) }
            }
        }
        thermalListener = null
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        statsExecutor.shutdownNow()
        networkExecutor.shutdownNow()
        commandExecutor.shutdownNow()
        super.onDestroy()
    }
}
