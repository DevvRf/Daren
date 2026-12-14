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
        private const val PREMIUM_ACCESS_CHECK_INTERVAL_MS = 5_000L

        const val ACTION_SET_CROSSHAIR = "com.gamespace.app.SET_CROSSHAIR"
        const val ACTION_CLEAR_CROSSHAIR = "com.gamespace.app.CLEAR_CROSSHAIR"
        const val ACTION_SET_STATS_VISIBLE = "com.gamespace.app.SET_STATS_VISIBLE"
        const val ACTION_SET_MONITOR_METRICS = "com.gamespace.app.SET_MONITOR_METRICS"
        const val ACTION_SET_COLOR_PRESET = "com.gamespace.app.SET_COLOR_PRESET"
        const val ACTION_MACRO_EDIT_TRIGGERS = "com.gamespace.app.MACRO_EDIT_TRIGGERS"
        const val ACTION_MACRO_REFRESH_TRIGGERS = "com.gamespace.app.MACRO_REFRESH_TRIGGERS"
        const val ACTION_NEXUS_REFRESH = "com.gamespace.app.NEXUS_REFRESH"
        const val ACTION_SENSITIVITY_REFRESH = "com.gamespace.app.SENSITIVITY_REFRESH"
        const val ACTION_RECOVERY_RESTORE = "com.gamespace.app.RECOVERY_RESTORE"
        const val ACTION_START_GAME_PANEL = "com.gamespace.app.START_GAME_PANEL"
        const val ACTION_RESTORE_MINECRAFT_PANEL = "com.gamespace.app.RESTORE_MINECRAFT_PANEL"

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

        /** Temporarily hides the in-game HUD while the opt-in reward screen is foregrounded. */
        fun hidePanelForPremiumGate() {
            val service = activeInstance ?: return
            val action = {
                if (service::controlBubble.isInitialized) service.controlBubble.hideForPremiumGate()
            }
            if (Looper.myLooper() == Looper.getMainLooper()) action()
            else service.macroMainHandler.post(action)
        }

        /** Restores the HUD to its previous expanded/collapsed state after the reward screen closes. */
        fun restorePanelAfterPremiumGate() {
            val service = activeInstance ?: return
            val action = {
                if (service::controlBubble.isInitialized) service.controlBubble.restoreAfterPremiumGate()
            }
            if (Looper.myLooper() == Looper.getMainLooper()) action()
            else service.macroMainHandler.post(action)
        }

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
    private lateinit var reactorCoreOverlay: ReactorCoreOverlay
    private lateinit var stopwatchOverlay: StopwatchOverlay
    private val displayConfigurationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (::reactorCoreOverlay.isInitialized) reactorCoreOverlay.onDisplayConfigurationChanged()
            if (GameSessionManager.currentProfileId != null) {
                applyTouchRuntime("orientasi", showSuccess = false)
            }
        }
    }
    private val networkMonitor = NetworkMonitor()
    private val gameTimer = GameTimerManager()
    private val stopwatch = StopwatchManager()
    private lateinit var notesStore: NotesStore

    private var lastCrosshairStyle: CrosshairStyle? = null
    private var crosshairOn = false
    private var statsOn = false
    @Volatile private var statsRequested = false
    @Volatile private var panelMonitoringActive = false
    private var batteryReceiverRegistered = false
    private var crosshairEditing = false
    private var crosshairEditOriginalStyle: CrosshairStyle? = null
    private var crosshairEditWasOn = false
    private val profileStore by lazy { GameProfileStore(this) }
    private val macroStore by lazy { MacroStore(this) }
    private val macroExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "GameSuite-MacroControl").apply { isDaemon = true } }
    private val nexusStore by lazy { NexusStore(this) }
    private val nexusExecutor = Executors.newCachedThreadPool { task -> Thread(task, "GameSuite-NexusControl").apply { isDaemon = true } }
    private val sensitivityExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "GameSuite-TouchControl").apply { isDaemon = true } }
    @Volatile private var touchRuntimeActive = false
    private val macroMainHandler = Handler(Looper.getMainLooper())
    private val premiumAccessWatchdog = object : Runnable {
        override fun run() {
            if (!isRunning) return
            enforcePremiumAccessExpirations()
            macroMainHandler.postDelayed(this, PREMIUM_ACCESS_CHECK_INTERVAL_MS)
        }
    }
    private val shizukuStatusListener: (ShizukuManager.ConnectionStatus) -> Unit = { status ->
        macroMainHandler.post {
            if (!isRunning) return@post
            if (status.state == ShizukuManager.ConnectionState.READY && ShizukuFeatureGate.isReady()) {
                refreshMacroTriggerOverlay()
                refreshNexusOverlay()
                refreshTouchRuntime()
            } else {
                refreshMacroTriggerOverlay()
                refreshNexusOverlay()
                touchRuntimeActive = false
                if (::controlBubble.isInitialized) controlBubble.refreshAll()
            }
        }
    }
    private var macroOverlay: MacroTriggerOverlay? = null
    private var nexusOverlay: NexusOverlay? = null
    @Volatile private var nexusEditorOpen = false
    @Volatile private var nexusEditorPackage: String? = null
    @Volatile private var activeNexusPackage: String? = null
    @Volatile private var activeNexusTemplateId: String? = null
    @Volatile private var macroEditorOpen = false
    @Volatile private var macroEditorProfileId: String? = null
    @Volatile private var activeMacroProfileId: String? = null
    @Volatile private var macroRelayStartingForProfile: String? = null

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
        reactorCoreOverlay = ReactorCoreOverlay(this) {
            if (::controlBubble.isInitialized) controlBubble.openPanel()
        }
        stopwatchOverlay = StopwatchOverlay(
            context = this,
            stopwatch = stopwatch,
            currentGame = { currentGameProfileForHud() },
            onVisibilityChanged = { if (::controlBubble.isInitialized) controlBubble.refreshAll() }
        )
        // Telemetry is started only after the player expands the Floating Panel.
        gameTimer.startSession()
        controlBubble = FloatingControlBubble(
            context = this,
            isCrosshairOn = { crosshairOn },
            isStatsOn = { statsRequested },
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
            onEditNexus = { templateId -> openNexusEditor(templateId) },
            isSensitivityOn = {
                RewardedUnlockManager.isUnlocked(this, PremiumFeature.SENSITIVITY) &&
                    SensitivitySettingsStore.load(this).enabled && ShizukuFeatureGate.isReady()
            },
            onToggleSensitivity = { toggleSensitivityFromBubble() },
            onSensitivityChanged = { applySensitivitySettings(it) },
            onRecoveryEligibilityChanged = { panelRecoveryNeeded = it },
            onPanelMonitoringChanged = { active -> setPanelMonitoringState(active) },
            isReactorCoreOn = { reactorCoreOverlay.isShowing() },
            onToggleReactorCore = { toggleReactorCoreFromBubble() },
            isStopwatchOverlayOn = { stopwatchOverlay.isShowing() },
            onToggleStopwatchOverlay = { toggleStopwatchOverlayFromBubble() }
        )
        val displayFilter = IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(displayConfigurationReceiver, displayFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(displayConfigurationReceiver, displayFilter)
        }
        startForeground(NOTIF_ID, buildNotification())
        controlBubble.show()
        activeInstance = this
        ShizukuManager.addStatusListener(shizukuStatusListener)
        macroMainHandler.post {
            refreshMacroTriggerOverlay()
            refreshTouchRuntime()
            refreshNexusOverlay()
            removePremiumWatchdog()
            macroMainHandler.postDelayed(premiumAccessWatchdog, PREMIUM_ACCESS_CHECK_INTERVAL_MS)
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
                if (visible && !statsOverlay.metrics.hasAnyEnabled) {
                    statsRequested = false
                    statsOn = false
                    statsOverlay.hide()
                    android.widget.Toast.makeText(
                        this,
                        "Pilih indikator di Advanced Tools > Monitor Settings terlebih dahulu",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    statsRequested = visible
                    if (visible) {
                        statsOn = statsOverlay.show()
                        if (!statsOn) {
                            statsRequested = false
                            Toast.makeText(this, "Monitor HUD tidak bisa ditampilkan. Periksa izin overlay.", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        statsOverlay.hide()
                        statsOn = false
                    }
                }
            }
            ACTION_SET_MONITOR_METRICS -> {
                intent.getStringExtra(EXTRA_METRICS_JSON)?.let(::parseMonitorMetrics)?.let(::updateMonitorMetrics)
            }
            ACTION_SET_COLOR_PRESET -> {
                val preset = intent.getStringExtra(EXTRA_PRESET_NAME) ?: "off"
                ColorFilterManager.apply(this, preset)
            }
            ACTION_MACRO_EDIT_TRIGGERS -> openMacroTriggerEditor()
            ACTION_MACRO_REFRESH_TRIGGERS -> refreshMacroTriggerOverlay()
            ACTION_NEXUS_REFRESH -> refreshNexusOverlay()
            ACTION_SENSITIVITY_REFRESH -> refreshTouchRuntime()
            ACTION_RECOVERY_RESTORE -> restoreActiveProfileAfterRecovery()
            ACTION_START_GAME_PANEL -> controlBubble.refreshAll()
            ACTION_RESTORE_MINECRAFT_PANEL -> controlBubble.restoreAfterMinecraftFeature()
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
        refreshTouchRuntime()
        runCatching { ColorFilterManager.apply(this, profile.colorPreset) }
            .onFailure { android.util.Log.w("GameSuiteOverlayRecovery", "Could not restore color preset", it) }
        controlBubble.refreshAll()
        android.util.Log.i("GameSuiteOverlayRecovery", "Restored overlay profile visuals for ${profile.id}")
    }

    private fun openMacroTriggerEditor() {
        if (!ShizukuFeatureGate.requireReady(this, "Macro Trigger")) return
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
            Toast.makeText(this, "Berikan izin Shizuku ke CUBEREACTOR terlebih dahulu", Toast.LENGTH_LONG).show()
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
                    queueNativeMacroStopAll(stopEngineWhenIdle = false)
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

    /**
     * Open the standalone Nexus template editor. Editing does not require the Nexus
     * runtime toggle to be ON; only the overlay permission is needed for positioning.
     */
    private fun openNexusEditor(templateId: String?) {
        if (!PremiumFeatureAccess.requireUnlocked(this, PremiumFeature.NEXUS)) return
        if (!ShizukuFeatureGate.requireReady(this, "Nexus")) return
        if (nexusEditorOpen) return
        val profileId = GameSessionManager.currentProfileId
        val profile = profileId?.let { id -> profileStore.loadAll().firstOrNull { it.id == id } }
        val gamePackage = profile?.packageName
        if (gamePackage.isNullOrBlank()) {
            Toast.makeText(this, "Mulai sesi game dari Library sebelum mengatur Nexus.", Toast.LENGTH_LONG).show()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin tampil di atas aplikasi diperlukan untuk mengatur bubble Nexus.", Toast.LENGTH_LONG).show()
            return
        }

        val existing = templateId?.let { nexusStore.findTemplate(it) }
        if (templateId != null && existing == null) {
            Toast.makeText(this, "Template Nexus tidak ditemukan.", Toast.LENGTH_SHORT).show()
            return
        }
        val initial = existing ?: NexusTemplate(
            name = "Nexus · ${profile.displayName}",
            triggerPackage = gamePackage,
            triggerAppName = profile.displayName,
            targetPackage = gamePackage,
            targetAppName = profile.displayName
        )

        nexusOverlay?.dismiss()
        nexusOverlay = null
        try { nexusExecutor.execute { NexusShizukuClient.stop() } } catch (_: Exception) { }
        activeNexusPackage = null
        activeNexusTemplateId = null
        nexusEditorOpen = true
        nexusEditorPackage = gamePackage
        controlBubble.hideForNexusEdit()
        try {
            val editor = NexusOverlay(
                context = this,
                store = nexusStore,
                gamePackage = gamePackage,
                initialTemplate = initial,
                onEditorClosed = { _ ->
                    nexusEditorOpen = false
                    nexusEditorPackage = null
                    nexusOverlay?.dismiss()
                    nexusOverlay = null
                    controlBubble.restoreAfterNexusEdit()
                    macroMainHandler.post { refreshNexusOverlay() }
                }
            )
            nexusOverlay = editor
            editor.showEditor()
        } catch (error: Throwable) {
            nexusEditorOpen = false
            nexusEditorPackage = null
            nexusOverlay?.dismiss()
            nexusOverlay = null
            controlBubble.restoreAfterNexusEdit()
            Toast.makeText(this, "Nexus Editor gagal dibuka: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshNexusOverlay() {
        if (!::controlBubble.isInitialized) return
        if (BuildConfig.IS_PUBLIC_EDITION && !RewardedUnlockManager.isUnlocked(this, PremiumFeature.NEXUS)) {
            val profileId = GameSessionManager.currentProfileId
            val packageName = profileId?.let { id ->
                profileStore.loadAll().firstOrNull { it.id == id }?.packageName
            }
            if (!packageName.isNullOrBlank() && nexusStore.isEnabled(packageName)) {
                nexusStore.setEnabled(packageName, false)
            }
            if (nexusEditorOpen) {
                nexusEditorOpen = false
                nexusEditorPackage = null
                controlBubble.restoreAfterNexusEdit()
            }
            nexusOverlay?.dismiss()
            nexusOverlay = null
            activeNexusPackage = null
            activeNexusTemplateId = null
            try { nexusExecutor.execute { NexusShizukuClient.stop() } } catch (_: Exception) { }
            controlBubble.refreshAll()
            return
        }
        if (!ShizukuFeatureGate.isReady()) {
            if (nexusEditorOpen) {
                nexusEditorOpen = false
                nexusEditorPackage = null
                controlBubble.restoreAfterNexusEdit()
            }
            nexusOverlay?.dismiss()
            nexusOverlay = null
            activeNexusPackage = null
            activeNexusTemplateId = null
            try { nexusExecutor.execute { NexusShizukuClient.stop() } } catch (_: Exception) { }
            return
        }
        val profileId = GameSessionManager.currentProfileId
        val profile = profileId?.let { id -> profileStore.loadAll().firstOrNull { it.id == id } }
        val gamePackage = profile?.packageName

        if (nexusEditorOpen) {
            if (profileId == null || gamePackage == null || gamePackage != nexusEditorPackage) {
                nexusEditorOpen = false
                nexusEditorPackage = null
                nexusOverlay?.dismiss()
                nexusOverlay = null
                controlBubble.restoreAfterNexusEdit()
            } else return
        }

        if (gamePackage.isNullOrBlank() || !nexusStore.isEnabled(gamePackage)) {
            nexusOverlay?.dismiss()
            nexusOverlay = null
            activeNexusPackage = null
            activeNexusTemplateId = null
            try { nexusExecutor.execute { NexusShizukuClient.stop() } } catch (_: Exception) { }
            return
        }

        val template = nexusStore.activeTemplate(gamePackage)
        if (template == null || template.targets.isEmpty()) {
            nexusOverlay?.dismiss()
            nexusOverlay = null
            activeNexusPackage = null
            activeNexusTemplateId = null
            try { nexusExecutor.execute { NexusShizukuClient.stop() } } catch (_: Exception) { }
            return
        }

        if (nexusOverlay != null && activeNexusPackage == gamePackage && activeNexusTemplateId == template.id) return
        nexusOverlay?.dismiss()
        activeNexusPackage = gamePackage
        activeNexusTemplateId = template.id
        nexusOverlay = NexusOverlay(
            context = this,
            store = nexusStore,
            gamePackage = gamePackage,
            initialTemplate = template,
            onSequenceRequested = { selected, complete ->
                dispatchNexusSequence(gamePackage, selected, complete)
            }
        ).also { it.showActive() }

        // Warm the independent Nexus app_process while the game is already open.
        // The first user press should only send a sequence, not pay process startup cost.
        try {
            nexusExecutor.execute {
                val warmError = runCatching { NexusShizukuClient.ping(this) }
                    .getOrElse { it.message ?: it.javaClass.simpleName }
                if (warmError != null) Log.w("GameSuite/Nexus", "Nexus prewarm unavailable: $warmError")
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { }
    }

    private fun dispatchNexusSequence(
        ownerPackage: String,
        template: NexusTemplate,
        complete: (String?) -> Unit
    ) {
        if (!ShizukuFeatureGate.isReady()) {
            try { nexusExecutor.execute { NexusShizukuClient.stop() } } catch (_: Exception) { }
            complete("Shizuku belum READY. Nexus dihentikan sementara.")
            ShizukuFeatureGate.requireReady(this, "Nexus")
            return
        }
        if (GameSessionManager.currentProfileId == null ||
            activeNexusPackage != ownerPackage ||
            !nexusStore.isEnabled(ownerPackage)) {
            complete("Nexus sedang OFF atau sesi game sudah berubah.")
            return
        }
        try {
            nexusExecutor.execute {
                var automationClaimed = false
                val error = try {
                    if (GameSessionManager.currentProfileId == null ||
                        activeNexusPackage != ownerPackage ||
                        !nexusStore.isEnabled(ownerPackage)) {
                        "Nexus dinonaktifkan sebelum sequence dimulai."
                    } else {
                        val foreground = ForegroundAppDetector.detect(this).packageName
                            ?: PrivilegedExec.foregroundPackage()
                        if (foreground != template.triggerPackage) {
                            "Buka Trigger Software (${template.triggerAppName}) terlebih dahulu."
                        } else {
                            GameSessionManager.beginNexusAutomation(template.targetPackage)
                            automationClaimed = true
                            var readyForTarget = template.targetPackage == template.triggerPackage
                            if (!readyForTarget) {
                                val launch = packageManager.getLaunchIntentForPackage(template.targetPackage)
                                if (launch == null) {
                                    "Target Software (${template.targetAppName}) tidak memiliki Activity peluncur."
                                } else {
                                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    startActivity(launch)
                                    val deadline = android.os.SystemClock.elapsedRealtime() + 8_000L
                                    // Check immediately after launch, then poll quickly. No fixed
                                    // post-launch settling delay: the first target starts as soon
                                    // as Android reports the target app in the foreground.
                                    while (android.os.SystemClock.elapsedRealtime() < deadline) {
                                        val current = ForegroundAppDetector.detectUsageStatsOnly(this)
                                            ?: PrivilegedExec.foregroundPackage()
                                        if (current == template.targetPackage) {
                                            readyForTarget = true
                                            break
                                        }
                                        Thread.sleep(32L)
                                    }
                                    if (readyForTarget) {
                                        NexusShizukuClient.executeSequence(this, template) {
                                            val currentForeground = ForegroundAppDetector.detect(this).packageName
                                                ?: PrivilegedExec.foregroundPackage()
                                            currentForeground == template.targetPackage &&
                                                activeNexusPackage == ownerPackage &&
                                                nexusStore.isEnabled(ownerPackage)
                                        }
                                    } else {
                                        "Target Software (${template.targetAppName}) tidak berhasil dibuka di foreground."
                                    }
                                }
                            } else {
                                NexusShizukuClient.executeSequence(this, template) {
                                            val currentForeground = ForegroundAppDetector.detect(this).packageName
                                                ?: PrivilegedExec.foregroundPackage()
                                            currentForeground == template.targetPackage &&
                                                activeNexusPackage == ownerPackage &&
                                                nexusStore.isEnabled(ownerPackage)
                                        }
                            }
                        }
                    }
                } catch (error: Throwable) {
                    error.message ?: error.javaClass.simpleName
                } finally {
                    if (automationClaimed) GameSessionManager.endNexusAutomation()
                }
                macroMainHandler.post { complete(error) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            complete("Nexus engine sedang ditutup. Coba lagi setelah game dimuat ulang.")
        }
    }

    private fun dispatchMacroTrigger(ownerProfileId: String, trigger: MacroTrigger, down: Boolean) {
        if (!ShizukuFeatureGate.isReady()) {
            if (trigger.mode == MacroTriggerMode.REPEAT) {
                queueNativeMacroStopAll(stopEngineWhenIdle = false)
            } else {
                try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
            }
            ShizukuFeatureGate.requireReady(this, "Macro")
            return
        }
        if (GameSessionManager.currentProfileId != ownerProfileId || !macroStore.isEnabled(ownerProfileId)) return

        if (trigger.mode == MacroTriggerMode.REPEAT) {
            try {
                sensitivityExecutor.execute {
                    if (GameSessionManager.currentProfileId != ownerProfileId || !macroStore.isEnabled(ownerProfileId)) {
                        SensitivityShizukuClient.macroStop(this, trigger)
                        return@execute
                    }
                    val error = if (down) SensitivityShizukuClient.macroStart(this, trigger)
                    else SensitivityShizukuClient.macroStop(this, trigger)
                    if (error != null) macroMainHandler.post {
                        Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) { }
            return
        }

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

    private fun queueNativeMacroStopAll(stopEngineWhenIdle: Boolean) {
        try {
            sensitivityExecutor.execute {
                val error = runCatching {
                    SensitivityShizukuClient.macroStopAll(this, stopEngineWhenIdle)
                }.getOrElse { it.message ?: it.javaClass.simpleName }
                if (error != null) Log.w("GameSuite/Macro", "Native Macro stop failed: $error")
                if (stopEngineWhenIdle && !SensitivitySettingsStore.load(this).enabled) {
                    touchRuntimeActive = false
                }
            }
        } catch (error: Throwable) {
            Log.w("GameSuite/Macro", "Could not queue native Macro stop", error)
        }
    }

    private fun showActiveMacroOverlay(profileId: String) {
        if (GameSessionManager.currentProfileId != profileId || !macroStore.isEnabled(profileId) ||
            macroEditorOpen || !ShizukuFeatureGate.isReady()) return
        if (macroOverlay != null && activeMacroProfileId == profileId) return
        macroOverlay?.dismiss()
        activeMacroProfileId = profileId
        macroOverlay = MacroTriggerOverlay(
            context = this,
            profileId = profileId,
            store = macroStore,
            onEditorClosed = { },
            onTriggerEvent = { trigger, down -> dispatchMacroTrigger(profileId, trigger, down) }
        ).also { it.showActive() }
    }

    private fun refreshMacroTriggerOverlay() {
        if (!::controlBubble.isInitialized) return
        if (!ShizukuFeatureGate.isReady()) {
            if (macroEditorOpen) {
                macroEditorOpen = false
                macroEditorProfileId = null
                controlBubble.restoreAfterMacroEdit()
            }
            macroOverlay?.dismiss()
            macroOverlay = null
            activeMacroProfileId = null
            macroRelayStartingForProfile = null
            try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
            queueNativeMacroStopAll(stopEngineWhenIdle = true)
            return
        }

        val profileId = GameSessionManager.currentProfileId
        if (macroEditorOpen) {
            if (macroEditorProfileId != profileId || profileId == null || !macroStore.isEnabled(profileId)) {
                macroEditorOpen = false
                macroEditorProfileId = null
                macroOverlay?.dismiss()
                macroOverlay = null
                activeMacroProfileId = null
                controlBubble.restoreAfterMacroEdit()
            } else return
        }

        if (profileId == null || !macroStore.isEnabled(profileId)) {
            macroOverlay?.dismiss()
            macroOverlay = null
            activeMacroProfileId = null
            macroRelayStartingForProfile = null
            try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
            queueNativeMacroStopAll(stopEngineWhenIdle = true)
            return
        }

        val triggers = macroStore.loadTriggers(profileId)
        if (triggers.isEmpty()) {
            macroOverlay?.dismiss()
            macroOverlay = null
            activeMacroProfileId = null
            macroRelayStartingForProfile = null
            try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
            queueNativeMacroStopAll(stopEngineWhenIdle = true)
            return
        }

        if (macroOverlay != null && activeMacroProfileId == profileId) return
        if (macroOverlay != null) {
            macroOverlay?.dismiss()
            macroOverlay = null
            activeMacroProfileId = null
            try { macroExecutor.execute { MacroShizukuClient.stopAll(this) } } catch (_: Exception) { }
            queueNativeMacroStopAll(stopEngineWhenIdle = false)
        }

        val needsNativeMacroRelay = triggers.any {
            it.mode == MacroTriggerMode.REPEAT && it.hasTarget
        }
        if (!needsNativeMacroRelay) {
            macroRelayStartingForProfile = null
            queueNativeMacroStopAll(stopEngineWhenIdle = true)
            showActiveMacroOverlay(profileId)
            return
        }

        if (macroRelayStartingForProfile == profileId) return
        macroRelayStartingForProfile = profileId
        try {
            sensitivityExecutor.execute {
                val error = try {
                    SensitivityShizukuClient.ensureMacroRuntime(this)
                } catch (failure: Throwable) {
                    failure.message ?: failure.javaClass.simpleName
                }
                macroMainHandler.post {
                    if (macroRelayStartingForProfile == profileId) {
                        macroRelayStartingForProfile = null
                    }
                    if (GameSessionManager.currentProfileId != profileId ||
                        !macroStore.isEnabled(profileId) || macroEditorOpen) {
                        queueNativeMacroStopAll(stopEngineWhenIdle = true)
                        return@post
                    }
                    if (error != null) {
                        Log.e("GameSuite/Macro", "Native Macro relay could not start: $error")
                        Toast.makeText(this, "Macro REPEAT tidak siap: $error", Toast.LENGTH_LONG).show()
                        return@post
                    }
                    showActiveMacroOverlay(profileId)
                }
            }
        } catch (failure: Throwable) {
            macroRelayStartingForProfile = null
            Toast.makeText(
                this,
                "Macro REPEAT tidak dapat dijadwalkan: ${failure.message ?: failure.javaClass.simpleName}",
                Toast.LENGTH_LONG
            ).show()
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

    private fun toggleSensitivityFromBubble() {
        if (!PremiumFeatureAccess.requireUnlocked(this, PremiumFeature.SENSITIVITY)) return
        val current = SensitivitySettingsStore.load(this)
        if (!current.enabled && !ShizukuFeatureGate.requireReady(this, "Sensitivity")) return
        applySensitivitySettings(current.copy(enabled = !current.enabled))
    }

    private fun applySensitivitySettings(settings: SensitivitySettings) {
        if (settings.enabled && !PremiumFeatureAccess.requireUnlocked(this, PremiumFeature.SENSITIVITY)) return
        if (settings.enabled && !ShizukuFeatureGate.requireReady(this, "Sensitivity")) return
        SensitivitySettingsStore.save(this, settings.normalized())
        applyTouchRuntime("Sensitivity")
    }

    /**
     * Reconfigure Sensitivity without changing its stored profile.
     */
    private fun applyTouchRuntime(changedFeature: String, showSuccess: Boolean = true) {
        var settings = TouchRuntimeSettings.load(this)
        if (settings.engineRequired && BuildConfig.IS_PUBLIC_EDITION &&
            !RewardedUnlockManager.isUnlocked(this, PremiumFeature.SENSITIVITY)) {
            settings = settings.copy(sensitivity = settings.sensitivity.copy(enabled = false))
            SensitivitySettingsStore.save(this, settings.sensitivity)
            if (touchRuntimeActive) {
                try {
                    sensitivityExecutor.execute {
                        val error = runCatching { SensitivityShizukuClient.stop(this) }.exceptionOrNull()
                        if (error == null) touchRuntimeActive = false
                        else Log.e("GameSuite/Premium", "Could not stop expired Sensitivity runtime", error)
                        macroMainHandler.post { if (::controlBubble.isInitialized) controlBubble.refreshAll() }
                    }
                } catch (error: Throwable) {
                    Log.e("GameSuite/Premium", "Could not queue expired Sensitivity shutdown", error)
                }
            }
            if (::controlBubble.isInitialized) controlBubble.refreshAll()
            return
        }
        // Do not keep the physical touchscreen grabbed after the selected game session ends.
        // Settings remain saved and will be restored when GameSessionManager applies the next game.
        if (GameSessionManager.currentProfileId == null) {
                if (touchRuntimeActive) {
                try {
                    sensitivityExecutor.execute {
                        val error = try { SensitivityShizukuClient.stop(this) }
                        catch (failure: Throwable) { failure.message ?: failure.javaClass.simpleName }
                        if (error == null) touchRuntimeActive = false
                        else Log.e("GameSuite/Touch", "Could not stop touch engine outside a game session: $error")
                    }
                } catch (failure: Throwable) {
                    Log.e("GameSuite/Touch", "Could not queue touch stop outside a game session", failure)
                }
            }
            controlBubble.refreshAll()
            return
        }
        if (settings.engineRequired &&
            (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission() || !ShizukuManager.areRuntimeProcessesReady())
        ) {
            // A game session must remain playable. Do not pop a permission dialog during
            // automatic profile restore; explicit feature taps open the centered Shizuku gate.
            controlBubble.refreshAll()
            if (showSuccess) Toast.makeText(
                this,
                "$changedFeature ditunda sampai Shizuku READY.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (!settings.engineRequired && !touchRuntimeActive) {
            controlBubble.refreshAll()
            if (showSuccess) Toast.makeText(this, "$changedFeature tersimpan · OFF", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            sensitivityExecutor.execute {
                val macroNeedsNativeRelay = GameSessionManager.currentProfileId?.let { profileId ->
                    macroStore.isEnabled(profileId) && macroStore.loadTriggers(profileId).any {
                        it.mode == MacroTriggerMode.REPEAT && it.hasTarget
                    }
                } == true
                val error = try {
                    if (!settings.engineRequired && macroNeedsNativeRelay) {
                        // Sensitivity is OFF, but the shared evdev/uinput owner must remain alive for Macro.
                        SensitivityShizukuClient.ensureMacroRuntime(this)
                    } else {
                        SensitivityShizukuClient.apply(this, settings)
                    }
                } catch (failure: Throwable) {
                    failure.message ?: failure.javaClass.simpleName
                }
                if (error == null) {
                    touchRuntimeActive = settings.engineRequired
                } else {
                    Log.e("GameSuite/Touch", "Could not apply independent touch profiles: $error")
                }
                macroMainHandler.post {
                    controlBubble.refreshAll()
                    if (error == null) {
                        if (showSuccess) {
                            Toast.makeText(
                                this,
                                if (settings.engineRequired) "CubeReactor Touch Core · $changedFeature diperbarui" else "CubeReactor Touch Core Engine OFF",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        Toast.makeText(this, touchEngineErrorSummary(error), Toast.LENGTH_LONG).show()
                    }
                }
            }
        } catch (failure: Exception) {
            Log.e("GameSuite/Touch", "Could not queue touch runtime operation", failure)
            Toast.makeText(this, "CubeReactor Touch Core gagal dijadwalkan. Periksa Floating Panel.", Toast.LENGTH_LONG).show()
        }
    }

    /** Restore all enabled independent profiles after a game session/service restart. */
    private fun refreshTouchRuntime() {
        applyTouchRuntime("profil", showSuccess = false)
    }

    private fun enforcePremiumAccessExpirations() {
        if (!BuildConfig.IS_PUBLIC_EDITION) return
        if (!RewardedUnlockManager.isUnlocked(this, PremiumFeature.SENSITIVITY)) {
            val sensitivity = SensitivitySettingsStore.load(this)
            if (sensitivity.enabled) {
                SensitivitySettingsStore.save(this, sensitivity.copy(enabled = false))
                applyTouchRuntime("Sensitivity unlock expired", showSuccess = false)
                Toast.makeText(this, "Akses Sensitivity berakhir. Selesaikan rewarded unlock untuk mengaktifkannya lagi.", Toast.LENGTH_LONG).show()
            }
        }
        if (!RewardedUnlockManager.isUnlocked(this, PremiumFeature.NEXUS)) {
            val profileId = GameSessionManager.currentProfileId
            val packageName = profileId?.let { id ->
                profileStore.loadAll().firstOrNull { it.id == id }?.packageName
            }
            if (!packageName.isNullOrBlank() && nexusStore.isEnabled(packageName)) {
                nexusStore.setEnabled(packageName, false)
                refreshNexusOverlay()
                Toast.makeText(this, "Akses Nexus berakhir. Selesaikan rewarded unlock untuk mengaktifkannya lagi.", Toast.LENGTH_LONG).show()
            } else if (activeNexusPackage != null || nexusEditorOpen) {
                refreshNexusOverlay()
            }
        }
    }

    private fun removePremiumWatchdog() {
        macroMainHandler.removeCallbacks(premiumAccessWatchdog)
    }

    private fun touchEngineErrorSummary(detail: String): String {
        val lower = detail.lowercase()
        return when {
            "touchscreen direct" in lower -> "CubeReactor Core gagal: touchscreen kompatibel tidak ditemukan."
            "uinput" in lower -> "CubeReactor Core gagal: akses perangkat input virtual ditolak."
            "ev iocgrab" in lower || "eviocgrab" in lower -> "CubeReactor Core gagal: akses touchscreen ditolak sistem."
            "shizuku" in lower || "app_process" in lower -> "CubeReactor Core gagal: proses Shizuku tidak berjalan."
            "library" in lower || "native" in lower || "jni" in lower -> "CubeReactor Core gagal: mesin native tidak dapat dimuat."
            else -> "CubeReactor Core gagal: ${detail.replace('\n', ' ').take(72)}"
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
            controlBubble.onCrosshairMovePosition(updated)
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
        if (!metrics.hasAnyEnabled) {
            statsRequested = false
            statsOverlay.hide()
            statsOn = false
        } else if (statsRequested && !statsOn) {
            statsOn = statsOverlay.show()
        }
    }

    private fun setPanelMonitoringState(active: Boolean) {
        if (panelMonitoringActive == active) {
            if (!active) {
                // Panel-only telemetry is off, but an explicitly enabled Monitor HUD owns
                // its own lifetime and must remain visible after the panel is dismissed.
                networkMonitor.stop()
                if (statsRequested && statsOverlay.metrics.hasAnyEnabled) {
                    if (!statsOn) statsOn = statsOverlay.show()
                    registerPanelBatteryReceiver()
                } else {
                    if (statsOn) statsOverlay.hide()
                    statsOn = false
                    unregisterPanelBatteryReceiver()
                }
            }
            return
        }
        panelMonitoringActive = active
        if (active) {
            networkMonitor.start()
            registerPanelBatteryReceiver()
            statsOn = if (statsRequested && statsOverlay.metrics.hasAnyEnabled) statsOverlay.show() else false
        } else {
            // Stop panel-only monitoring. Preserve the independent HUD only when explicitly requested.
            networkMonitor.stop()
            if (statsRequested && statsOverlay.metrics.hasAnyEnabled) {
                statsOn = statsOverlay.show()
                registerPanelBatteryReceiver()
            } else {
                statsOverlay.hide()
                statsOn = false
                unregisterPanelBatteryReceiver()
            }
        }
    }

    private fun registerPanelBatteryReceiver() {
        if (batteryReceiverRegistered) return
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(batteryReceiver, filter)
            }
            batteryReceiverRegistered = true
            sticky?.let { batteryReceiver.onReceive(this, it) }
        } catch (error: Throwable) {
            android.util.Log.w("GameSuiteMonitor", "Battery telemetry receiver unavailable: ${error.message}")
        }
    }

    private fun unregisterPanelBatteryReceiver() {
        if (!batteryReceiverRegistered) return
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        batteryReceiverRegistered = false
    }

    private fun currentGameProfileForHud(): GameProfile? {
        val profileId = GameSessionManager.currentProfileId ?: return null
        return profileStore.loadAll().firstOrNull { it.id == profileId }
    }

    private fun openOverlayPermissionSettings(): Boolean {
        if (android.provider.Settings.canDrawOverlays(this)) return true
        Toast.makeText(this, "Izinkan Display over other apps untuk mengaktifkan overlay CubeReactor.", Toast.LENGTH_LONG).show()
        runCatching {
            startActivity(Intent(
                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return false
    }

    private fun toggleReactorCoreFromBubble() {
        if (reactorCoreOverlay.isShowing()) {
            reactorCoreOverlay.hide()
        } else if (openOverlayPermissionSettings()) {
            if (!reactorCoreOverlay.show()) {
                Toast.makeText(this, "Reactor Core tidak dapat ditampilkan. Periksa izin overlay.", Toast.LENGTH_LONG).show()
            }
        }
        if (::controlBubble.isInitialized) controlBubble.refreshAll()
    }

    private fun toggleStopwatchOverlayFromBubble() {
        if (stopwatchOverlay.isShowing()) {
            stopwatchOverlay.hide()
        } else if (openOverlayPermissionSettings()) {
            if (!stopwatchOverlay.show()) {
                Toast.makeText(this, "Stopwatch HUD tidak dapat ditampilkan. Periksa izin overlay.", Toast.LENGTH_LONG).show()
            }
        }
        if (::controlBubble.isInitialized) controlBubble.refreshAll()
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
            if (!crosshairOn) android.widget.Toast.makeText(this, "Izin overlay CUBEREACTOR tidak tersedia", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleStatsFromBubble() {
        if (statsRequested) {
            statsRequested = false
            statsOverlay.hide()
            statsOn = false
            return
        }
        if (!statsOverlay.metrics.hasAnyEnabled) {
            android.widget.Toast.makeText(
                this,
                "Pilih indikator di Advanced Tools > Monitor Settings terlebih dahulu",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        statsRequested = true
        statsOn = statsOverlay.show()
        if (!statsOn) {
            statsRequested = false
            android.widget.Toast.makeText(this, "Monitor HUD tidak bisa ditampilkan. Periksa izin overlay.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        macroMainHandler.removeCallbacks(premiumAccessWatchdog)
        statsRequested = false
        setPanelMonitoringState(false)
        unregisterPanelBatteryReceiver()
        networkMonitor.stop()
        ShizukuManager.removeStatusListener(shizukuStatusListener)
        GameSessionManager.endNexusAutomation()
        macroEditorOpen = false
        macroEditorProfileId = null
        activeMacroProfileId = null
        macroOverlay?.dismiss()
        macroOverlay = null
        nexusEditorOpen = false
        nexusEditorPackage = null
        activeNexusPackage = null
        activeNexusTemplateId = null
        nexusOverlay?.dismiss()
        nexusOverlay = null
        super.onDestroy()
        isRunning = false
        panelRecoveryNeeded = false
        if (activeInstance === this) activeInstance = null
        // Do not briefly recreate HUD overlays while the foreground service is shutting down.
        reactorCoreOverlay.dispose()
        stopwatchOverlay.hide()
        controlBubble.hide()
        crosshairOverlay.hide()
        statsOverlay.hide()
        ColorFilterManager.clear(this)
        DisplayScaler.reset(this)
        networkMonitor.stop()
        gameTimer.endSession()
        stopwatch.pause()
        KeepAwakeController.releaseAll()
        unregisterPanelBatteryReceiver()
        try { unregisterReceiver(displayConfigurationReceiver) } catch (_: Exception) { }
        // Keep the Macro and Sensitivity app_process RPC hosts prewarmed for the next game session.
        // Stop active touch work only; ShizukuManager invalidates persistent handles on
        // Binder/permission loss. This preserves the Gate -> Library startup contract.
        try {
            sensitivityExecutor.execute {
                try { SensitivityShizukuClient.stop(this) } catch (_: Throwable) { }
            }
            sensitivityExecutor.shutdown()
        } catch (_: Exception) {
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

        try {
            nexusExecutor.execute { try { NexusShizukuClient.stop() } catch (_: Throwable) { } }
            nexusExecutor.shutdown()
        } catch (_: Exception) {
            try { NexusShizukuClient.stop() } catch (_: Throwable) { }
            try { nexusExecutor.shutdownNow() } catch (_: Exception) { }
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
