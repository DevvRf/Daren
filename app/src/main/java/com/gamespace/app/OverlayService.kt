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
import android.graphics.Point
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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
    private lateinit var dragBubbleOverlay: UniversalDragBubbleOverlay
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
    private var dragEditorOriginalSettings: UniversalDragSettings? = null
    private var dragRestoreCrosshair = false
    private var dragRestoreStats = false
    private val profileStore by lazy { GameProfileStore(this) }
    private val dragWorker = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "GameSuite-DragInput").apply { isDaemon = true }
    }
    private val dragMainHandler = Handler(Looper.getMainLooper())
    private val dragInputBusy = AtomicBoolean(false)
    private val dragSessionSequence = AtomicLong(0L)
    private val activeDragSessionId = AtomicLong(0L)
    private val dragActivationGeneration = AtomicLong(0L)
    @Volatile private var dragActivationPending = false
    @Volatile private var shizukuWasReady = false

    private val shizukuStatusListener: (ShizukuManager.ConnectionStatus) -> Unit = { status ->
        val readyNow = status.state == ShizukuManager.ConnectionState.READY
        if (shizukuWasReady && !readyNow) {
            // Never leave Drag looking enabled after either Binder layer has died.
            UniversalDragSettingsStore.setEnabled(this, false)
            if (::dragBubbleOverlay.isInitialized) dragBubbleOverlay.hide()
            stopContinuousDrag()
            if (::controlBubble.isInitialized) controlBubble.refreshAll()
            android.widget.Toast.makeText(
                this,
                "Drag dinonaktifkan: koneksi Shizuku terputus. Hubungkan ulang Shizuku untuk memakai Drag.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
        shizukuWasReady = readyNow
    }

    /** Restores bubble touchability when the shell-side physical-touch monitor ends. */
    private val dragStatePollRunnable = object : Runnable {
        override fun run() {
            val sessionId = activeDragSessionId.get()
            if (sessionId == 0L) return
            try {
                dragWorker.execute {
                    val state = ShizukuManager.getDragState(sessionId)
                    dragMainHandler.post {
                        if (activeDragSessionId.get() != sessionId) return@post
                        when {
                            state == "ACTIVE" || state == "READY" || state == "PREPARING" ->
                                dragMainHandler.postDelayed(this, 140L)
                            else -> {
                                activeDragSessionId.compareAndSet(sessionId, 0L)
                                dragInputBusy.set(false)
                                dragBubbleOverlay.setInputPassThrough(false)
                                dragBubbleOverlay.clearTouchTracking()
                                dragMainHandler.removeCallbacks(this)
                                if (state.startsWith("ERROR:") || state == "UNKNOWN") {
                                    android.widget.Toast.makeText(
                                        this@OverlayService,
                                        "Drag berhenti: ${state.removePrefix("ERROR:").trim()}",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                activeDragSessionId.compareAndSet(sessionId, 0L)
                dragInputBusy.set(false)
                if (::dragBubbleOverlay.isInitialized) {
                    dragBubbleOverlay.setInputPassThrough(false)
                    dragBubbleOverlay.clearTouchTracking()
                }
                dragMainHandler.removeCallbacks(this)
            }
        }
    }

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
        shizukuWasReady = ShizukuManager.isServiceReady()
        ShizukuManager.addStatusListener(shizukuStatusListener)
        if (ShizukuManager.hasPermission()) ShizukuManager.ensureServiceBound(this)

        dragBubbleOverlay = UniversalDragBubbleOverlay(
            context = this,
            onPositionChanged = { updated ->
                if (dragEditorActive) {
                    if (::controlBubble.isInitialized) controlBubble.onDragEditorPositionChanged(updated)
                }
            },
            onTriggerStart = { x, y -> dragMainHandler.post { startContinuousDrag(x, y) } },
            onTriggerStop = { dragMainHandler.post { stopContinuousDrag() } }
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
            isDragEnabled = { UniversalDragSettingsStore.load(this).enabled },
            onToggleDrag = { toggleDragFromBubble() },
            onBeginDragEdit = { beginDragEdit() },
            onUpdateDragEdit = { updateDragEdit(it) },
            onSaveDragEdit = { saveDragEdit(it) },
            onCancelDragEdit = { cancelDragEdit() }
        )
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        startForeground(NOTIF_ID, buildNotification())
        controlBubble.show()
        val savedDrag = UniversalDragSettingsStore.load(this)
        if (savedDrag.enabled && ShizukuManager.hasPermission()) {
            if (ShizukuManager.isServiceReady()) {
                dragBubbleOverlay.show(savedDrag, editing = false)
            } else {
                // Restore the saved trigger only after the Shizuku UserService has rebound.
                dragActivationPending = true
                val requestId = dragActivationGeneration.incrementAndGet()
                try {
                    dragWorker.execute {
                        var ready = ShizukuManager.awaitServiceReady(4500L)
                        if (!ready && ShizukuManager.hasPermission()) {
                            ShizukuManager.rebindUserService(applicationContext)
                            ready = ShizukuManager.awaitServiceReady(4500L)
                        }
                        dragMainHandler.post {
                            if (requestId != dragActivationGeneration.get()) return@post
                            dragActivationPending = false
                            if (ready && ShizukuManager.hasPermission()) {
                                dragBubbleOverlay.show(savedDrag, editing = false)
                            } else {
                                UniversalDragSettingsStore.setEnabled(this, false)
                                android.widget.Toast.makeText(
                                    this, "Drag dinonaktifkan: Shizuku UserService tidak tersambung.",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                            controlBubble.refreshAll()
                        }
                    }
                } catch (_: Exception) {
                    dragActivationPending = false
                    UniversalDragSettingsStore.setEnabled(this, false)
                }
            }
        } else if (savedDrag.enabled) {
            // Do not show a live-looking bubble when Shizuku permission was revoked.
            UniversalDragSettingsStore.setEnabled(this, false)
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
        if (dragEditorActive) return
        if (dragActivationPending) {
            android.widget.Toast.makeText(
                this, "Shizuku sedang disiapkan. Tunggu sampai selesai.",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        val current = UniversalDragSettingsStore.load(this)

        if (current.enabled) {
            UniversalDragSettingsStore.save(this, current.copy(enabled = false))
            dragBubbleOverlay.hide()
            stopContinuousDrag()
            controlBubble.refreshAll()
            android.widget.Toast.makeText(this, "Drag nonaktif", android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        if (dragInputBusy.get()) return
        val shizukuStatus = ShizukuManager.refreshStatus(this, autoBind = false)
        if (shizukuStatus.state != ShizukuManager.ConnectionState.READY &&
            shizukuStatus.state != ShizukuManager.ConnectionState.CONNECTING
        ) {
            if (shizukuStatus.state == ShizukuManager.ConnectionState.NOT_RUNNING) {
                ShizukuManager.openShizukuApp(this)
            }
            android.widget.Toast.makeText(
                this,
                "Drag belum aktif: ${shizukuStatus.message}",
                android.widget.Toast.LENGTH_LONG
            ).show()
            controlBubble.refreshAll()
            return
        }
        if (!ShizukuManager.hasPermission()) {
            android.widget.Toast.makeText(
                this,
                "Drag belum aktif: izinkan Game Suite dari aplikasi Shizuku.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }

        if (ShizukuManager.isServiceReady()) {
            enableDragAfterShizukuReady()
            return
        }

        // Bind while the bubble is still hidden. Never make the trigger pass-through
        // and then wait seconds for a Shizuku service to start after the user's DOWN.
        dragActivationPending = true
        val requestId = dragActivationGeneration.incrementAndGet()
        ShizukuManager.ensureServiceBound(this)
        android.widget.Toast.makeText(
            this, "Menghubungkan Drag ke Shizuku…", android.widget.Toast.LENGTH_SHORT
        ).show()
        try {
            dragWorker.execute {
                var ready = ShizukuManager.awaitServiceReady(4500L)
                if (!ready && ShizukuManager.hasPermission()) {
                    ShizukuManager.rebindUserService(applicationContext)
                    ready = ShizukuManager.awaitServiceReady(4500L)
                }
                dragMainHandler.post {
                    if (requestId != dragActivationGeneration.get()) return@post
                    dragActivationPending = false
                    if (ready && ShizukuManager.hasPermission()) {
                        enableDragAfterShizukuReady()
                    } else {
                        android.widget.Toast.makeText(
                            this,
                            "Drag gagal diaktifkan: Shizuku UserService belum siap. ${ShizukuManager.lastBindError().orEmpty()}".trim(),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                    controlBubble.refreshAll()
                }
            }
        } catch (e: Exception) {
            dragActivationPending = false
            android.widget.Toast.makeText(
                this, "Gagal menyiapkan Shizuku: ${e.message ?: e.javaClass.simpleName}",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun enableDragAfterShizukuReady() {
        if (!ShizukuManager.hasPermission() || !ShizukuManager.isServiceReady()) {
            android.widget.Toast.makeText(
                this, "Shizuku belum siap. Pastikan Shizuku aktif dan izin Game Suite diberikan.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        val updated = UniversalDragSettingsStore.load(this).copy(enabled = true)
        UniversalDragSettingsStore.save(this, updated)
        dragBubbleOverlay.show(updated, editing = false)
        android.widget.Toast.makeText(
            this, "Drag aktif · tahan bubble untuk scroll ke atas", android.widget.Toast.LENGTH_SHORT
        ).show()
        controlBubble.refreshAll()
    }

    private fun beginDragEdit(): UniversalDragSettings? {
        if (dragEditorActive || crosshairEditing || dragInputBusy.get()) return null
        val current = UniversalDragSettingsStore.load(this)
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

    private fun updateDragEdit(settings: UniversalDragSettings) {
        if (!dragEditorActive) return
        val updated = settings.copy(enabled = dragEditorOriginalSettings?.enabled ?: settings.enabled)
        dragBubbleOverlay.update(updated.copy(enabled = true), editing = true)
    }

    private fun saveDragEdit(settings: UniversalDragSettings): Boolean {
        if (!dragEditorActive) return false
        val wasEnabled = dragEditorOriginalSettings?.enabled ?: settings.enabled
        val canRun = ShizukuManager.hasPermission()
        val saved = settings.copy(enabled = wasEnabled && canRun)
        UniversalDragSettingsStore.save(this, saved)
        finishDragEditOverlay(saved)
        if (wasEnabled && !canRun) {
            android.widget.Toast.makeText(this, "Pengaturan tersimpan, tetapi Drag OFF karena Shizuku belum aktif.", android.widget.Toast.LENGTH_LONG).show()
        }
        return true
    }

    private fun cancelDragEdit() {
        if (!dragEditorActive) return
        val original = dragEditorOriginalSettings ?: UniversalDragSettingsStore.load(this)
        finishDragEditOverlay(original)
    }

    private fun finishDragEditOverlay(settings: UniversalDragSettings) {
        dragEditorActive = false
        dragEditorOriginalSettings = null
        if (settings.enabled && ShizukuManager.hasPermission() && ShizukuManager.isServiceReady()) {
            // Keep the same Bubble visible and locked after SAVE; only Quick Toggle OFF hides it.
            dragBubbleOverlay.show(settings, editing = false)
        } else {
            dragBubbleOverlay.hide()
            if (settings.enabled) UniversalDragSettingsStore.setEnabled(this, false)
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

    private fun startContinuousDrag(startX: Float, startY: Float) {
        if (!dragBubbleOverlay.isVisible() || dragEditorActive) return
        val settings = UniversalDragSettingsStore.load(this)
        if (!settings.enabled) return
        if (!ShizukuManager.hasPermission() || !ShizukuManager.isServiceReady()) {
            android.widget.Toast.makeText(
                this,
                "Drag tidak siap: aktifkan Shizuku dan pastikan UserService terhubung.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        if (!dragInputBusy.compareAndSet(false, true)) return

        val bounds = dragBubbleOverlay.getScreenBounds()
        if (bounds == null) {
            dragInputBusy.set(false)
            android.widget.Toast.makeText(this, "Drag gagal membaca posisi bubble.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val displaySize = Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealSize(displaySize)
        @Suppress("DEPRECATION")
        val displayRotation = windowManager.defaultDisplay.rotation

        val plan = UniversalDragMotionController.createPlan(
            context = applicationContext,
            startY = startY,
            dragPercent = settings.dragPercent
        )
        if (plan == null) {
            dragInputBusy.set(false)
            android.widget.Toast.makeText(
                this,
                "Posisi bubble terlalu dekat dengan tepi atas. Pindahkan lebih ke bawah.",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }

        val sessionId = dragSessionSequence.incrementAndGet().coerceAtLeast(1L)
        activeDragSessionId.set(sessionId)

        // Phase 1: attach getevent and validate shell input while the physical
        // touch is still owned by the bubble. ACTION_UP still reaches the app here.
        try {
            dragWorker.execute {
                val prepared = try {
                    ShizukuManager.prepareContinuousDrag(
                    sessionId,
                    startX,
                    startY,
                    bounds.left.toFloat(),
                    bounds.top.toFloat(),
                    bounds.right.toFloat(),
                    bounds.bottom.toFloat(),
                    displaySize.x,
                    displaySize.y,
                    displayRotation
                    )
                } catch (e: Exception) {
                    "ERROR:${e.message ?: e.javaClass.simpleName}"
                }
                val preparedState = if (prepared.startsWith("OK:")) {
                    try {
                        ShizukuManager.getDragState(sessionId)
                    } catch (e: Exception) {
                        "ERROR:${e.message ?: e.javaClass.simpleName}"
                    }
                } else prepared

                dragMainHandler.post {
                    if (activeDragSessionId.get() != sessionId) {
                        dragWorker.execute { ShizukuManager.stopContinuousDrag(sessionId) }
                        return@post
                    }
                    if (!prepared.startsWith("OK:") || preparedState != "READY") {
                        activeDragSessionId.compareAndSet(sessionId, 0L)
                        dragInputBusy.set(false)
                        dragBubbleOverlay.clearTouchTracking()
                        val message = if (!prepared.startsWith("OK:")) prepared else preparedState
                        android.widget.Toast.makeText(
                            this,
                            "Drag gagal menyiapkan input: ${message.removePrefix("ERROR:").trim()}",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                        return@post
                    }

                    // Phase 2: keep the same visible window attached, but make it
                    // non-touchable so the synthetic shell stream is hit-tested
                    // against the foreground app behind the bubble.
                    if (!dragBubbleOverlay.setInputPassThrough(true)) {
                        activeDragSessionId.compareAndSet(sessionId, 0L)
                        dragInputBusy.set(false)
                        dragBubbleOverlay.clearTouchTracking()
                        dragWorker.execute { ShizukuManager.stopContinuousDrag(sessionId) }
                        android.widget.Toast.makeText(
                            this,
                            "Drag gagal: Android menolak mode sentuhan tembus pada bubble.",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                        return@post
                    }

                    // Give WindowManager/InputDispatcher one frame to publish the
                    // NOT_TOUCHABLE flag before injecting ACTION_DOWN.
                    dragMainHandler.postDelayed({
                        if (activeDragSessionId.get() != sessionId) {
                            dragWorker.execute { ShizukuManager.stopContinuousDrag(sessionId) }
                            return@postDelayed
                        }
                        try {
                            dragWorker.execute {
                                val result = try {
                                    ShizukuManager.startPreparedContinuousDrag(
                                        sessionId, plan.endY, plan.durationMs
                                    )
                                } catch (e: Exception) {
                                    "ERROR:${e.message ?: e.javaClass.simpleName}"
                                }
                                dragMainHandler.post {
                                    if (activeDragSessionId.get() != sessionId) {
                                        if (result.startsWith("OK:")) {
                                            dragWorker.execute { ShizukuManager.stopContinuousDrag(sessionId) }
                                        }
                                    } else if (result == "OK:started") {
                                        dragMainHandler.removeCallbacks(dragStatePollRunnable)
                                        dragMainHandler.postDelayed(dragStatePollRunnable, 140L)
                                    } else {
                                        activeDragSessionId.compareAndSet(sessionId, 0L)
                                        dragInputBusy.set(false)
                                        dragBubbleOverlay.setInputPassThrough(false)
                                        dragBubbleOverlay.clearTouchTracking()
                                        if (result.startsWith("ERROR:")) {
                                            android.widget.Toast.makeText(
                                                this,
                                                "Drag gagal dimulai: ${result.removePrefix("ERROR:").trim()}",
                                                android.widget.Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            activeDragSessionId.compareAndSet(sessionId, 0L)
                            dragInputBusy.set(false)
                            dragBubbleOverlay.setInputPassThrough(false)
                            dragBubbleOverlay.clearTouchTracking()
                            android.widget.Toast.makeText(
                                this,
                                "Drag gagal dijalankan: ${e.message ?: e.javaClass.simpleName}",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }, 60L)
                }
            }
        } catch (e: Exception) {
            activeDragSessionId.compareAndSet(sessionId, 0L)
            dragInputBusy.set(false)
            android.widget.Toast.makeText(
                this, "Drag gagal disiapkan: ${e.message ?: e.javaClass.simpleName}",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun stopContinuousDrag() {
        val sessionId = activeDragSessionId.getAndSet(0L)
        dragMainHandler.removeCallbacks(dragStatePollRunnable)
        if (::dragBubbleOverlay.isInitialized) {
            dragBubbleOverlay.setInputPassThrough(false)
            dragBubbleOverlay.clearTouchTracking()
        }
        dragInputBusy.set(false)
        if (sessionId == 0L) return
        try {
            // stopDrag also cancels a session that is still being prepared.
            dragWorker.execute { ShizukuManager.stopContinuousDrag(sessionId) }
        } catch (_: Exception) {
            // UserService shutdown releases any active synthetic pointer.
        }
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
        ShizukuManager.removeStatusListener(shizukuStatusListener)
        super.onDestroy()
        isRunning = false
        dragActivationGeneration.incrementAndGet()
        dragActivationPending = false
        dragMainHandler.removeCallbacksAndMessages(null)
        val dragSessionId = activeDragSessionId.getAndSet(0L)
        try {
            if (dragSessionId != 0L) {
                dragWorker.submit { ShizukuManager.stopContinuousDrag(dragSessionId) }
                    .get(700, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        } catch (_: Exception) {
        }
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
