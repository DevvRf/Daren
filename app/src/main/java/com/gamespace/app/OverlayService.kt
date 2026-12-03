package com.gamespace.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class OverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "game_space_overlay"
        const val NOTIF_ID = 1001

        const val ACTION_SET_CROSSHAIR = "com.gamespace.app.SET_CROSSHAIR"
        const val ACTION_CLEAR_CROSSHAIR = "com.gamespace.app.CLEAR_CROSSHAIR"
        const val ACTION_SET_STATS_VISIBLE = "com.gamespace.app.SET_STATS_VISIBLE"
        const val ACTION_SET_MONITOR_METRICS = "com.gamespace.app.SET_MONITOR_METRICS"
        const val ACTION_SET_COLOR_PRESET = "com.gamespace.app.SET_COLOR_PRESET"

        const val EXTRA_CROSSHAIR_STYLE_JSON = "crosshair_style_json"
        const val EXTRA_VISIBLE = "visible"
        const val EXTRA_PRESET_NAME = "preset_name"
        const val EXTRA_METRICS_JSON = "metrics_json"

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private lateinit var crosshairOverlay: CrosshairOverlayView
    private lateinit var statsOverlay: StatsOverlayView
    private lateinit var controlBubble: FloatingControlBubble
    private lateinit var dragBubbleOverlay: DragBubbleOverlay
    private val networkMonitor = NetworkMonitor()
    private val gameTimer = GameTimerManager()
    private val stopwatch = StopwatchManager()
    private lateinit var notesStore: NotesStore

    private var lastCrosshairStyle: CrosshairStyle? = null
    private var crosshairOn = false
    private var statsOn = false
    private var crosshairEditing = false
    private var crosshairEditOriginalStyle: CrosshairStyle? = null
    private var crosshairEditWasOn = false
    private var dragEditorActive = false
    private var dragEditorOriginalSettings: DragSettings? = null
    private var dragRestoreCrosshair = false
    private var dragRestoreStats = false
    private val profileStore by lazy { GameProfileStore(this) }
    private val dragWorker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "GameSuite-DragInput").apply { isDaemon = true }
    }
    private val dragMainHandler = Handler(Looper.getMainLooper())
    private val dragInputBusy = AtomicBoolean(false)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            statsOverlay.onBatteryUpdate(level, scale, tenths)
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        crosshairOverlay = CrosshairOverlayView(this)
        statsOverlay = StatsOverlayView(this)
        statsOverlay.metrics = MonitorSettingsStore.load(this)
        notesStore = NotesStore(this)
        networkMonitor.start()
        gameTimer.startSession()
        if (ShizukuManager.hasPermission()) ShizukuManager.ensureServiceBound(this)

        dragBubbleOverlay = DragBubbleOverlay(
            context = this,
            onPositionChanged = { updated ->
                if (dragEditorActive) {
                    if (::controlBubble.isInitialized) controlBubble.onDragEditorPositionChanged(updated)
                }
            },
            // Defer window removal until the ACTION_UP dispatch has completed.
            onTrigger = { x, y -> dragMainHandler.post { performDragSwipe(x, y) } }
        )

        controlBubble = FloatingControlBubble(
            context = this,
            isCrosshairOn = { crosshairOn },
            isStatsOn = { statsOn },
            onToggleCrosshair = { toggleCrosshairFromBubble() },
            onToggleStats = { toggleStatsFromBubble() },
            networkMonitor = networkMonitor,
            statsReaderProvider = { statsOverlay },
            gameTimer = gameTimer,
            stopwatch = stopwatch,
            notesStore = notesStore,
            currentCrosshairStyle = { currentProfileCrosshairStyle() },
            onBeginCrosshairEdit = { beginCrosshairEdit(it) },
            onUpdateCrosshairEdit = { updateCrosshairEdit(it) },
            onSaveCrosshairEdit = { saveCrosshairEdit(it) },
            onCancelCrosshairEdit = { cancelCrosshairEdit() },
            monitorMetricsProvider = { MonitorSettingsStore.load(this) },
            onMonitorMetricsChanged = {
                updateMonitorMetrics(it)
                controlBubble.refreshAll()
            },
            isDragEnabled = { DragSettingsStore.load(this).enabled },
            onToggleDrag = { toggleDragFromBubble() },
            onBeginDragEdit = { beginDragEdit() },
            onUpdateDragEdit = { updateDragEdit(it) },
            onSaveDragEdit = { saveDragEdit(it) },
            onCancelDragEdit = { cancelDragEdit() }
        )
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        startForeground(NOTIF_ID, buildNotification())
        controlBubble.show()
        val savedDrag = DragSettingsStore.load(this)
        if (savedDrag.enabled && ShizukuManager.hasPermission()) {
            dragBubbleOverlay.show(savedDrag, editing = false)
        } else if (savedDrag.enabled) {
            // Do not show a live-looking bubble when the privileged input backend was revoked.
            DragSettingsStore.setEnabled(this, false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SET_CROSSHAIR -> {
                crosshairEditing = false
                crosshairEditOriginalStyle = null
                controlBubble.exitCrosshairEditorExternally()
                val json = intent.getStringExtra(EXTRA_CROSSHAIR_STYLE_JSON)
                val style = if (json != null) {
                    try { CrosshairStyle.fromJson(JSONObject(json)) } catch (_: Exception) { CrosshairStyle() }
                } else CrosshairStyle()
                lastCrosshairStyle = style
                crosshairOn = crosshairOverlay.show(style, editable = false)
            }
            ACTION_CLEAR_CROSSHAIR -> {
                crosshairEditing = false
                crosshairEditOriginalStyle = null
                controlBubble.exitCrosshairEditorExternally()
                crosshairOverlay.hide()
                crosshairOn = false
            }
            ACTION_SET_STATS_VISIBLE -> {
                val visible = intent.getBooleanExtra(EXTRA_VISIBLE, false)
                statsOn = if (visible && statsOverlay.metrics.hasAnyEnabled) {
                    statsOverlay.show()
                } else {
                    statsOverlay.hide()
                    if (visible) android.widget.Toast.makeText(
                        this,
                        "Pilih indikator di Advanced Tools > Monitor Settings terlebih dahulu",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    false
                }
            }
            ACTION_SET_MONITOR_METRICS -> {
                intent.getStringExtra(EXTRA_METRICS_JSON)?.let(::parseMonitorMetrics)?.let(::updateMonitorMetrics)
            }
            ACTION_SET_COLOR_PRESET -> {
                val preset = intent.getStringExtra(EXTRA_PRESET_NAME) ?: "off"
                ColorFilterManager.apply(this, preset)
            }
        }
        controlBubble.refreshAll()
        return START_STICKY
    }

    private fun toggleDragFromBubble() {
        if (dragEditorActive || dragInputBusy.get()) return
        val current = DragSettingsStore.load(this)
        val enable = !current.enabled
        if (enable && !ShizukuManager.hasPermission()) {
            android.widget.Toast.makeText(
                this,
                "Jalankan Shizuku dan berikan izin ke Game Suite untuk mengaktifkan Drag.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        if (enable) ShizukuManager.ensureServiceBound(this)

        val updated = current.copy(enabled = enable)
        DragSettingsStore.save(this, updated)
        if (enable) {
            dragBubbleOverlay.show(updated, editing = false)
            android.widget.Toast.makeText(this, "Drag aktif · sentuh bubble untuk swipe ke atas", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            dragBubbleOverlay.hide()
            android.widget.Toast.makeText(this, "Drag nonaktif", android.widget.Toast.LENGTH_SHORT).show()
        }
        controlBubble.refreshAll()
    }

    private fun beginDragEdit(): DragSettings? {
        if (dragEditorActive || crosshairEditing || dragInputBusy.get()) return null
        val current = DragSettingsStore.load(this)
        dragEditorOriginalSettings = current
        dragRestoreCrosshair = crosshairOn
        dragRestoreStats = statsOn
        if (crosshairOn) crosshairOverlay.hide()
        if (statsOn) statsOverlay.hide()
        dragEditorActive = true
        // Editor remains usable even when Shizuku is temporarily unavailable.
        dragBubbleOverlay.show(current.copy(enabled = true), editing = true)
        return current
    }

    private fun updateDragEdit(settings: DragSettings) {
        if (!dragEditorActive) return
        val updated = settings.copy(enabled = dragEditorOriginalSettings?.enabled ?: settings.enabled)
        dragBubbleOverlay.update(updated.copy(enabled = true), editing = true)
    }

    private fun saveDragEdit(settings: DragSettings): Boolean {
        if (!dragEditorActive) return false
        val wasEnabled = dragEditorOriginalSettings?.enabled ?: settings.enabled
        val canRun = ShizukuManager.hasPermission()
        val saved = settings.copy(enabled = wasEnabled && canRun)
        DragSettingsStore.save(this, saved)
        finishDragEditOverlay(saved)
        if (wasEnabled && !canRun) {
            android.widget.Toast.makeText(this, "Pengaturan tersimpan, tetapi Drag OFF karena Shizuku belum aktif.", android.widget.Toast.LENGTH_LONG).show()
        }
        return true
    }

    private fun cancelDragEdit() {
        if (!dragEditorActive) return
        val original = dragEditorOriginalSettings ?: DragSettingsStore.load(this)
        finishDragEditOverlay(original)
    }

    private fun finishDragEditOverlay(settings: DragSettings) {
        dragEditorActive = false
        dragEditorOriginalSettings = null
        if (settings.enabled && ShizukuManager.hasPermission()) {
            dragBubbleOverlay.show(settings, editing = false)
        } else {
            dragBubbleOverlay.hide()
        }
        restoreOverlaysAfterDragEdit()
        if (::controlBubble.isInitialized) controlBubble.refreshAll()
    }

    private fun restoreOverlaysAfterDragEdit() {
        if (dragRestoreCrosshair) {
            crosshairOn = crosshairOverlay.show(lastCrosshairStyle ?: currentProfileCrosshairStyle(), editable = false)
        }
        if (dragRestoreStats) {
            statsOn = statsOverlay.show()
        }
        dragRestoreCrosshair = false
        dragRestoreStats = false
    }

    private fun performDragSwipe(startX: Float, startY: Float) {
        if (!dragBubbleOverlay.isVisible() || dragEditorActive) return
        val settings = DragSettingsStore.load(this)
        if (!settings.enabled) return
        if (!ShizukuManager.hasPermission()) {
            DragSettingsStore.setEnabled(this, false)
            dragBubbleOverlay.hide()
            controlBubble.refreshAll()
            android.widget.Toast.makeText(
                this,
                "Drag dimatikan karena izin Shizuku tidak tersedia.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        if (!dragInputBusy.compareAndSet(false, true)) return

        // Remove the bubble window completely before injecting input. If removal
        // fails, cancel instead of sending a gesture into a still-covering overlay.
        if (!dragBubbleOverlay.setTouchEnabled(false)) {
            // Restore touchability if WindowManager rejected the temporary detach.
            dragBubbleOverlay.setTouchEnabled(true)
            dragInputBusy.set(false)
            android.widget.Toast.makeText(
                this,
                "Drag dibatalkan: bubble tidak bisa dilepas sementara dari layar.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        dragMainHandler.postDelayed({
            try {
                dragWorker.execute {
                    val result = DragInputController.sendUpwardSwipe(
                        applicationContext,
                        startX,
                        startY,
                        settings.dragPercent
                    )
                    dragMainHandler.post {
                        try {
                            if (!result.success) {
                                android.widget.Toast.makeText(
                                    this,
                                    "Drag gagal: ${result.message}",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        } finally {
                            if (::dragBubbleOverlay.isInitialized && dragBubbleOverlay.isVisible() && !dragEditorActive) {
                                if (!dragBubbleOverlay.setTouchEnabled(true)) {
                                    android.widget.Toast.makeText(
                                        this,
                                        "Swipe selesai, tetapi bubble gagal dipasang kembali. Matikan lalu aktifkan Drag lagi.",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                            dragInputBusy.set(false)
                        }
                    }
                }
            } catch (e: Exception) {
                if (::dragBubbleOverlay.isInitialized && dragBubbleOverlay.isVisible()) {
                    dragBubbleOverlay.setTouchEnabled(true)
                }
                dragInputBusy.set(false)
                android.widget.Toast.makeText(
                    this,
                    "Drag gagal dijalankan: ${e.message ?: "worker tidak tersedia"}",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }, 100L)
    }

    private fun parseMonitorMetrics(json: String): MonitorMetrics? = try {
        val obj = JSONObject(json)
        MonitorMetrics(
            fps = obj.optBoolean("fps", false),
            cpu = obj.optBoolean("cpu", false),
            ram = obj.optBoolean("ram", false),
            gpu = obj.optBoolean("gpu", false),
            temperature = obj.optBoolean("temperature", false),
            battery = obj.optBoolean("battery", false),
            clock = obj.optBoolean("clock", false)
        )
    } catch (_: Exception) { null }

    private fun currentProfileCrosshairStyle(): CrosshairStyle {
        lastCrosshairStyle?.let { return it }
        val id = GameSessionManager.currentProfileId
        return profileStore.loadAll().firstOrNull { it.id == id }?.crosshairStyle ?: CrosshairStyle()
    }

    private fun beginCrosshairEdit(style: CrosshairStyle): Boolean {
        if (GameSessionManager.currentProfileId == null) return false
        if (!crosshairEditing) {
            crosshairEditOriginalStyle = lastCrosshairStyle ?: currentProfileCrosshairStyle()
            crosshairEditWasOn = crosshairOn
        }
        val original = crosshairEditOriginalStyle ?: style
        val shown = crosshairOverlay.show(style, editable = true) { x, y ->
            val updated = (lastCrosshairStyle ?: style).copy(offsetXDp = x, offsetYDp = y)
            lastCrosshairStyle = updated
            controlBubble.onCrosshairDragPosition(updated)
        }
        if (!shown) {
            crosshairEditing = false
            crosshairEditOriginalStyle = null
            if (crosshairEditWasOn) {
                crosshairOn = crosshairOverlay.show(original, editable = false)
            } else {
                crosshairOverlay.hide()
                crosshairOn = false
            }
            return false
        }
        crosshairEditing = true
        lastCrosshairStyle = style
        crosshairOn = true
        controlBubble.refreshAll()
        return true
    }

    private fun updateCrosshairEdit(style: CrosshairStyle) {
        if (!crosshairEditing) return
        lastCrosshairStyle = style
        crosshairOverlay.updateStyle(style)
    }

    private fun saveCrosshairEdit(style: CrosshairStyle): Boolean {
        val id = GameSessionManager.currentProfileId
        if (id == null) {
            cancelCrosshairEdit()
            return false
        }
        val profile = profileStore.loadAll().firstOrNull { it.id == id }
        if (profile == null) {
            cancelCrosshairEdit()
            return false
        }
        val saved = profile.copy(crosshairEnabled = true, crosshairStyle = style)
        profileStore.upsert(saved)
        lastCrosshairStyle = style
        crosshairEditing = false
        crosshairEditOriginalStyle = null
        crosshairOn = crosshairOverlay.show(style, editable = false)
        controlBubble.refreshAll()
        return crosshairOn
    }

    private fun cancelCrosshairEdit() {
        if (!crosshairEditing) return
        crosshairEditing = false
        val original = crosshairEditOriginalStyle ?: CrosshairStyle()
        crosshairEditOriginalStyle = null
        lastCrosshairStyle = original
        if (crosshairEditWasOn) {
            crosshairOn = crosshairOverlay.show(original, editable = false)
        } else {
            crosshairOverlay.hide()
            crosshairOn = false
        }
        controlBubble.refreshAll()
    }

    private fun updateMonitorMetrics(metrics: MonitorMetrics) {
        MonitorSettingsStore.save(this, metrics)
        statsOverlay.metrics = metrics
        if (statsOn && !metrics.hasAnyEnabled) {
            statsOverlay.hide()
            statsOn = false
        }
    }

    private fun toggleCrosshairFromBubble() {
        if (crosshairEditing) {
            cancelCrosshairEdit()
            return
        }
        if (crosshairOn) {
            crosshairOverlay.hide()
            crosshairOn = false
        } else {
            val style = lastCrosshairStyle ?: currentProfileCrosshairStyle()
            crosshairOn = crosshairOverlay.show(style, editable = false)
            lastCrosshairStyle = style
            if (!crosshairOn) android.widget.Toast.makeText(this, "Izin overlay Game Suite tidak tersedia", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleStatsFromBubble() {
        if (statsOn) {
            statsOverlay.hide()
            statsOn = false
        } else {
            if (!statsOverlay.metrics.hasAnyEnabled) {
                android.widget.Toast.makeText(
                    this,
                    "Pilih indikator di Advanced Tools > Monitor Settings terlebih dahulu",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                return
            }
            statsOn = statsOverlay.show()
            if (!statsOn) android.widget.Toast.makeText(this, "Monitor HUD tidak bisa ditampilkan. Periksa izin overlay.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        dragMainHandler.removeCallbacksAndMessages(null)
        dragWorker.shutdownNow()
        // Do not briefly recreate HUD overlays while the foreground service is shutting down.
        dragEditorActive = false
        dragEditorOriginalSettings = null
        dragRestoreCrosshair = false
        dragRestoreStats = false
        dragBubbleOverlay.hide()
        controlBubble.hide()
        crosshairOverlay.hide()
        statsOverlay.hide()
        ColorFilterManager.clear(this)
        DisplayScaler.reset(this)
        networkMonitor.stop()
        gameTimer.endSession()
        KeepAwakeController.releaseAll()
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val revertIntent = Intent(ResolutionRevertReceiver.ACTION_REVERT).apply {
            setPackage(packageName)
        }
        val revertPendingIntent = PendingIntent.getBroadcast(
            this, 0, revertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_running))
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .addAction(0, "Revert resolution", revertPendingIntent)
            .build()
    }
}
