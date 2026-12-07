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
import android.view.WindowManager
import android.widget.Toast
import org.json.JSONObject
import java.util.concurrent.Executors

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
        const val ACTION_DRAG_REFRESH = "com.gamespace.app.DRAG_REFRESH"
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
    private val sensitivityExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "GameSuite-SensitivityControl").apply { isDaemon = true } }
    private val macroMainHandler = Handler(Looper.getMainLooper())
    private var macroOverlay: MacroTriggerOverlay? = null
    private var dragZoneOverlay: DragZoneOverlay? = null
    private var dragEditorOverlay: DragEditOverlay? = null
    @Volatile private var dragEditorOpen = false
    private var dragEditorProfileId: String? = null
    private var dragEditorOriginalSettings: DragSettings? = null
    @Volatile private var macroEditorOpen = false
    @Volatile private var macroEditorProfileId: String? = null
    @Volatile private var activeMacroProfileId: String? = null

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
            onEditMacroTriggers = { openMacroTriggerEditor() },
            isSensitivityOn = { SensitivitySettingsStore.load(this).enabled },
            onToggleSensitivity = { toggleSensitivityFromBubble() },
            onSensitivityChanged = { applySensitivitySettings(it) },
            isDragOn = { DragSettingsStore.load(this, GameSessionManager.currentProfileId).enabled },
            onToggleDrag = { toggleDragFromBubble() },
            onDragSettingsChanged = { applyDragSettings(it) },
            onEditDrag = { openDragEditor() },
            onRecoveryEligibilityChanged = { panelRecoveryNeeded = it }
        )
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        startForeground(NOTIF_ID, buildNotification())
        controlBubble.show()
        activeInstance = this
        dragZoneOverlay = DragZoneOverlay(this)
        macroMainHandler.post {
            refreshMacroTriggerOverlay()
            refreshDragForCurrentProfile()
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
            ACTION_DRAG_REFRESH -> refreshDragForCurrentProfile()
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
        refreshDragForCurrentProfile()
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

    private fun toggleSensitivityFromBubble() {
        val current = SensitivitySettingsStore.load(this)
        val next = current.copy(enabled = !current.enabled)
        if (next.enabled && (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission())) {
            if (ShizukuManager.hasBinder()) ShizukuManager.requestPermission()
            Toast.makeText(this, "Berikan izin Shizuku di Gate, lalu aktifkan Sensitivity lagi", Toast.LENGTH_LONG).show()
            return
        }
        applySensitivitySettings(next)
    }

    private fun applySensitivitySettings(settings: SensitivitySettings) {
        val previous = SensitivitySettingsStore.load(this)
        val profileId = GameSessionManager.currentProfileId
        val dragEnabled = DragSettingsStore.load(this, profileId).enabled
        val engineRequired = settings.enabled || dragEnabled
        if (engineRequired && (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission() || !ShizukuManager.areRuntimeProcessesReady())) {
            if (ShizukuManager.hasBinder() && !ShizukuManager.hasPermission()) ShizukuManager.requestPermission()
            Toast.makeText(this, "Gate Shizuku belum READY. Sensitivity/Drag belum dijalankan.", Toast.LENGTH_LONG).show()
            return
        }

        if (!engineRequired && !previous.enabled) {
            SensitivitySettingsStore.save(this, settings.copy(enabled = false))
            controlBubble.refreshAll()
            Toast.makeText(this, "Pengaturan Sensitivity tersimpan", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            sensitivityExecutor.execute {
                val error = try {
                    SensitivityShizukuClient.apply(this, settings, engineRequired)
                } catch (failure: Throwable) {
                    failure.message ?: failure.javaClass.simpleName
                }
                if (error == null) {
                    SensitivitySettingsStore.save(this, settings)
                } else {
                    // Preserve the user's scale/area edits, but never leave its toggle ON after failure.
                    SensitivitySettingsStore.save(this, settings.copy(enabled = false))
                    Log.e("GameSuite/Sensitivity", "Shared touch engine activation failed: $error")
                }
                macroMainHandler.post {
                    controlBubble.refreshAll()
                    if (error == null) {
                        Toast.makeText(
                            this,
                            when {
                                settings.enabled -> "Sensitivity ON · touch engine siap"
                                dragEnabled -> "Sensitivity OFF · Drag tetap aktif"
                                else -> "Sensitivity OFF"
                            },
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        Toast.makeText(this, sensitivityErrorSummary(error), Toast.LENGTH_LONG).show()
                    }
                }
            }
        } catch (failure: Exception) {
            SensitivitySettingsStore.save(this, settings.copy(enabled = false))
            controlBubble.refreshAll()
            Log.e("GameSuite/Sensitivity", "Could not queue shared touch engine operation", failure)
            Toast.makeText(this, "Sensitivity gagal dijalankan. Coba buka ulang Floating Panel.", Toast.LENGTH_LONG).show()
        }
    }

    /** Start Drag Edit only after the Gate-prewarmed Shizuku NewProcess Reflection hosts are READY. */
    private fun openDragEditor() {
        if (dragEditorOpen) return
        val profileId = GameSessionManager.currentProfileId
        if (profileId.isNullOrBlank()) {
            Toast.makeText(this, "Mulai sesi game dari Library sebelum mengatur Drag.", Toast.LENGTH_LONG).show()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin overlay diperlukan untuk Drag Editor.", Toast.LENGTH_LONG).show()
            return
        }
        if (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission() || !ShizukuManager.areRuntimeProcessesReady()) {
            Toast.makeText(this, "Gate belum READY. Koneksi Shizuku dan NewProcess Reflection harus disiapkan di Gate awal.", Toast.LENGTH_LONG).show()
            return
        }

        val original = DragSettingsStore.load(this, profileId)
        dragEditorOpen = true
        dragEditorProfileId = profileId
        dragEditorOriginalSettings = original
        controlBubble.hideForDragEdit()
        dragZoneOverlay?.hide()

        try {
            sensitivityExecutor.execute {
                val dragError = try {
                    DragShizukuClient.apply(this, original.copy(enabled = false))
                } catch (failure: Throwable) {
                    failure.message ?: failure.javaClass.simpleName
                }
                val sensitivity = SensitivitySettingsStore.load(this)
                val pauseError = if (dragError == null) {
                    try { SensitivityShizukuClient.apply(this, sensitivity, sensitivity.enabled) }
                    catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                } else dragError
                // If the shared engine could not be paused/kept alive, roll Drag config back
                // before restoring the visible indicator and Floating Panel. An RPC timeout
                // can happen after its remote file write, so always attempt the rollback.
                val rollbackError = if (pauseError != null) {
                    val dragRestore = try { DragShizukuClient.apply(this, original) }
                        catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                    val engineRestore = try {
                        SensitivityShizukuClient.apply(this, sensitivity, original.enabled || sensitivity.enabled)
                    } catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                    listOfNotNull(dragRestore, engineRestore).joinToString(" · ").ifBlank { null }
                } else null
                if (rollbackError != null) {
                    DragSettingsStore.save(this, profileId, original.copy(enabled = false))
                    try { DragShizukuClient.disable(this) } catch (_: Throwable) { }
                }
                macroMainHandler.post {
                    if (!dragEditorOpen || dragEditorProfileId != profileId) return@post
                    if (pauseError != null) {
                        dragEditorOpen = false
                        dragEditorProfileId = null
                        dragEditorOriginalSettings = null
                        val restoredSettings = DragSettingsStore.load(this, profileId)
                        if (restoredSettings.enabled && rollbackError == null) dragZoneOverlay?.show(restoredSettings)
                        else dragZoneOverlay?.hide()
                        controlBubble.restoreAfterDragEdit()
                        val detail = if (rollbackError == null) pauseError else "$pauseError · pemulihan gagal: $rollbackError"
                        Toast.makeText(this, "Drag Editor gagal dibuka: ${detail.replace('\n', ' ').take(130)}", Toast.LENGTH_LONG).show()
                        return@post
                    }
                    showDragEditor(profileId, original)
                }
            }
        } catch (failure: Throwable) {
            dragEditorOpen = false
            dragEditorProfileId = null
            dragEditorOriginalSettings = null
            controlBubble.restoreAfterDragEdit()
            if (original.enabled) dragZoneOverlay?.show(original)
            Toast.makeText(this, "Drag Editor tidak dapat dijalankan: ${failure.message ?: failure.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showDragEditor(profileId: String, original: DragSettings) {
        if (!dragEditorOpen || GameSessionManager.currentProfileId != profileId) {
            finishDragEditor(profileId, original, null)
            return
        }
        try {
            val editor = DragEditOverlay(
                context = this,
                initial = original,
                onSave = { updated -> finishDragEditor(profileId, original, updated) },
                onCancel = { finishDragEditor(profileId, original, null) }
            )
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT
            ).apply {
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                title = "Game Suite Drag Edit"
            }
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(editor, params)
            dragEditorOverlay = editor
        } catch (failure: Throwable) {
            Log.e("GameSuite/Drag", "Drag Editor window failed", failure)
            finishDragEditor(profileId, original, null)
            Toast.makeText(this, "Drag Editor gagal ditampilkan: ${failure.message ?: failure.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    /** Save draft or restore original configuration, then re-enable the shared engine as required. */
    private fun finishDragEditor(profileId: String, original: DragSettings, edited: DragSettings?) {
        if (!dragEditorOpen || dragEditorProfileId != profileId) return
        dragEditorOpen = false
        try {
            dragEditorOverlay?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        } catch (_: Throwable) { }
        dragEditorOverlay = null
        dragEditorProfileId = null
        dragEditorOriginalSettings = null

        val saving = edited != null && GameSessionManager.currentProfileId == profileId
        val target = (if (saving) edited else original)!!.copy(enabled = original.enabled).normalized()
        try {
            sensitivityExecutor.execute {
                var error: String? = null
                if (saving && !DragSettingsStore.save(this, profileId, target)) {
                    error = "Pengaturan Drag gagal disimpan ke profil."
                }
                if (error == null) {
                    error = try { DragShizukuClient.apply(this, target) }
                    catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                }
                val sensitivity = SensitivitySettingsStore.load(this)
                if (error == null) {
                    error = try {
                        SensitivityShizukuClient.apply(this, sensitivity, target.enabled || sensitivity.enabled)
                    } catch (failure: Throwable) {
                        failure.message ?: failure.javaClass.simpleName
                    }
                }
                var runtimeRestored = true
                if (error != null) {
                    // CANCEL must also recover the paused runtime. SAVE additionally rolls
                    // the profile preferences back if any native/RPC step fails.
                    if (saving) DragSettingsStore.save(this, profileId, original)
                    val dragRestore = try { DragShizukuClient.apply(this, original) }
                        catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                    val engineRestore = try {
                        SensitivityShizukuClient.apply(this, sensitivity, original.enabled || sensitivity.enabled)
                    } catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                    runtimeRestored = dragRestore == null && engineRestore == null
                    if (!runtimeRestored) {
                        DragSettingsStore.save(this, profileId, original.copy(enabled = false))
                        try { DragShizukuClient.disable(this) } catch (_: Throwable) { }
                    }
                }
                val finalError = error
                macroMainHandler.post {
                    if (finalError == null || runtimeRestored) {
                        val visibleSettings = if (finalError == null) target else DragSettingsStore.load(this, profileId)
                        if (visibleSettings.enabled) dragZoneOverlay?.show(visibleSettings) else dragZoneOverlay?.hide()
                    } else {
                        dragZoneOverlay?.hide()
                        Log.e("GameSuite/Drag", "Drag editor apply and runtime rollback failed: $finalError")
                    }
                    controlBubble.restoreAfterDragEdit()
                    controlBubble.refreshAll()
                    val message = when {
                        finalError != null && !runtimeRestored -> "Drag gagal dan pemulihan runtime tidak berhasil. Drag dimatikan: ${finalError.replace('\n', ' ').take(85)}"
                        finalError != null -> "Drag gagal diterapkan; konfigurasi sebelumnya dipulihkan: ${finalError.replace('\n', ' ').take(75)}"
                        saving -> "Drag tersimpan · ${target.strength} strength"
                        else -> "Perubahan Drag dibatalkan"
                    }
                    Toast.makeText(this, message, if (finalError == null) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                }
            }
        } catch (failure: Throwable) {
            if (saving) DragSettingsStore.save(this, profileId, original)
            controlBubble.restoreAfterDragEdit()
            if (original.enabled) dragZoneOverlay?.show(original) else dragZoneOverlay?.hide()
            Toast.makeText(this, "Pemulihan Drag gagal: ${failure.message ?: failure.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleDragFromBubble() {
        val profileId = GameSessionManager.currentProfileId
        if (profileId.isNullOrBlank()) {
            Toast.makeText(this, "Mulai sesi game dari Library sebelum mengaktifkan Drag.", Toast.LENGTH_LONG).show()
            return
        }
        val current = DragSettingsStore.load(this, profileId)
        val next = current.copy(enabled = !current.enabled)
        if (next.enabled && (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission() || !ShizukuManager.areRuntimeProcessesReady())) {
            Toast.makeText(this, "Drag belum siap. Selesaikan Gate Shizuku + NewProcess Reflection sebelum masuk Library.", Toast.LENGTH_LONG).show()
            return
        }
        applyDragSettings(next)
    }

    private fun applyDragSettings(settings: DragSettings) {
        val profileId = GameSessionManager.currentProfileId
        if (profileId.isNullOrBlank()) {
            Toast.makeText(this, "Drag membutuhkan profil game aktif.", Toast.LENGTH_LONG).show()
            return
        }
        val normalized = settings.normalized()
        val sensitivity = SensitivitySettingsStore.load(this)
        val engineRequired = normalized.enabled || sensitivity.enabled
        if (engineRequired && (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission() || !ShizukuManager.areRuntimeProcessesReady())) {
            Toast.makeText(this, "Drag belum siap. Selesaikan Gate Shizuku + NewProcess Reflection terlebih dahulu.", Toast.LENGTH_LONG).show()
            return
        }
        if (!DragSettingsStore.save(this, profileId, normalized)) {
            Toast.makeText(this, "Pengaturan Drag gagal disimpan.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            sensitivityExecutor.execute {
                val dragError = try { DragShizukuClient.apply(this, normalized) }
                catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                val engineError = if (dragError == null) {
                    try { SensitivityShizukuClient.apply(this, sensitivity, engineRequired) }
                    catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                } else dragError
                if (engineError != null && normalized.enabled) {
                    DragSettingsStore.save(this, profileId, normalized.copy(enabled = false))
                    try { DragShizukuClient.disable(this) } catch (_: Throwable) { }
                    try { SensitivityShizukuClient.apply(this, sensitivity, sensitivity.enabled) } catch (_: Throwable) { }
                }
                macroMainHandler.post {
                    if (engineError == null) {
                        if (normalized.enabled) dragZoneOverlay?.show(normalized) else dragZoneOverlay?.hide()
                        Toast.makeText(
                            this,
                            when {
                                normalized.enabled -> "Drag ON · strength ${normalized.strength}"
                                sensitivity.enabled -> "Drag OFF · Sensitivity tetap berjalan"
                                else -> "Drag OFF"
                            },
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        dragZoneOverlay?.hide()
                        Log.e("GameSuite/Drag", "Drag apply failed: $engineError")
                        Toast.makeText(this, "Drag gagal: ${engineError.replace('\n', ' ').take(90)}", Toast.LENGTH_LONG).show()
                    }
                    controlBubble.refreshAll()
                }
            }
        } catch (failure: Exception) {
            DragSettingsStore.save(this, profileId, normalized.copy(enabled = false))
            dragZoneOverlay?.hide()
            Log.e("GameSuite/Drag", "Could not queue Drag operation", failure)
            Toast.makeText(this, "Drag gagal dijalankan. Buka ulang Floating Panel.", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshDragForCurrentProfile() {
        val profileId = GameSessionManager.currentProfileId
        val settings = DragSettingsStore.load(this, profileId)
        // Hide the prior profile's circle immediately; the new profile is shown only after
        // both its Drag config and shared touch-engine config have been accepted.
        dragZoneOverlay?.hide()
        try {
            sensitivityExecutor.execute {
                val dragError = try { DragShizukuClient.apply(this, settings) }
                catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                val sensitivity = SensitivitySettingsStore.load(this)
                val engineError = if (dragError == null) {
                    try { SensitivityShizukuClient.apply(this, sensitivity, sensitivity.enabled || settings.enabled) }
                    catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                } else dragError
                macroMainHandler.post {
                    if (engineError == null && settings.enabled && GameSessionManager.currentProfileId == profileId) {
                        dragZoneOverlay?.show(settings)
                    } else if (engineError != null) {
                        dragZoneOverlay?.hide()
                        Log.e("GameSuite/Drag", "Profile Drag restore failed: $engineError")
                    }
                    controlBubble.refreshAll()
                }
            }
        } catch (failure: Exception) {
            dragZoneOverlay?.hide()
            Log.e("GameSuite/Drag", "Could not queue Drag profile refresh", failure)
        }
    }

    private fun sensitivityErrorSummary(detail: String): String {
        val lower = detail.lowercase()
        return when {
            "touchscreen direct" in lower -> "Sensitivity gagal: touchscreen kompatibel tidak ditemukan."
            "uinput" in lower -> "Sensitivity gagal: akses perangkat input virtual ditolak."
            "ev iocgrab" in lower || "eviocgrab" in lower -> "Sensitivity gagal: akses touchscreen ditolak sistem."
            "shizuku" in lower || "app_process" in lower -> "Sensitivity gagal: proses Shizuku tidak berjalan."
            "library" in lower || "native" in lower || "jni" in lower -> "Sensitivity gagal: mesin native tidak dapat dimuat."
            else -> "Sensitivity gagal: ${detail.replace('\n', ' ').take(72)}"
        }
    }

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
        crosshairOverlay.hide()
        statsOverlay.hide()
        dragZoneOverlay?.hide()
        dragZoneOverlay = null
        try {
            dragEditorOverlay?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        } catch (_: Throwable) { }
        dragEditorOverlay = null
        dragEditorOpen = false
        dragEditorProfileId = null
        dragEditorOriginalSettings = null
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
        // Keep all three app_process RPC hosts alive and prewarmed for the next game session.
        // Stop active touch work only; ShizukuManager invalidates the persistent handles on
        // Binder/permission loss. This preserves the Gate -> Library startup contract.
        try {
            sensitivityExecutor.execute {
                try { DragShizukuClient.disable(this) } catch (_: Throwable) { }
                try { SensitivityShizukuClient.stop(this) } catch (_: Throwable) { }
            }
            sensitivityExecutor.shutdown()
        } catch (_: Exception) {
            try { DragShizukuClient.disable(this) } catch (_: Throwable) { }
            try { SensitivityShizukuClient.stop(this) } catch (_: Throwable) { }
            try { sensitivityExecutor.shutdownNow() } catch (_: Exception) { }
        }
        try {
            macroExecutor.execute { try { MacroShizukuClient.stopAll(this) } catch (_: Throwable) { } }
            macroExecutor.shutdown()
        } catch (_: Exception) {
            try { MacroShizukuClient.stopAll(this) } catch (_: Throwable) { }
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
