package com.gamespace.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/**
 * Premium floating panel: a small draggable "GS" handle that expands into
 * a full control panel. Every control calls a real manager — nothing here
 * is decorative. Adapts its width based on device orientation.
 */
class FloatingControlBubble(
    private val context: Context,
    private val isCrosshairOn: () -> Boolean,
    private val isStatsOn: () -> Boolean,
    private val onToggleCrosshair: () -> Unit,
    private val onToggleStats: () -> Unit,
    private val networkMonitor: NetworkMonitor,
    private val statsReaderProvider: () -> StatsOverlayView,
    private val gameTimer: GameTimerManager,
    private val stopwatch: StopwatchManager,
    private val notesStore: NotesStore
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val statsReader = SystemStatsReader(context)

    private var rootView: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false
    private var notesExpanded = false
    private var updateRunnable: Runnable? = null

    private lateinit var handleLabel: TextView
    private lateinit var panelContainer: LinearLayout
    private lateinit var txtStatusStrip: TextView
    private lateinit var txtNetworkRow: TextView
    private lateinit var crosshairToggle: TextView
    private lateinit var statsToggle: TextView
    private lateinit var dndToggle: TextView
    private lateinit var autoBrightnessToggle: TextView
    private lateinit var keepAwakeToggle: TextView
    private lateinit var rotationToggle: TextView
    private lateinit var txtStopwatch: TextView
    private lateinit var txtGameTimer: TextView
    private lateinit var notesEditText: EditText

    private fun density() = context.resources.displayMetrics.density
    private fun isLandscape() = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun show() {
        if (rootView != null) return
        val d = density()

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#DD111116"))
        }

        handleLabel = TextView(context).apply {
            text = "GS"
            setTextColor(Color.parseColor("#FF1744"))
            textSize = 15f
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
        }

        panelContainer = buildPanel(d)
        panelContainer.visibility = View.GONE

        outer.addView(handleLabel)
        outer.addView(panelContainer)
        rootView = outer

        val panelWidthDp = if (isLandscape()) 260 else 220
        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * d).toInt()
            y = (16 * d).toInt()
        }
        params = layoutParams
        panelContainer.layoutParams = LinearLayout.LayoutParams((panelWidthDp * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)

        attachDragAndTapHandling(handleLabel, outer, layoutParams)
        windowManager.addView(outer, layoutParams)
        refreshAll()
        startPeriodicUpdates()
    }

    private fun buildPanel(d: Float): LinearLayout {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
        }

        txtStatusStrip = smallText(10f)
        txtNetworkRow = smallText(10f)
        panel.addView(txtStatusStrip)
        panel.addView(txtNetworkRow)
        panel.addView(divider(d))

        crosshairToggle = toggleRow { onToggleCrosshair(); refreshAll() }
        statsToggle = toggleRow { onToggleStats(); refreshAll() }
        dndToggle = toggleRow {
            if (!DndController.isGranted(context)) {
                Toast.makeText(context, "Izinkan Notification Policy Access dulu", Toast.LENGTH_SHORT).show()
            } else {
                DndController.setDndOn(context, !DndController.isDndOn(context))
            }
            refreshAll()
        }
        autoBrightnessToggle = toggleRow {
            if (!AutoBrightnessController.setAutoOn(context, !AutoBrightnessController.isAutoOn(context))) {
                Toast.makeText(context, "Izinkan WRITE_SETTINGS dulu", Toast.LENGTH_SHORT).show()
            }
            refreshAll()
        }
        keepAwakeToggle = toggleRow {
            KeepAwakeController.setKeepAwake(context, !KeepAwakeController.isHeld())
            refreshAll()
        }
        rotationToggle = toggleRow {
            if (!RotationController.setAutoRotate(context, !RotationController.isAutoRotateOn(context))) {
                Toast.makeText(context, "Izinkan WRITE_SETTINGS dulu", Toast.LENGTH_SHORT).show()
            }
            refreshAll()
        }

        panel.addView(crosshairToggle)
        panel.addView(statsToggle)
        panel.addView(dndToggle)
        panel.addView(autoBrightnessToggle)
        panel.addView(keepAwakeToggle)
        panel.addView(rotationToggle)
        panel.addView(divider(d))

        panel.addView(brightnessRow(d))
        panel.addView(volumeRow(d))
        panel.addView(divider(d))

        // Stopwatch row
        val stopwatchRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        txtStopwatch = smallText(12f).apply { text = "Stopwatch 00:00" }
        val btnStopwatchToggle = smallButton("Start/Jeda") {
            if (stopwatch.isRunning()) stopwatch.pause() else stopwatch.start()
        }
        val btnStopwatchReset = smallButton("Reset") { stopwatch.reset() }
        stopwatchRow.addView(txtStopwatch, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(stopwatchRow)
        panel.addView(buttonRow(btnStopwatchToggle, btnStopwatchReset))

        txtGameTimer = smallText(11f).apply { text = "Waktu main: 00:00" }
        panel.addView(txtGameTimer)
        panel.addView(divider(d))

        // Notes
        val btnNotesToggle = smallButton("Catatan") {
            notesExpanded = !notesExpanded
            notesEditText.visibility = if (notesExpanded) View.VISIBLE else View.GONE
            if (notesExpanded) {
                val gameId = GameSessionManager.currentProfileId
                notesEditText.setText(if (gameId != null) notesStore.getNote(gameId) else "")
            }
        }
        panel.addView(btnNotesToggle)
        notesEditText = EditText(context).apply {
            visibility = View.GONE
            setTextColor(Color.WHITE)
            textSize = 11f
            hint = "Catatan untuk game ini..."
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val gameId = GameSessionManager.currentProfileId ?: return
                    notesStore.saveNote(gameId, s?.toString() ?: "")
                }
            })
        }
        panel.addView(notesEditText)
        panel.addView(divider(d))

        // Action buttons
        panel.addView(buttonRow(
            smallButton("Screenshot") {
                context.startActivity(Intent(context, ScreenshotActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            },
            smallButton("Voice") {
                context.startActivity(Intent(context, VoiceChangerActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }
        ))

        panel.addView(smallButton("Edit Crosshair") {
            val gameId = GameSessionManager.currentProfileId
            if (gameId == null) {
                Toast.makeText(context, "Tidak ada game aktif", Toast.LENGTH_SHORT).show()
            } else {
                val store = GameProfileStore(context)
                val profile = store.loadAll().firstOrNull { it.id == gameId }
                val i = Intent(context, CrosshairEditorActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(CrosshairEditorActivity.EXTRA_GAME_ID, gameId)
                    putExtra(CrosshairEditorActivity.EXTRA_STYLE_JSON_IN, (profile?.crosshairStyle ?: CrosshairStyle()).toJson().toString())
                }
                context.startActivity(i)
            }
        })

        return panel
    }

    private fun smallText(size: Float): TextView = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = size
    }

    private fun divider(d: Float): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * d).toInt()).apply {
            topMargin = (4 * d).toInt(); bottomMargin = (4 * d).toInt()
        }
        setBackgroundColor(Color.parseColor("#33FFFFFF"))
    }

    private fun toggleRow(onClick: () -> Unit): TextView {
        val d = density()
        return TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            setOnClickListener { onClick() }
        }
    }

    private fun smallButton(label: String, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            textSize = 10f
            setOnClickListener { onClick() }
        }
    }

    private fun buttonRow(a: View, b: View): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(a, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun brightnessRow(d: Float): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        row.addView(smallText(10f).apply { text = "Brightness" })
        val seek = SeekBar(context).apply {
            max = 255
            progress = BrightnessController.getCurrent(context) ?: 128
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && !BrightnessController.setCurrent(context, progress)) {
                        Toast.makeText(context, "Izinkan WRITE_SETTINGS dulu", Toast.LENGTH_SHORT).show()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        row.addView(seek)
        return row
    }

    private fun volumeRow(d: Float): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        row.addView(smallText(10f).apply { text = "Volume" })
        val seek = SeekBar(context).apply {
            max = VolumeController.getMax(context, VolumeController.Stream.MEDIA)
            progress = VolumeController.getCurrent(context, VolumeController.Stream.MEDIA)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) VolumeController.setVolume(context, VolumeController.Stream.MEDIA, progress)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        row.addView(seek)
        return row
    }

    private fun startPeriodicUpdates() {
        val runnable = object : Runnable {
            override fun run() {
                updateStatusStrip()
                updateNetworkRow()
                txtStopwatch.text = "Stopwatch ${stopwatch.formatted()}"
                txtGameTimer.text = "Waktu main: ${gameTimer.formatted()}"
                handler.postDelayed(this, 1000)
            }
        }
        updateRunnable = runnable
        handler.post(runnable)
    }

    private fun updateStatusStrip() {
        val snap = statsReader.snapshot(null)
        val refreshRate = DisplayController.currentRefreshRate(context)
        txtStatusStrip.text = buildString {
            append("CPU ${snap.cpuUsagePercent?.let { "%.0f%%".format(it) } ?: "n/a"} | ")
            append("${(snap.cpuTempC ?: snap.batteryTempC)?.let { "%.0f°C".format(it) } ?: "n/a"} | ")
            append("RAM ${snap.ramUsedMb}/${snap.ramTotalMb}MB | ")
            append("${refreshRate}Hz")
        }
    }

    private fun updateNetworkRow() {
        val n = networkMonitor.latest()
        txtNetworkRow.text = buildString {
            append("Ping ~${n.pingMs ?: "?"}ms ")
            append("Jitter ~${n.jitterMs ?: "?"}ms ")
            append("Loss ${n.packetLossPercent}%")
        }
        val color = when (n.quality) {
            PingMonitor.PingQuality.GOOD -> Color.parseColor("#5CF25C")
            PingMonitor.PingQuality.OK -> Color.parseColor("#F2C85C")
            PingMonitor.PingQuality.BAD -> Color.parseColor("#F25C5C")
            PingMonitor.PingQuality.UNKNOWN -> Color.WHITE
        }
        txtNetworkRow.setTextColor(color)
    }

    fun refreshAll() {
        crosshairToggle.text = if (isCrosshairOn()) "Crosshair: ON" else "Crosshair: OFF"
        statsToggle.text = if (isStatsOn()) "Monitor: ON" else "Monitor: OFF"
        dndToggle.text = if (DndController.isDndOn(context)) "DND: ON" else "DND: OFF"
        autoBrightnessToggle.text = if (AutoBrightnessController.isAutoOn(context)) "Auto Brightness: ON" else "Auto Brightness: OFF"
        keepAwakeToggle.text = if (KeepAwakeController.isHeld()) "Keep Awake: ON" else "Keep Awake: OFF"
        rotationToggle.text = if (RotationController.isAutoRotateOn(context)) "Rotasi: AUTO" else "Rotasi: TERKUNCI"
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        panelContainer.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    /** Forwarded from OverlayService's battery receiver so this panel's own status strip has real temp data too. */
    fun onBatteryTempUpdate(tenthsOfDegreeC: Int) {
        statsReader.lastBatteryTempTenthsC = tenthsOfDegreeC
    }

        fun hide() {
        updateRunnable?.let { handler.removeCallbacks(it) }
        rootView?.let {
            try { windowManager.removeView(it) } catch (e: IllegalArgumentException) { /* already removed */ }
        }
        rootView = null
        params = null
    }

    private fun attachDragAndTapHandling(
        tapTarget: TextView,
        windowView: LinearLayout,
        layoutParams: WindowManager.LayoutParams
    ) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        tapTarget.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    layoutParams.x = initialX + dx.toInt()
                    layoutParams.y = initialY + dy.toInt()
                    windowManager.updateViewLayout(windowView, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) setExpanded(!expanded)
                    true
                }
                else -> false
            }
        }
    }
}
