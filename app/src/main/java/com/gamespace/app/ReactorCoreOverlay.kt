package com.gamespace.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/**
 * Small, independent Reactor Core telemetry bubble.
 *
 * It uses only Android overlay permission, battery broadcasts and a real TCP
 * latency sampler. No privileged IPC is used by this component.
 */
class ReactorCoreOverlay(
    private val context: Context,
    private val onOpenPanel: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = context.getSharedPreferences("reactor_core_overlay", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val networkMonitor = NetworkMonitor()
    private val statsReader = SystemStatsReader(context)
    private val telemetryExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "CubeReactor-CoreTelemetry").apply { isDaemon = true }
    }

    private var bubble: ReactorCoreBubbleView? = null
    private var params: WindowManager.LayoutParams? = null
    private var batteryReceiverRegistered = false
    private var lastTempC: Float? = null
    private var temperatureSource = "UNAVAILABLE"
    private var batteryPercent: Int? = null
    private var pingMs: Long? = null
    private var pingQuality = PingMonitor.PingQuality.UNKNOWN
    private var dockedSide = 0 // -1 left, 0 floating, 1 right
    private var animationRunnable: Runnable? = null
    private var currentlyHot = false

    private val sampleRunnable = object : Runnable {
        override fun run() {
            if (bubble == null) return
            sampleTelemetry()
            handler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    fun isShowing(): Boolean = bubble?.isAttachedToWindow == true

    fun show(): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        if (isShowing()) return true

        val density = context.resources.displayMetrics.density
        val size = dp(82)
        val savedSide = prefs.getInt("dock_side", 0).coerceIn(-1, 1)
        dockedSide = savedSide
        val savedX = prefs.getInt("x", -1)
        val savedY = prefs.getInt("y", dp(150))
        val screenWidth = context.resources.displayMetrics.widthPixels
        val width = if (dockedSide == 0) size else dp(43)
        val x = when (dockedSide) {
            -1 -> 0
            1 -> (screenWidth - width).coerceAtLeast(0)
            else -> if (savedX >= 0) savedX.coerceIn(0, (screenWidth - width).coerceAtLeast(0))
                else (screenWidth - width - dp(14)).coerceAtLeast(0)
        }

        val view = ReactorCoreBubbleView(context, dp(82)).apply {
            setDockedSide(dockedSide)
            onTouchListener = { event -> handleTouch(event) }
        }
        val lp = WindowManager.LayoutParams(
            width,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = savedY.coerceIn(dp(8), (context.resources.displayMetrics.heightPixels - size).coerceAtLeast(dp(8)))
        }

        return try {
            windowManager.addView(view, lp)
            bubble = view
            params = lp
            registerBatteryReceiver()
            networkMonitor.start(2_500L)
            sampleTelemetry()
            handler.removeCallbacks(sampleRunnable)
            handler.postDelayed(sampleRunnable, SAMPLE_INTERVAL_MS)
            true
        } catch (_: Throwable) {
            bubble = null
            params = null
            unregisterBatteryReceiver()
            networkMonitor.stop()
            false
        }
    }

    /** Keep the docked half-core attached to the correct edge after rotation. */
    fun onDisplayConfigurationChanged() {
        val view = bubble ?: return
        val lp = params ?: return
        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        lp.x = when (dockedSide) {
            -1 -> 0
            1 -> (screenWidth - lp.width).coerceAtLeast(0)
            else -> lp.x.coerceIn(0, (screenWidth - lp.width).coerceAtLeast(0))
        }
        lp.y = lp.y.coerceIn(0, (screenHeight - lp.height).coerceAtLeast(0))
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    fun dispose() {
        hide()
        telemetryExecutor.shutdownNow()
    }

    fun hide() {
        handler.removeCallbacks(sampleRunnable)
        stopAnimationLoop()
        unregisterBatteryReceiver()
        networkMonitor.stop()
        bubble?.let { runCatching { windowManager.removeView(it) } }
        bubble = null
        params = null
    }

    private fun registerBatteryReceiver() {
        if (batteryReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null) return
                val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                if (tenths in 100..1_200) lastTempC = tenths / 10f
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) batteryPercent = (level * 100 / scale).coerceIn(0, 100)
                renderTelemetry()
            }
        }
        batteryReceiver = receiver
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
            batteryReceiverRegistered = true
            context.registerReceiver(null, filter)?.let { receiver.onReceive(context, it) }
        } catch (_: Throwable) {
            batteryReceiver = null
        }
    }

    private var batteryReceiver: android.content.BroadcastReceiver? = null

    private fun unregisterBatteryReceiver() {
        val receiver = batteryReceiver ?: return
        runCatching { context.unregisterReceiver(receiver) }
        batteryReceiver = null
        batteryReceiverRegistered = false
    }

    private fun sampleTelemetry() {
        val sticky = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (sticky != null) {
            val tenths = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            if (tenths in 100..1_200) lastTempC = tenths / 10f
            val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) batteryPercent = (level * 100 / scale).coerceIn(0, 100)
        }
        val reading = networkMonitor.latest()
        pingMs = reading.pingMs
        pingQuality = reading.quality
        telemetryExecutor.execute {
            val snapshot = runCatching { statsReader.snapshot(null) }.getOrNull()
            handler.post {
                if (bubble == null) return@post
                val cpuTemperature = snapshot?.cpuTempC
                val batteryTemperature = snapshot?.batteryTempC
                lastTempC = cpuTemperature ?: batteryTemperature
                temperatureSource = when {
                    cpuTemperature != null -> "SYSTEM SENSOR"
                    batteryTemperature != null -> "BATTERY"
                    else -> "UNAVAILABLE"
                }
                renderTelemetry()
            }
        }
    }

    private fun renderTelemetry() {
        val yellow = prefs.getInt("yellow_threshold", 40).coerceIn(35, 50)
        val red = prefs.getInt("red_threshold", 43).coerceIn(yellow + 1, 55)
        bubble?.updateTelemetry(lastTempC, batteryPercent, pingMs, pingQuality, yellow, red)
        val animate = (lastTempC ?: 0f) >= yellow || pingQuality == PingMonitor.PingQuality.BAD
        if (animate) startAnimationLoop() else stopAnimationLoop()

        val isHot = (lastTempC ?: 0f) >= red
        if (isHot && !currentlyHot) vibrateSubtly()
        currentlyHot = isHot
    }

    private fun startAnimationLoop() {
        if (animationRunnable != null) return
        val task = object : Runnable {
            override fun run() {
                val view = bubble ?: run { animationRunnable = null; return }
                view.advanceAnimation()
                if ((lastTempC ?: 0f) >= prefs.getInt("yellow_threshold", 40) ||
                    pingQuality == PingMonitor.PingQuality.BAD) {
                    handler.postDelayed(this, FRAME_INTERVAL_MS)
                } else {
                    animationRunnable = null
                }
            }
        }
        animationRunnable = task
        handler.post(task)
    }

    private fun stopAnimationLoop() {
        animationRunnable?.let(handler::removeCallbacks)
        animationRunnable = null
        bubble?.invalidate()
    }

    private fun vibrateSubtly() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createOneShot(36L, 42))
            }
        }
    }

    private var downRawX = 0f
    private var downRawY = 0f
    private var originX = 0
    private var originY = 0
    private var downAt = 0L
    private var dragged = false

    private fun handleTouch(event: MotionEvent): Boolean {
        val lp = params ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                originX = lp.x
                originY = lp.y
                downAt = SystemClock.uptimeMillis()
                dragged = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragged && (abs(dx) > dp(8) || abs(dy) > dp(8))) dragged = true
                if (dragged) {
                    val screenWidth = context.resources.displayMetrics.widthPixels
                    val screenHeight = context.resources.displayMetrics.heightPixels
                    val normalWidth = dp(82)
                    val dockWidth = dp(43)
                    val proposedX = (originX + dx.toInt()).coerceIn(0, (screenWidth - normalWidth).coerceAtLeast(0))
                    val proposedY = (originY + dy.toInt()).coerceIn(0, (screenHeight - dp(82)).coerceAtLeast(0))
                    val side = when {
                        proposedX <= dp(12) -> -1
                        proposedX + normalWidth >= screenWidth - dp(12) -> 1
                        else -> 0
                    }
                    if (side != dockedSide) {
                        dockedSide = side
                        lp.width = if (side == 0) normalWidth else dockWidth
                        bubble?.setDockedSide(side)
                    }
                    lp.x = when (side) {
                        -1 -> 0
                        1 -> (screenWidth - lp.width).coerceAtLeast(0)
                        else -> proposedX
                    }
                    lp.y = proposedY
                    bubble?.let { view -> runCatching { windowManager.updateViewLayout(view, lp) } }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragged) {
                    prefs.edit().putInt("x", lp.x).putInt("y", lp.y).putInt("dock_side", dockedSide).apply()
                } else {
                    val held = SystemClock.uptimeMillis() - downAt
                    if (held >= LONG_PRESS_MS) showDetails() else onOpenPanel()
                }
                return true
            }
        }
        return true
    }

    private fun showDetails() {
        val yellow = prefs.getInt("yellow_threshold", 40).coerceIn(35, 50)
        val red = prefs.getInt("red_threshold", 43).coerceIn(yellow + 1, 55)
        val details = buildString {
            append("DEVICE TEMPERATURE ($temperatureSource)  ")
            append(lastTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "UNAVAILABLE")
            append("\nBATTERY LEVEL  ")
            append(batteryPercent?.let { "$it%" } ?: "UNAVAILABLE")
            append("\nTCP PING APPROX.  ")
            append(pingMs?.let { "~${it} ms" } ?: "UNAVAILABLE")
            append("\nPING QUALITY  ")
            append(pingQuality.name)
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
            addView(TextView(context).apply {
                text = details
                textSize = 13f
                setTextColor(Color.rgb(220, 232, 244))
                setLineSpacing(dp(4).toFloat(), 1f)
            })
            addView(TextView(context).apply {
                text = "TEMPERATURE ALERT THRESHOLDS"
                textSize = 10f
                setTextColor(Color.rgb(80, 210, 235))
                setPadding(0, dp(16), 0, dp(8))
            })
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val yellowColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            val redColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            val yellowPicker = NumberPicker(context).apply {
                minValue = 35; maxValue = 50; value = yellow
                wrapSelectorWheel = false
                contentDescription = "Yellow temperature threshold"
            }
            val redPicker = NumberPicker(context).apply {
                minValue = 36; maxValue = 55; value = red
                wrapSelectorWheel = false
                contentDescription = "Red temperature threshold"
            }
            yellowColumn.addView(TextView(context).apply { text = "YELLOW °C"; textSize = 9f; setTextColor(Color.rgb(255, 190, 55)); gravity = Gravity.CENTER })
            yellowColumn.addView(yellowPicker, LinearLayout.LayoutParams(-1, dp(92)))
            redColumn.addView(TextView(context).apply { text = "RED °C"; textSize = 9f; setTextColor(Color.rgb(255, 75, 92)); gravity = Gravity.CENTER })
            redColumn.addView(redPicker, LinearLayout.LayoutParams(-1, dp(92)))
            yellowPicker.setOnValueChangedListener { _, _, newValue ->
                redPicker.minValue = newValue + 1
                if (redPicker.value <= newValue) redPicker.value = (newValue + 1).coerceAtMost(redPicker.maxValue)
            }
            row.addView(yellowColumn, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(redColumn, LinearLayout.LayoutParams(0, -2, 1f))
            addView(row)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle("REACTOR CORE  /  TELEMETRY")
            .setView(content)
            .setNegativeButton("CLOSE", null)
            .setPositiveButton("SAVE LIMITS") { _, _ ->
                val pickerRow = content.getChildAt(2) as? LinearLayout
                val yellowPicker = (pickerRow?.getChildAt(0) as? LinearLayout)?.getChildAt(1) as? NumberPicker
                val redPicker = (pickerRow?.getChildAt(1) as? LinearLayout)?.getChildAt(1) as? NumberPicker
                val newYellow = yellowPicker?.value ?: yellow
                val newRed = redPicker?.value ?: red
                if (newRed <= newYellow) {
                    android.widget.Toast.makeText(context, "Red threshold harus lebih tinggi dari Yellow.", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    prefs.edit().putInt("yellow_threshold", newYellow).putInt("red_threshold", newRed).apply()
                    renderTelemetry()
                }
            }
            .create()
        runCatching {
            dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            dialog.show()
        }.onFailure {
            android.widget.Toast.makeText(context, details, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val SAMPLE_INTERVAL_MS = 2_500L
        private const val FRAME_INTERVAL_MS = 33L
        private const val LONG_PRESS_MS = 520L
    }
}

/** Canvas-rendered sci-fi instrument core; safe state is static to conserve resources. */
private class ReactorCoreBubbleView(
    context: Context,
    private val fullSizePx: Int
) : View(context) {
    private val density = resources.displayMetrics.density
    private val chassis = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * density }
    private val innerRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * density }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD) }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * density; strokeCap = Paint.Cap.ROUND }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * density }
    private val bounds = RectF()
    private var temperature: Float? = null
    private var battery: Int? = null
    private var ping: Long? = null
    private var quality = PingMonitor.PingQuality.UNKNOWN
    private var yellow = 40
    private var red = 43
    private var dockedSide = 0
    private var phase = 0f
    var onTouchListener: ((MotionEvent) -> Boolean)? = null

    fun setDockedSide(side: Int) { dockedSide = side; invalidate() }

    fun updateTelemetry(temp: Float?, percent: Int?, pingMs: Long?, pingQuality: PingMonitor.PingQuality, yellowC: Int, redC: Int) {
        temperature = temp
        battery = percent
        ping = pingMs
        quality = pingQuality
        yellow = yellowC
        red = redC
        invalidate()
    }

    fun advanceAnimation() {
        val step = when {
            (temperature ?: 0f) >= red -> 0.075f
            (temperature ?: 0f) >= yellow -> 0.040f
            quality == PingMonitor.PingQuality.BAD -> 0.018f
            else -> 0f
        }
        phase = (phase + step) % 1f
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = onTouchListener?.invoke(event) ?: false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = when (dockedSide) { -1 -> 0f; 1 -> width.toFloat(); else -> width / 2f }
        val cy = height / 2f
        val radius = min(fullSizePx.toFloat(), height.toFloat()) * 0.435f
        val temp = temperature
        val heatColor = when {
            temp == null -> Color.rgb(95, 160, 180)
            temp >= red -> Color.rgb(255, 54, 72)
            temp >= yellow -> Color.rgb(255, 190, 55)
            else -> Color.rgb(56, 218, 239)
        }
        val pulse = if (temp != null && temp >= yellow) 0.90f + 0.10f * kotlin.math.sin(phase * Math.PI * 2.0).toFloat() else 1f
        val glowAlpha = if (temp != null && temp >= red && phase % 0.34f < 0.17f) 120 else 225
        val centerRadius = radius * 0.56f

        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        chassis.shader = RadialGradient(cx, cy, radius, intArrayOf(Color.rgb(67, 82, 98), Color.rgb(22, 31, 43), Color.rgb(5, 9, 15)), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, chassis)
        chassis.shader = null

        rim.color = Color.argb(210, 110, 132, 153)
        canvas.drawCircle(cx, cy, radius * 0.93f, rim)

        rim.color = if (quality == PingMonitor.PingQuality.BAD) Color.rgb(177, 105, 255) else heatColor
        rim.alpha = if (quality == PingMonitor.PingQuality.BAD) 235 else glowAlpha
        rim.strokeWidth = 2.0f * density
        rim.pathEffect = if (quality == PingMonitor.PingQuality.BAD) DashPathEffect(floatArrayOf(2.5f * density, 3.3f * density), 0f) else null
        canvas.drawCircle(cx, cy, radius * 0.82f, rim)
        rim.pathEffect = null

        innerRim.color = Color.argb(115, 197, 218, 233)
        canvas.drawCircle(cx, cy, radius * 0.68f, innerRim)

        for (i in 0 until 24) {
            val angle = Math.toRadians(i * 15.0)
            val outer = radius * 0.76f
            val inner = if (i % 3 == 0) radius * 0.66f else radius * 0.70f
            tickPaint.color = Color.argb(if (i % 3 == 0) 185 else 85, 168, 190, 207)
            val sx = cx + kotlin.math.cos(angle).toFloat() * inner
            val sy = cy + kotlin.math.sin(angle).toFloat() * inner
            val ex = cx + kotlin.math.cos(angle).toFloat() * outer
            val ey = cy + kotlin.math.sin(angle).toFloat() * outer
            canvas.drawLine(sx, sy, ex, ey, tickPaint)
        }

        bounds.set(cx - radius * 0.59f, cy - radius * 0.59f, cx + radius * 0.59f, cy + radius * 0.59f)
        arcPaint.color = Color.argb(220, 205, 219, 232)
        canvas.drawArc(bounds, -90f, 360f, false, arcPaint)
        arcPaint.color = heatColor
        canvas.drawArc(bounds, -90f, (battery ?: 0).coerceIn(0, 100) * 3.6f, false, arcPaint)

        corePaint.shader = RadialGradient(cx - centerRadius * 0.24f, cy - centerRadius * 0.30f, centerRadius * 1.3f,
            intArrayOf(Color.WHITE, heatColor, Color.rgb(9, 22, 35)), floatArrayOf(0f, 0.28f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, centerRadius * pulse, corePaint)
        corePaint.shader = null
        corePaint.color = Color.argb(140, 220, 245, 255)
        canvas.drawCircle(cx - centerRadius * 0.23f, cy - centerRadius * 0.26f, centerRadius * 0.17f, corePaint)

        textPaint.color = Color.WHITE
        textPaint.setShadowLayer(4f * density, 0f, 0f, heatColor)
        textPaint.textSize = 11.5f * density
        canvas.drawText(temp?.let { String.format(Locale.US, "%.0f°", it) } ?: "—", cx, cy + 4f * density, textPaint)
        textPaint.clearShadowLayer()
        textPaint.color = Color.argb(215, 215, 229, 241)
        textPaint.textSize = 5.5f * density
        canvas.drawText(
            battery?.let { "BAT $it%" } ?: "BAT —",
            cx,
            cy + 13f * density,
            textPaint
        )
        textPaint.color = if (quality == PingMonitor.PingQuality.BAD) Color.rgb(194, 146, 255) else Color.argb(225, 185, 202, 218)
        textPaint.textSize = 6.2f * density
        val pingLabel = ping?.let { "~${it}ms" } ?: "PING —"
        canvas.drawText(pingLabel, cx, cy + radius * 0.99f, textPaint)
        canvas.restore()
    }
}
