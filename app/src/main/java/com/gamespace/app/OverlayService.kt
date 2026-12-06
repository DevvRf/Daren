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
import android.util.Log
import android.graphics.Point
import android.view.WindowManager
import android.provider.Settings
import android.widget.Toast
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
        const val ACTION_MACRO_EDIT_TRIGGERS = "com.gamespace.app.MACRO_EDIT_TRIGGERS"
        const val ACTION_MACRO_REFRESH_TRIGGERS = "com.gamespace.app.MACRO_REFRESH_TRIGGERS"
        const val ACTION_SET_DRAG_ENABLED = "com.gamespace.app.SET_DRAG_ENABLED"
        const val ACTION_RECOVERY_RESTORE = "com.gamespace.app.RECOVERY_RESTORE"

        const val EXTRA_CROSSHAIR_STYLE_JSON = "crosshair_style_json"
        const val EXTRA_VISIBLE = "visible"
        const val EXTRA_PRESET_NAME = "preset_name"
        const val EXTRA_METRICS_JSON = "metrics_json"

        @Volatile
        var isRunning: Boolean = false
            private set
        @Volatile
        private var activeInstance: OverlayService? = null
        @Volatile
        private var panelRecoveryNeeded: Boolean = false

        fun panelNeedsRecovery(): Boolean = panelRecoveryNeeded

        /** Called by GameMonitorService; all WindowManager operations are posted to the UI thread. */
        fun recoverDetachedPanel(): Boolean {
            val service = activeInstance ?: return false
            service.macroMainHandler.post {
                val restored = runCatching { service.controlBubble.recoverUnexpectedDetach() }.getOrDefault(false)
                panelRecoveryNeeded = service.controlBubble.needsUnexpectedRecovery()
                if (restored) android.util.Log.i("GameSuiteOverlayRecovery", "Detached panel reattached on main thread")
                else android.util.Log.w("GameSuiteOverlayRecovery", "Panel reattach attempt did not attach a window")
            }
            return true
        }
    }

    private lateinit var crosshairOverlay: CrosshairOverlayView
    private lateinit var statsOverlay: StatsOverlayView
    private lateinit var controlBubble: FloatingControlBubble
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
    private val profileStore by lazy { GameProfileStore(this) }
    private val macroStore by lazy { MacroStore(this) }
    private val macroExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "GameSuite-MacroControl").apply { isDaemon = true } }
    private val macroMainHandler = Handler(Looper.getMainLooper())
    private var macroOverlay: MacroTriggerOverlay? = null
    @Volatile private var macroEditorOpen = false
    @Volatile private var macroEditorProfileId: String? = null
    @Volatile private var activeMacroProfileId: String? = null

    private lateinit var dragBubbleOverlay: DragBubbleOverlay
    private var dragEditorOverlay: DragEditorOverlay? = null
    private val dragExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "GameSuite-DragControl").apply { isDaemon = true } }
    private val dragMainHandler = Handler(Looper.getMainLooper())
    private val dragSessionSequence = AtomicLong(0L)
    private val activeDragSessionId = AtomicLong(0L)
    private val dragInputBusy = AtomicBoolean(false)
    private val pendingDragStopCallbacks = mutableListOf<() -> Unit>()
    private val dragActivationGeneration = AtomicLong(0L)
    @Volatile private var dragActivationPending = false
    @Volatile private var dragEditorActive = false
    private var dragEditOriginalSettings: DragSettings? = null
    private var dragEditWorkingSettings: DragSettings? = null

    private val dragStatePollRunnable = object : Runnable {
        override fun run() {
            val sessionId = activeDragSessionId.get()
            if (sessionId == 0L || !dragInputBusy.get()) return
            try {
                dragExecutor.execute {
                    val state = try { DragShizukuClient.dragState(this@OverlayService, sessionId) }
                    catch (error: Throwable) { "RPC_ERROR: ${error.message ?: error.javaClass.simpleName}" }
                    dragMainHandler.post {
                        if (activeDragSessionId.get() != sessionId) return@post
                        when {
                            state == "ACTIVE" || state == "READY" || state == "PREPARING" || state.startsWith("RELEASING:") ->
                                dragMainHandler.postDelayed(this, 140L)
                            state == "STOPPED" || state.startsWith("OK:") ->
                                finishDragSession(sessionId, null)
                            state.startsWith("RPC_ERROR:") -> {
                                Log.e("GameSuiteDrag", state)
                                try {
                                    dragExecutor.execute {
                                        val stop = try { DragShizukuClient.stopDrag(this@OverlayService, sessionId) }
                                        catch (error: Throwable) { "ERROR: ${error.message ?: error.javaClass.simpleName}" }
                                        dragMainHandler.post {
                                            if (activeDragSessionId.get() == sessionId) {
                                                if (stop.startsWith("OK:")) finishDragSession(sessionId, null)
                                                else dragMainHandler.postDelayed(this, 500L)
                                            }
                                        }
                                    }
                                } catch (_: java.util.concurrent.RejectedExecutionException) {
                                    dragMainHandler.postDelayed(this, 500L)
                                }
                            }
                            state.startsWith("ERROR:") ->
                                // DragShellEngine now exposes ERROR only after the
                                // synthetic pointer is confirmed released. While a
                                // pointer is down, its state remains RELEASING.
                                finishDragSession(sessionId, state.removePrefix("ERROR:").trim())
                            state == "UNKNOWN" -> {
                                // Ask the shell process to stop this session explicitly;
                                // never unlock a new DOWN merely because state lookup is unknown.
                                try {
                                    dragExecutor.execute {
                                        val stop = try { DragShizukuClient.stopDrag(this@OverlayService, sessionId) }
                                        catch (error: Throwable) { "ERROR: ${error.message ?: error.javaClass.simpleName}" }
                                        dragMainHandler.post {
                                            if (activeDragSessionId.get() != sessionId) return@post
                                            if (stop.startsWith("OK:")) finishDragSession(sessionId, null)
                                            else dragMainHandler.postDelayed(this, 500L)
                                        }
                                    }
                                } catch (_: java.util.concurrent.RejectedExecutionException) {
                                    dragMainHandler.postDelayed(this, 500L)
                                }
                            }
                            else -> dragMainHandler.postDelayed(this, 300L)
                        }
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) { }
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
        dragBubbleOverlay = DragBubbleOverlay(
            context = this,
            onPositionChanged = { updated ->
                if (!dragEditorActive && !dragInputBusy.get()) DragSettingsStore.save(this, updated)
            },
            onTriggerStart = { x, y -> startContinuousDrag(x, y) },
            onTriggerStop = { stopContinuousDrag() }
        )
        networkMonitor.start()
        gameTimer.startSession()
        controlBubble = FloatingControlBubble(
            context = this,
            isCrosshairOn = { crosshairOn },
            isStatsOn = { statsOn },
            onToggleCrosshair = { toggleCrosshairFromBubble() },
            onToggleStats = { toggleStatsFromBubble() },
            isDragOn = { DragSettingsStore.load(this).enabled },
            onToggleDrag = { toggleDragFromBubble() },
            onEditDrag = { openDragEditor() },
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
            onEditMacroTriggers = { openMacroTriggerEditor() },
            onRecoveryEligibilityChanged = { panelRecoveryNeeded = it }
        )
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        startForeground(NOTIF_ID, buildNotification())
        controlBubble.show()
        activeInstance = this
        if (DragSettingsStore.load(this).enabled) activateDrag(showToast = false, persistEnabled = true)
        macroMainHandler.post { refreshMacroTriggerOverlay() }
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
                // Profile colour changes take ownership back from Thermal Filter first.
                // The manager restores only its own matrix and never overwrites an external change.
                val thermalReleased = if (ThermalFilterManager.isEnabled(this)) {
                    ThermalFilterManager.disable(this).also { restored ->
                        if (!restored.success) {
                            Log.w("GameSuiteThermalFilter", "Could not release thermal matrix before profile preset: ${restored.message}")
                        }
                    }.success
                } else true
                // Fail closed: never replace the matrix while a thermal restore is unresolved.
                if (thermalReleased) ColorFilterManager.apply(this, preset)
            }
            ACTION_MACRO_EDIT_TRIGGERS -> openMacroTriggerEditor()
            ACTION_MACRO_REFRESH_TRIGGERS -> refreshMacroTriggerOverlay()
            ACTION_SET_DRAG_ENABLED -> {
                if (intent.getBooleanExtra(EXTRA_VISIBLE, false)) activateDrag(showToast = true, persistEnabled = true)
                else disableDrag(showToast = true)
            }
            ACTION_RECOVERY_RESTORE -> restoreActiveProfileAfterRecovery()
        }
        controlBubble.refreshAll()
        return START_STICKY
    }

    /** Reapply non-input profile visuals after the overlay service itself is recreated. */
    private fun restoreActiveProfileAfterRecovery() {
        val profileId = GameSessionManager.currentProfileId ?: return
        val profile = profileStore.loadAll().firstOrNull { it.id == profileId } ?: return
        lastCrosshairStyle = profile.crosshairStyle
        crosshairOn = if (profile.crosshairEnabled) {
            crosshairOverlay.show(profile.crosshairStyle, editable = false)
        } else {
            crosshairOverlay.hide()
            false
        }
        val thermalReleased = if (ThermalFilterManager.isEnabled(this)) {
            val restored = runCatching { ThermalFilterManager.disable(this) }.getOrElse {
                ThermalFilterManager.Result(false, true, it.message ?: "Thermal restore failed")
            }
            if (!restored.success) Log.w("GameSuiteThermalFilter", "Recovery could not release filter: ${restored.message}")
            restored.success
        } else true
        if (thermalReleased) {
            runCatching { ColorFilterManager.apply(this, profile.colorPreset) }
                .onFailure { android.util.Log.w("GameSuiteOverlayRecovery", "Could not restore color preset", it) }
        }
        controlBubble.refreshAll()
        android.util.Log.i("GameSuiteOverlayRecovery", "Restored overlay profile visuals for ${profile.id}")
    }

    private fun toggleDragFromBubble() {
        val current = DragSettingsStore.load(this)
        if (current.enabled || dragActivationPending) disableDrag(showToast = true)
        else activateDrag(showToast = true, persistEnabled = true)
    }

    private fun activateDrag(showToast: Boolean, persistEnabled: Boolean) {
        if (dragActivationPending) return
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin tampil di atas aplikasi diperlukan untuk Drag.", Toast.LENGTH_LONG).show()
            if (persistEnabled) DragSettingsStore.setEnabled(this, false)
            controlBubble.refreshAll()
            return
        }
        if (!ShizukuManager.hasPermission()) {
            ShizukuManager.requestPermission()
            Toast.makeText(this, "Aktifkan Shizuku dan berikan izin Game Suite untuk memakai Drag.", Toast.LENGTH_LONG).show()
            if (persistEnabled) DragSettingsStore.setEnabled(this, false)
            controlBubble.refreshAll()
            return
        }

        val generation = dragActivationGeneration.incrementAndGet()
        dragActivationPending = true
        try {
            dragExecutor.execute {
                val runtime = try { DragShizukuClient.runtimeInfo(this) }
                catch (error: Throwable) { "ERROR: ${error.message ?: error.javaClass.simpleName}" }
                val runtimeUid = try { JSONObject(runtime).optInt("uid", -1) } catch (_: Exception) { -1 }
                val support = if (runtimeUid == 2000 && !runtime.startsWith("ERROR:")) {
                    try { DragShizukuClient.checkDragSupport(this) }
                    catch (error: Throwable) { "ERROR: ${error.message ?: error.javaClass.simpleName}" }
                } else "ERROR: Runtime Shizuku harus berjalan sebagai ADB shell (UID 2000)."
                dragMainHandler.post {
                    if (generation != dragActivationGeneration.get()) return@post
                    dragActivationPending = false
                    if (support == "OK:ready") {
                        val settings = DragSettingsStore.load(this).copy(enabled = true)
                        val bubbleShown = dragBubbleOverlay.show(settings, editing = false)
                        if (bubbleShown) {
                            DragSettingsStore.save(this, settings)
                            if (showToast) Toast.makeText(this, "Drag ON · tahan bubble untuk mulai", Toast.LENGTH_SHORT).show()
                        } else {
                            DragSettingsStore.setEnabled(this, false)
                            Toast.makeText(this, "Drag gagal diaktifkan: bubble overlay tidak bisa ditampilkan.", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        DragSettingsStore.setEnabled(this, false)
                        dragBubbleOverlay.hide()
                        val detail = support.removePrefix("ERROR:").trim().ifBlank {
                            "Perangkat tidak mendukung pembacaan touchscreen atau injeksi input melalui Shizuku."
                        }
                        Toast.makeText(this, "Drag gagal diaktifkan: $detail", Toast.LENGTH_LONG).show()
                    }
                    controlBubble.refreshAll()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            dragActivationPending = false
            DragSettingsStore.setEnabled(this, false)
            controlBubble.refreshAll()
        }
    }

    private fun disableDrag(showToast: Boolean) {
        dragActivationGeneration.incrementAndGet()
        dragActivationPending = false
        DragSettingsStore.setEnabled(this, false)
        // Hide the indicator only after the shell engine has released any active
        // synthetic pointer. This guarantees OFF cannot leave a held touch behind.
        stopContinuousDrag {
            if (::dragBubbleOverlay.isInitialized) dragBubbleOverlay.hide()
        }
        if (showToast) Toast.makeText(this, "Drag OFF · bubble disembunyikan", Toast.LENGTH_SHORT).show()
        controlBubble.refreshAll()
    }

    private fun openDragEditor() {
        if (dragEditorActive) return
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin tampil di atas aplikasi diperlukan untuk Drag Editor.", Toast.LENGTH_LONG).show()
            return
        }
        val original = DragSettingsStore.load(this)
        dragEditorActive = true
        dragEditOriginalSettings = original
        dragEditWorkingSettings = original
        controlBubble.hideForDragEdit()
        // Finish any active shell pointer before displaying the edit preview.
        stopContinuousDrag { showDragEditorPreview(original) }
    }

    private fun showDragEditorPreview(original: DragSettings) {
        if (!dragEditorActive) return
        try {
            if (!dragBubbleOverlay.show(original.copy(enabled = true), editing = true)) {
                throw IllegalStateException("Bubble preview tidak bisa ditampilkan.")
            }
            val editor = DragEditorOverlay(
                context = this,
                initialSettings = original,
                onSettingsChanged = { changed ->
                    val preview = changed.copy(enabled = true)
                    dragEditWorkingSettings = changed.copy(enabled = original.enabled)
                    dragBubbleOverlay.update(preview, editing = true)
                },
                onSaveAndQuit = { finalValue -> finishDragEditor(finalValue, save = true) }
            )
            dragEditorOverlay = editor
            if (!editor.show()) throw IllegalStateException("Panel Drag Editor tidak bisa ditampilkan.")
        } catch (error: Throwable) {
            dragEditorOverlay?.dismiss()
            dragEditorOverlay = null
            dragEditorActive = false
            dragEditOriginalSettings = null
            dragEditWorkingSettings = null
            dragBubbleOverlay.hide()
            controlBubble.restoreAfterDragEdit()
            Toast.makeText(this, "Drag Editor gagal dibuka: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun finishDragEditor(value: DragSettings, save: Boolean) {
        if (!dragEditorActive) return
        val original = dragEditOriginalSettings ?: DragSettingsStore.load(this)
        val saved = value.copy(enabled = original.enabled)
        if (save) DragSettingsStore.save(this, saved)
        dragEditorOverlay?.dismiss()
        dragEditorOverlay = null
        dragEditorActive = false
        dragEditOriginalSettings = null
        dragEditWorkingSettings = null
        val bubbleShown = if (saved.enabled) dragBubbleOverlay.show(saved, editing = false).also { shown ->
            if (!shown) DragSettingsStore.setEnabled(this, false)
        } else {
            dragBubbleOverlay.hide()
            false
        }
        controlBubble.restoreAfterDragEdit()
        controlBubble.refreshAll()
        val message = when {
            !save -> "Drag Editor ditutup"
            saved.enabled && !bubbleShown -> "Pengaturan disimpan, tetapi bubble gagal ditampilkan; Drag OFF"
            else -> "Drag settings disimpan · posisi bubble dikunci"
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun startContinuousDrag(startX: Float, startY: Float) {
        if (dragEditorActive || !DragSettingsStore.load(this).enabled || !dragInputBusy.compareAndSet(false, true)) return
        if (!ShizukuManager.hasPermission()) {
            dragInputBusy.set(false)
            disableDrag(showToast = false)
            Toast.makeText(this, "Drag berhenti: koneksi Shizuku tidak tersedia.", Toast.LENGTH_LONG).show()
            return
        }
        val bounds = dragBubbleOverlay.getScreenBounds()
        if (bounds == null) {
            dragInputBusy.set(false)
            return
        }
        val settings = DragSettingsStore.load(this)
        val plan = DragInputController.createPlan(this, startY, settings.dragSpeedPercent)
        if (plan == null) {
            dragInputBusy.set(false)
            Toast.makeText(this, "Posisi bubble terlalu dekat tepi atas. Geser bubble lebih ke bawah di Drag Editor.", Toast.LENGTH_SHORT).show()
            return
        }
        val sessionId = dragSessionSequence.incrementAndGet().coerceAtLeast(1L)
        activeDragSessionId.set(sessionId)
        val screen = DragShizukuClient.screenSize(this)
        val rotation = try {
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        } catch (_: Exception) { 0 }

        try {
            dragExecutor.execute {
                val prepared = try {
                    DragShizukuClient.prepareDrag(
                        this, sessionId, startX, startY,
                        bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
                        screen.x, screen.y, rotation
                    )
                } catch (error: Throwable) { "ERROR: ${error.message ?: error.javaClass.simpleName}" }

                dragMainHandler.post {
                    if (activeDragSessionId.get() != sessionId) {
                        try { dragExecutor.execute { DragShizukuClient.stopDrag(this, sessionId) } } catch (_: Exception) { }
                        return@post
                    }
                    if (prepared != "OK:ready") {
                        if (prepared.startsWith("RELEASING:")) {
                            dragMainHandler.removeCallbacks(dragStatePollRunnable)
                            dragMainHandler.postDelayed(dragStatePollRunnable, 140L)
                        } else {
                            finishDragSession(sessionId, prepared.removePrefix("ERROR:").removePrefix("OK:").trim())
                        }
                        return@post
                    }
                    if (!dragBubbleOverlay.setInputPassThrough(true)) {
                        finishDragSession(sessionId, "Android menolak mode sentuhan tembus pada bubble.")
                        try { dragExecutor.execute { DragShizukuClient.stopDrag(this, sessionId) } } catch (_: Exception) { }
                        return@post
                    }
                    // Let WindowManager publish FLAG_NOT_TOUCHABLE before shell injects ACTION_DOWN.
                    dragMainHandler.postDelayed({
                        if (activeDragSessionId.get() != sessionId) {
                            try { dragExecutor.execute { DragShizukuClient.stopDrag(this, sessionId) } } catch (_: Exception) { }
                            return@postDelayed
                        }
                        try {
                            dragExecutor.execute {
                                val result = try {
                                    DragShizukuClient.startDrag(this, sessionId, plan.endY, plan.durationMs)
                                } catch (error: Throwable) { "ERROR: ${error.message ?: error.javaClass.simpleName}" }
                                dragMainHandler.post {
                                    if (activeDragSessionId.get() != sessionId) {
                                        if (result == "OK:started") try { dragExecutor.execute { DragShizukuClient.stopDrag(this, sessionId) } } catch (_: Exception) { }
                                    } else if (result == "OK:started") {
                                        dragMainHandler.removeCallbacks(dragStatePollRunnable)
                                        dragMainHandler.postDelayed(dragStatePollRunnable, 120L)
                                    } else if (result == "OK:CANCELLED") {
                                        finishDragSession(sessionId, null)
                                    } else if (result.startsWith("RELEASING:")) {
                                        dragMainHandler.removeCallbacks(dragStatePollRunnable)
                                        dragMainHandler.postDelayed(dragStatePollRunnable, 140L)
                                    } else {
                                        // An error response does not prove that an
                                        // already injected DOWN has been released.
                                        try { dragExecutor.execute { DragShizukuClient.stopDrag(this, sessionId) } } catch (_: Exception) { }
                                        dragMainHandler.removeCallbacks(dragStatePollRunnable)
                                        dragMainHandler.postDelayed(dragStatePollRunnable, 140L)
                                    }
                                }
                            }
                        } catch (error: Throwable) {
                            finishDragSession(sessionId, error.message ?: error.javaClass.simpleName)
                        }
                    }, 60L)
                }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            finishDragSession(sessionId, "Kontrol Drag sedang ditutup.")
        }
    }

    private fun finishDragSession(sessionId: Long, error: String?) {
        if (!activeDragSessionId.compareAndSet(sessionId, 0L)) return
        dragMainHandler.removeCallbacks(dragStatePollRunnable)
        dragInputBusy.set(false)
        if (::dragBubbleOverlay.isInitialized) {
            dragBubbleOverlay.setInputPassThrough(false)
            dragBubbleOverlay.clearTouchTracking()
        }
        if (!error.isNullOrBlank()) {
            Log.e("GameSuiteDrag", error)
            val concise = when {
                error.contains("ACTION_UP", ignoreCase = true) || error.contains("ACTION_CANCEL", ignoreCase = true) ->
                    "Input Drag gagal dilepas. Detail: log GameSuiteDrag."
                error.contains("prior Drag pointer", ignoreCase = true) ->
                    "Sesi Drag sebelumnya belum selesai dipulihkan."
                error.contains("ACTION_MOVE", ignoreCase = true) ->
                    "Gerakan Drag ditolak sistem. Detail: log GameSuiteDrag."
                error.contains("touchscreen monitor", ignoreCase = true) ->
                    "Pembacaan sentuhan terputus. Detail: log GameSuiteDrag."
                error.contains("Shizuku", ignoreCase = true) ->
                    "Koneksi Shizuku bermasalah. Periksa status Shizuku."
                else -> "Drag gagal. Detail lengkap: log GameSuiteDrag."
            }
            Toast.makeText(this, concise, Toast.LENGTH_LONG).show()
        }
        val callbacks = pendingDragStopCallbacks.toList()
        pendingDragStopCallbacks.clear()
        callbacks.forEach { callback ->
            try { callback.invoke() } catch (error: Throwable) { Log.e("GameSuiteDrag", "Stop callback failed", error) }
        }
    }

    /**
     * Requests release but keeps Drag busy and the bubble pass-through until the
     * shell confirms that its synthetic pointer is no longer down. RELEASING is
     * not success: it must remain polled, otherwise the next DOWN collides with
     * the previous pointer and produces the misleading cooldown toast.
     */
    private fun stopContinuousDrag(afterStop: (() -> Unit)? = null) {
        if (afterStop != null) pendingDragStopCallbacks.add(afterStop)
        val sessionId = activeDragSessionId.get()
        if (sessionId == 0L) {
            dragInputBusy.set(false)
            dragMainHandler.removeCallbacks(dragStatePollRunnable)
            if (::dragBubbleOverlay.isInitialized) {
                dragBubbleOverlay.setInputPassThrough(false)
                dragBubbleOverlay.clearTouchTracking()
            }
            val callbacks = pendingDragStopCallbacks.toList()
            pendingDragStopCallbacks.clear()
            callbacks.forEach { callback -> try { callback.invoke() } catch (error: Throwable) { Log.e("GameSuiteDrag", "Stop callback failed", error) } }
            return
        }

        // Do not clear activeDragSessionId/dragInputBusy here. The shell owns the
        // authoritative pointer state and the poller unlocks only after STOPPED.
        try {
            dragExecutor.execute {
                val result = try { DragShizukuClient.stopDrag(this, sessionId) }
                catch (error: Throwable) { "ERROR: ${error.message ?: error.javaClass.simpleName}" }
                dragMainHandler.post {
                    if (activeDragSessionId.get() != sessionId) return@post
                    when {
                        result.startsWith("OK:") -> finishDragSession(sessionId, null)
                        result.startsWith("RELEASING:") -> {
                            dragMainHandler.removeCallbacks(dragStatePollRunnable)
                            dragMainHandler.postDelayed(dragStatePollRunnable, 140L)
                        }
                        else -> {
                            Log.e("GameSuiteDrag", "stopDrag result: $result")
                            // Query state rather than assuming an RPC error means
                            // the pointer was released. Keep the gate closed.
                            dragMainHandler.removeCallbacks(dragStatePollRunnable)
                            dragMainHandler.postDelayed(dragStatePollRunnable, 300L)
                            Toast.makeText(this, "Drag sedang memulihkan input. Tunggu sampai selesai.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            Log.e("GameSuiteDrag", "Drag control executor rejected stop request")
            dragMainHandler.removeCallbacks(dragStatePollRunnable)
            dragMainHandler.postDelayed(dragStatePollRunnable, 500L)
        }
    }

    private fun openMacroTriggerEditor() {
        if (macroEditorOpen) return
        val profileId = GameSessionManager.currentProfileId
        if (profileId == null) {
            Toast.makeText(this, "Mulai sesi game dari Library sebelum mengatur Macro", Toast.LENGTH_LONG).show()
            return
        }
        if (!macroStore.isEnabled(profileId)) {
            Toast.makeText(this, "Aktifkan Macro ON melalui Quick Toggles terlebih dahulu", Toast.LENGTH_LONG).show()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin tampil di atas aplikasi diperlukan untuk Macro Trigger", Toast.LENGTH_LONG).show()
            return
        }
        if (!ShizukuManager.hasPermission()) {
            ShizukuManager.requestPermission()
            Toast.makeText(this, "Berikan izin Shizuku ke Game Suite terlebih dahulu", Toast.LENGTH_LONG).show()
            return
        }

        try {
            macroExecutor.execute {
                val runtime = try {
                    MacroShizukuClient.runtimeInfo(this)
                } catch (error: Throwable) {
                    "ERROR: ${error.message ?: error.javaClass.simpleName}"
                }
                macroMainHandler.post {
                    if (macroEditorOpen) return@post
                    if (GameSessionManager.currentProfileId != profileId || !macroStore.isEnabled(profileId)) {
                        Toast.makeText(this, "Sesi game berubah. Buka kembali editor Macro untuk game aktif.", Toast.LENGTH_SHORT).show()
                        return@post
                    }
                    val runtimeInfo = try { JSONObject(runtime) } catch (_: Exception) { JSONObject() }
                    if (runtime.startsWith("ERROR:") || runtimeInfo.optInt("uid", -1) != 2000) {
                        val message = if (runtime.startsWith("ERROR:")) runtime
                        else "Macro memerlukan Shizuku yang berjalan sebagai ADB shell (UID 2000). Root/libsu tidak digunakan."
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                        return@post
                    }

                    macroOverlay?.dismiss()
                    macroOverlay = null
                    activeMacroProfileId = null
                    macroEditorOpen = true
                    macroEditorProfileId = profileId
                    try {
                        controlBubble.hideForMacroEdit()
                        try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
                        val editor = MacroTriggerOverlay(
                            context = this,
                            profileId = profileId,
                            store = macroStore,
                            onEditorClosed = { _ ->
                                macroEditorOpen = false
                                macroEditorProfileId = null
                                macroOverlay?.dismiss()
                                macroOverlay = null
                                controlBubble.restoreAfterMacroEdit()
                                macroMainHandler.post { refreshMacroTriggerOverlay() }
                            },
                            onTriggerEvent = { trigger, down -> dispatchMacroTrigger(profileId, trigger, down) }
                        )
                        macroOverlay = editor
                        editor.showEditor()
                    } catch (error: Throwable) {
                        macroEditorOpen = false
                        macroEditorProfileId = null
                        macroOverlay?.dismiss()
                        macroOverlay = null
                        controlBubble.restoreAfterMacroEdit()
                        Toast.makeText(this, "Macro Editor gagal dibuka: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        } catch (error: Throwable) {
            macroEditorOpen = false
            macroEditorProfileId = null
            controlBubble.restoreAfterMacroEdit()
            Toast.makeText(this, "Macro tidak dapat dijalankan: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun dispatchMacroTrigger(ownerProfileId: String, trigger: MacroTrigger, down: Boolean) {
        if (GameSessionManager.currentProfileId != ownerProfileId || !macroStore.isEnabled(ownerProfileId)) return
        try {
            macroExecutor.execute {
                if (GameSessionManager.currentProfileId != ownerProfileId || !macroStore.isEnabled(ownerProfileId)) {
                    MacroShizukuClient.stopAll(this)
                    return@execute
                }
                val error = if (down) MacroShizukuClient.triggerDown(this, trigger)
                else MacroShizukuClient.triggerUp(this, trigger)
                if (error != null) macroMainHandler.post {
                    Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { }
    }

    private fun refreshMacroTriggerOverlay() {
        if (!::controlBubble.isInitialized) return
        val profileId = GameSessionManager.currentProfileId
        if (macroEditorOpen) {
            if (macroEditorProfileId != profileId || profileId == null || !macroStore.isEnabled(profileId)) {
                macroEditorOpen = false
                macroEditorProfileId = null
                macroOverlay?.dismiss()
                macroOverlay = null
                controlBubble.restoreAfterMacroEdit()
            } else return
        }

        if (profileId == null || !macroStore.isEnabled(profileId)) {
            macroOverlay?.dismiss()
            macroOverlay = null
            activeMacroProfileId = null
            try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
            return
        }

        val triggers = macroStore.loadTriggers(profileId)
        if (triggers.isEmpty()) {
            macroOverlay?.dismiss()
            macroOverlay = null
            activeMacroProfileId = null
            try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
            return
        }

        if (macroOverlay != null && activeMacroProfileId == profileId) return
        if (macroOverlay != null) {
            macroOverlay?.dismiss()
            try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
        }
        activeMacroProfileId = profileId
        macroOverlay = MacroTriggerOverlay(
            context = this,
            profileId = profileId,
            store = macroStore,
            onEditorClosed = { },
            onTriggerEvent = { trigger, down -> dispatchMacroTrigger(profileId, trigger, down) }
        ).also { it.showActive() }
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
        macroEditorOpen = false
        macroEditorProfileId = null
        activeMacroProfileId = null
        macroOverlay?.dismiss()
        macroOverlay = null
        super.onDestroy()
        isRunning = false
        panelRecoveryNeeded = false
        if (activeInstance === this) activeInstance = null
        // Do not briefly recreate HUD overlays while the foreground service is shutting down.
        controlBubble.hide()
        dragEditorOverlay?.dismiss()
        dragEditorOverlay = null
        stopContinuousDrag()
        dragBubbleOverlay.hide()
        crosshairOverlay.hide()
        statsOverlay.hide()
        val thermalWasEnabled = ThermalFilterManager.isEnabled(this)
        val thermalReleased = if (thermalWasEnabled) {
            val restored = runCatching { ThermalFilterManager.disable(this) }.getOrElse {
                ThermalFilterManager.Result(false, true, it.message ?: "Thermal restore failed")
            }
            if (!restored.success) Log.w("GameSuiteThermalFilter", "Service shutdown could not restore matrix: ${restored.message}")
            restored.success
        } else true
        // When Thermal Filter owned the matrix, its exact original value has already
        // been restored. Do not immediately replace it with ColorFilterManager's identity.
        // If restoration failed, also leave the matrix untouched for a later retry.
        if (thermalReleased && !thermalWasEnabled) ColorFilterManager.clear(this)
        DisplayScaler.reset(this)
        networkMonitor.stop()
        gameTimer.endSession()
        KeepAwakeController.releaseAll()
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        try {
            // The two features own independent Shizuku app_process instances.
            // Queue Drag cleanup after any pending stopDrag, then shut both down.
            dragExecutor.execute {
                try { DragShizukuClient.stopAll(this) } catch (_: Throwable) { }
                try { DragShizukuClient.shutdown(this) } catch (_: Throwable) { }
                try { MacroShizukuClient.stopAll(this) } catch (_: Throwable) { }
                try { MacroShizukuClient.shutdown() } catch (_: Throwable) { }
            }
            dragExecutor.shutdown()
            macroExecutor.shutdownNow()
        } catch (_: Exception) {
            try { DragShizukuClient.stopAll(this) } catch (_: Throwable) { }
            try { DragShizukuClient.shutdown(this) } catch (_: Throwable) { }
            try { MacroShizukuClient.stopAll(this) } catch (_: Throwable) { }
            try { MacroShizukuClient.shutdown() } catch (_: Throwable) { }
            try { dragExecutor.shutdownNow() } catch (_: Exception) { }
            try { macroExecutor.shutdownNow() } catch (_: Exception) { }
        }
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
