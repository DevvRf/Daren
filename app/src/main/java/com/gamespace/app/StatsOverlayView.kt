package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** User-selectable, real-data metrics shown in the compact in-game monitor pill. */
data class MonitorMetrics(
    val fps: Boolean = false,
    val cpu: Boolean = false,
    val ram: Boolean = false,
    val gpu: Boolean = false,
    val temperature: Boolean = false,
    val battery: Boolean = false,
    val clock: Boolean = false
) {
    val hasAnyEnabled: Boolean
        get() = fps || cpu || ram || gpu || temperature || battery || clock
}

/**
 * Compact horizontal HUD. It is deliberately non-touchable so taps always reach the game.
 * Each value comes from SystemStatsReader, BatteryManager, or the system clock; unavailable
 * values are rendered as an em dash instead of fabricated numbers.
 */
class StatsOverlayView(private val context: Context) {

    @Volatile
    var metrics: MonitorMetrics = MonitorMetrics()
        set(value) {
            field = value
            val refresh = {
                rebuildMetricViews()
                updateScrollerWidth()
            }
            if (Looper.myLooper() == Looper.getMainLooper()) refresh()
            else handler.post { refresh() }
        }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val statsReader = SystemStatsReader(context)
    private val handler = Handler(Looper.getMainLooper())
    private val metricViews = linkedMapOf<String, TextView>()
    private val sampler = Executors.newSingleThreadExecutor { task ->
        Thread(task, "gamesuite-monitor-sampler").apply { isDaemon = true }
    }

    private var panel: LinearLayout? = null
    private var metricRow: LinearLayout? = null
    private var metricScroller: HorizontalScrollView? = null
    private var updateRunnable: Runnable? = null
    @Volatile private var batteryPercent: Int? = null

    fun show(updateIntervalMs: Long = 1000L): Boolean {
        hide()
        if (!metrics.hasAnyEnabled) return false

        val density = context.resources.displayMetrics.density
        val scrollerWidth = targetScrollerWidthDp(metrics)

        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((7 * density).toInt(), (5 * density).toInt(), (7 * density).toInt(), (5 * density).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * density
                setColor(Color.argb(218, 12, 16, 24))
                setStroke((0.8f * density).toInt().coerceAtLeast(1), Color.argb(74, 205, 215, 230))
            }
        }

