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
            onRecoveryEligibilityChanged = { panelRecoveryNeeded = it }
        )
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        startForeground(NOTIF_ID, buildNotification())
        controlBubble.show()
        activeInstance = this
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
        if (settings.enabled && (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission())) {
            if (ShizukuManager.hasBinder()) ShizukuManager.requestPermission()
            Toast.makeText(this, "Izin Shizuku belum siap. Aktifkan Sensitivity setelah Gate menunjukkan READY.", Toast.LENGTH_LONG).show()
            return
        }

        // Persist settings locally when the engine is already OFF. There is no reason to
        // create a remote process merely to save sliders while the user has not enabled it.
        if (!settings.enabled && !previous.enabled) {
            SensitivitySettingsStore.save(this, settings.copy(enabled = false))
            controlBubble.refreshAll()
            Toast.makeText(this, "Pengaturan Sensitivity tersimpan", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            sensitivityExecutor.execute {
                val error = try {
                    SensitivityShizukuClient.apply(this, settings)
                } catch (failure: Throwable) {
                    failure.message ?: failure.javaClass.simpleName
                }
                if (error == null) {
                    SensitivitySettingsStore.save(this, settings)
                } else {
                    // Never leave the Quick Toggle showing ON if the native engine did not
                    // actually reach RUNNING. Keep the user's scale/area edits but fail OFF.
                    SensitivitySettingsStore.save(this, settings.copy(enabled = false))
                    android.util.Log.e("GameSuite/Sensitivity", "Activation failed: $error")
                }
                macroMainHandler.post {
                    controlBubble.refreshAll()
                    if (error == null) {
                        Toast.makeText(
                            this,
                            if (settings.enabled) "Sensitivity ON · engine siap" else "Sensitivity OFF",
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
            android.util.Log.e("GameSuite/Sensitivity", "Could not queue engine operation", failure)
            Toast.makeText(this, "Sensitivity gagal dijalankan. Coba buka ulang Floating Panel.", Toast.LENGTH_LONG).show()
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
            sensitivityExecutor.execute { try { SensitivityShizukuClient.shutdown() } catch (_: Throwable) { } }
            sensitivityExecutor.shutdown()
        } catch (_: Exception) { try { SensitivityShizukuClient.shutdown() } catch (_: Throwable) { }; try { sensitivityExecutor.shutdownNow() } catch (_: Exception) { } }
        try {
            macroExecutor.execute {
                try { MacroShizukuClient.stopAll(this) } catch (_: Throwable) { }
                try { MacroShizukuClient.shutdown() } catch (_: Throwable) { }
            }
            macroExecutor.shutdown()
        } catch (_: Exception) {
            try { MacroShizukuClient.stopAll(this) } catch (_: Throwable) { }
            try { MacroShizukuClient.shutdown() } catch (_: Throwable) { }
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
