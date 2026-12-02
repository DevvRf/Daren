package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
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
)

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
            if (Looper.myLooper() == Looper.getMainLooper()) rebuildMetricViews()
            else handler.post { rebuildMetricViews() }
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
    private var updateRunnable: Runnable? = null
    @Volatile private var batteryPercent: Int? = null

    fun show(updateIntervalMs: Long = 1000L): Boolean {
        hide()

        val density = context.resources.displayMetrics.density
        val screenWidth = context.resources.displayMetrics.widthPixels
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
            background = MonitorNeonDrawable(
                radiusPx = 24f * density,
                strokePx = 1.6f * density,
                fillColor = Color.argb(242, 8, 12, 22),
                glowColor = Color.rgb(255, 24, 72)
            )
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            elevation = 12f * density
        }

        val brand = TextView(context).apply {
            text = "GS"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(255, 75, 105))
            setShadowLayer(9f * density, 0f, 0f, Color.rgb(255, 23, 68))
            setPadding(0, 0, (9 * density).toInt(), 0)
        }
        shell.addView(brand, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val scroller = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scroller.addView(row, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        shell.addView(scroller, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        metricRow = row
        panel = shell
        rebuildMetricViews()

        val lp = WindowManager.LayoutParams(
            (screenWidth - (24 * density).toInt()).coerceAtLeast(1),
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

        try {
            windowManager.addView(shell, lp)
            shell.alpha = 0f
            shell.translationY = (-10f * density)
            shell.animate().alpha(1f).translationY(0f).setDuration(620L).start()
        } catch (_: Exception) {
            panel = null
            metricRow = null
            return false
        }
        startUpdates(updateIntervalMs)
        return true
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

        if (selected.isEmpty()) {
            row.addView(TextView(context).apply {
                text = "PILIH METRIK · Floating Panel"
                textSize = 10f
                setTextColor(Color.LTGRAY)
                setPadding(4, 0, 4, 0)
            })
            row.post { row.animate().alpha(1f).setDuration(360L).start() }
            return
        }

        val density = context.resources.displayMetrics.density
        selected.forEach { (key, _, initial) ->
            val chip = TextView(context).apply {
                text = initial
                textSize = 10f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.WHITE)
                setShadowLayer(5f * density, 0f, 0f, Color.rgb(255, 23, 68))
                setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                background = MonitorNeonDrawable(
                    radiusPx = 14f * density,
                    strokePx = 1f * density,
                    fillColor = Color.argb(168, 26, 17, 30),
                    glowColor = Color.argb(220, 255, 42, 89)
                )
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6 * density).toInt() }
            row.addView(chip, lp)
            metricViews[key] = chip
        }
        row.post { row.animate().alpha(1f).setDuration(360L).start() }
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
        metricViews.clear()
    }
}


/** Small software glow used only by the monitor pill and its metric chips. */
private class MonitorNeonDrawable(
    private val radiusPx: Float,
    private val strokePx: Float,
    private val fillColor: Int,
    private val glowColor: Int
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = glowColor
        strokeWidth = strokePx * 1.8f
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = glowColor
        strokeWidth = strokePx
    }

    override fun draw(canvas: Canvas) {
        val rect = RectF(bounds).apply { inset(strokePx * 1.5f, strokePx * 1.5f) }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fill)
        halo.setShadowLayer(strokePx * 9f, 0f, 0f, glowColor)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, halo)
        halo.clearShadowLayer()
        canvas.drawRoundRect(rect, radiusPx, radiusPx, edge)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        halo.alpha = alpha
        edge.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        halo.colorFilter = colorFilter
        edge.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