        val scroller = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        metricScroller = scroller
        scroller.addView(row, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        shell.addView(scroller, LinearLayout.LayoutParams((scrollerWidth * density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
        metricRow = row
        panel = shell
        rebuildMetricViews()

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (64 * density).toInt()
        }

        return try {
            windowManager.addView(shell, lp)
            shell.alpha = 0f
            shell.translationY = (-5f * density)
            shell.animate().alpha(1f).translationY(0f)
                .setDuration(360L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.4f))
                .start()
            startUpdates(updateIntervalMs)
            true
        } catch (_: Exception) {
            panel = null
            metricRow = null
            false
        }
    }


    private fun targetScrollerWidthDp(value: MonitorMetrics): Int {
        val screenWidthDp = (context.resources.displayMetrics.widthPixels /
            context.resources.displayMetrics.density).toInt()
        val selectedCount = listOf(value.fps, value.cpu, value.gpu, value.ram,
            value.battery, value.temperature, value.clock).count { it }
        val availableWidth = (screenWidthDp - 36).coerceAtLeast(100)
        return minOf(availableWidth, (selectedCount * 82 + 12).coerceAtLeast(80))
    }

    private fun updateScrollerWidth() {
        val scroller = metricScroller ?: return
        val density = context.resources.displayMetrics.density
        scroller.layoutParams?.let { params ->
            params.width = (targetScrollerWidthDp(metrics) * density).toInt()
            scroller.layoutParams = params
            scroller.requestLayout()
        }
    }

    private fun rebuildMetricViews() {
        val row = metricRow ?: return
        row.removeAllViews()
        metricViews.clear()
        row.alpha = 0f
        val selected = listOf(
            Triple("fps", metrics.fps, "FPS —"),
            Triple("cpu", metrics.cpu, "CPU —"),
            Triple("gpu", metrics.gpu, "GPU —"),
            Triple("ram", metrics.ram, "RAM —"),
            Triple("battery", metrics.battery, "BAT —"),
            Triple("temperature", metrics.temperature, "TEMP —"),
            Triple("clock", metrics.clock, "TIME --:--")
        ).filter { it.second }

        val density = context.resources.displayMetrics.density
        selected.forEach { (key, _, initial) ->
            val chip = TextView(context).apply {
                text = initial
                textSize = 10f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.rgb(235, 239, 246))
                setPadding((7 * density).toInt(), (4 * density).toInt(), (7 * density).toInt(), (4 * density).toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f * density
                    setColor(Color.argb(112, 58, 66, 80))
                    setStroke((0.6f * density).toInt().coerceAtLeast(1), Color.argb(42, 225, 232, 242))
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (5 * density).toInt() }
            row.addView(chip, lp)
            metricViews[key] = chip
        }
        row.post {
            row.animate().alpha(1f).setDuration(240L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
    }

    private fun startUpdates(intervalMs: Long) {
        val runnable = object : Runnable {
            override fun run() {
                val currentRunnable = this
                val enabled = metrics
                sampler.execute {
                    val fps = if (enabled.fps && PrivilegedExec.isAvailable()) {
                        PrivilegedExec.foregroundPackage()?.let { PrivilegedExec.estimateFps(it) }
                    } else null
                    val snapshot = statsReader.snapshot(fps)
                    val values = mapOf(
                        "fps" to (snapshot.fps?.let { "FPS $it" } ?: "FPS —"),
                        "cpu" to (snapshot.cpuUsagePercent?.let { "CPU ${it.toInt()}%" } ?: "CPU —"),
                        "gpu" to (snapshot.gpuClockMhz?.let { "GPU ${it}MHz" } ?: "GPU —"),
                        "ram" to if (snapshot.ramTotalMb > 0L) "RAM ${snapshot.ramUsedMb}/${snapshot.ramTotalMb}MB" else "RAM —",
                        "battery" to (batteryPercent?.let { "BAT ${it}%" } ?: readBatteryPercent()?.let { "BAT ${it}%" } ?: "BAT —"),
                        "temperature" to ((snapshot.cpuTempC ?: snapshot.batteryTempC)?.let { "TEMP ${String.format(Locale.US, "%.0f", it)}°C" } ?: "TEMP —"),
                        "clock" to "TIME ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())}"
                    )
                    handler.post {
                        // A result from an old sampler run must not revive a hidden overlay.
                        if (updateRunnable !== currentRunnable) return@post
                        values.forEach { (key, value) -> setMetric(key, value) }
                        handler.postDelayed(currentRunnable, intervalMs.coerceAtLeast(700L))
                    }
                }
            }
        }
        updateRunnable = runnable
        handler.post(runnable)
    }

    private fun setMetric(key: String, value: String) {
        metricViews[key]?.text = value
    }

    private fun readBatteryPercent(): Int? {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    }

    fun onBatteryUpdate(level: Int, scale: Int, temperatureTenthsC: Int) {
        if (level >= 0 && scale > 0) batteryPercent = (level * 100 / scale).coerceIn(0, 100)
        if (temperatureTenthsC != Int.MIN_VALUE) statsReader.lastBatteryTempTenthsC = temperatureTenthsC
    }

    fun onBatteryTempUpdate(tenthsOfDegreeC: Int) {
        statsReader.lastBatteryTempTenthsC = tenthsOfDegreeC
    }

    fun hide() {
        updateRunnable?.let(handler::removeCallbacks)
        updateRunnable = null
        panel?.let { view ->
            view.animate().cancel()
            try { windowManager.removeView(view) } catch (_: Exception) { }
        }
        panel = null
        metricRow = null
        metricScroller = null
        metricViews.clear()
    }
}

