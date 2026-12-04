package com.gamespace.app

import android.Manifest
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
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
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
        const val ACTION_MACRO_START_RECORDING = "com.gamespace.app.MACRO_START_RECORDING"
        const val ACTION_MACRO_SAVE_RECORDING = "com.gamespace.app.MACRO_SAVE_RECORDING"
        const val ACTION_MACRO_CANCEL_RECORDING = "com.gamespace.app.MACRO_CANCEL_RECORDING"
        const val ACTION_MACRO_STOP_PLAYBACK = "com.gamespace.app.MACRO_STOP_PLAYBACK"

        private const val MACRO_NOTIFICATION_CHANNEL = "gamesuite_macro_recording"
        private const val MACRO_NOTIFICATION_ID = 1002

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
    private val macroFinalizeInProgress = AtomicBoolean(false)
    @Volatile private var macroRecordingActive = false
    @Volatile private var macroRecordingStartPending = false
    @Volatile private var macroRecordingPendingFinishSave: Boolean? = null
    @Volatile private var macroRecordingProfileId: String? = null
    @Volatile private var macroRecordingTargetPackage: String? = null
    @Volatile private var macroServiceDestroyed = false
    @Volatile private var macroOriginalMusicVolume: Int? = null
    private val macroRecordCommandPoller = object : Runnable {
        override fun run() {
            if (!macroRecordingActive || macroFinalizeInProgress.get()) return
            try {
                macroExecutor.execute {
                    val command = MacroShizukuClient.consumeRecordingCommand(this@OverlayService)
                    val stillRecording = MacroShizukuClient.isRecording(this@OverlayService)
                    val foregroundPackage = ForegroundAppDetector.detectUsageStatsOnly(this@OverlayService)
                    val gameStillForeground = foregroundPackage != null && foregroundPackage == macroRecordingTargetPackage
                    macroMainHandler.post {
                        if (!macroRecordingActive || macroFinalizeInProgress.get()) return@post
                        when {
                            !stillRecording || !gameStillForeground -> finishMacroRecording(save = false)
                            command == 1 -> finishMacroRecording(save = true)
                            command == -1 -> finishMacroRecording(save = false)
                            else -> macroMainHandler.postDelayed(this, 200L)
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
            }
        )
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        startForeground(NOTIF_ID, buildNotification())
        controlBubble.show()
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
            ACTION_MACRO_START_RECORDING -> startMacroRecording()
            ACTION_MACRO_SAVE_RECORDING -> finishMacroRecording(save = true)
            ACTION_MACRO_CANCEL_RECORDING -> finishMacroRecording(save = false)
            ACTION_MACRO_STOP_PLAYBACK -> macroExecutor.execute { MacroShizukuClient.stopPlayback(this) }
        }
        controlBubble.refreshAll()
        return START_STICKY
    }

    private fun startMacroRecording() {
        if (macroRecordingActive || macroRecordingStartPending || macroFinalizeInProgress.get()) return
        val profileId = GameSessionManager.currentProfileId
        if (profileId == null) {
            Toast.makeText(this, "Mulai sesi game dari Library sebelum merekam Macro", Toast.LENGTH_LONG).show()
            return
        }
        if (!macroStore.isEnabled(profileId)) {
            Toast.makeText(this, "Aktifkan Macro ON melalui Quick Toggles terlebih dahulu", Toast.LENGTH_LONG).show()
            return
        }
        if (!ShizukuManager.hasPermission()) {
            ShizukuManager.requestPermission()
            Toast.makeText(this, "Berikan izin Shizuku ke Game Suite, lalu coba Record lagi", Toast.LENGTH_LONG).show()
            return
        }
        if (!canShowMacroRecordingControls()) return
        if (!ForegroundAppDetector.hasUsageAccess(this)) {
            Toast.makeText(this, "Macro memerlukan Usage Access untuk memastikan sentuhan direkam hanya saat game aktif. Aktifkan melalui Access Manager.", Toast.LENGTH_LONG).show()
            return
        }
        val targetPackage = profileStore.loadAll().firstOrNull { it.id == profileId }?.packageName
        if (targetPackage.isNullOrBlank()) {
            Toast.makeText(this, "Package name game tidak tersedia di profil ini.", Toast.LENGTH_LONG).show()
            return
        }
        val foregroundPackage = ForegroundAppDetector.detectUsageStatsOnly(this)
        if (foregroundPackage != targetPackage) {
            Toast.makeText(this, "Buka game yang sesuai dengan profil aktif sebelum mulai merekam Macro.", Toast.LENGTH_LONG).show()
            return
        }
        captureMacroControlVolume()
        macroRecordingStartPending = true
        macroRecordingPendingFinishSave = null
        macroRecordingProfileId = profileId
        macroRecordingTargetPackage = targetPackage
        controlBubble.hideForMacroEdit()
        Toast.makeText(this, "Macro edit mode · Floating Panel disembunyikan", Toast.LENGTH_SHORT).show()
        macroExecutor.execute {
            val (devices, discoveryError) = MacroShizukuClient.discoverTouchDevices(this)
            val device = devices.firstOrNull()
            val result = if (device == null) {
                "ERROR: ${discoveryError ?: "Touchscreen tidak ditemukan"}"
            } else {
                MacroShizukuClient.startRecording(this, device)
            }
            val pendingFinish = macroRecordingPendingFinishSave
            val pendingPayload = if (result == "OK" && pendingFinish != null) {
                MacroShizukuClient.stopRecording(this)
            } else null
            val pendingSaved = if (pendingFinish == true && pendingPayload != null && !pendingPayload.startsWith("ERROR:")) {
                macroRecordingProfileId?.let { macroStore.saveRecording(it, pendingPayload) }
            } else null
            macroMainHandler.post {
                macroRecordingStartPending = false
                if (macroServiceDestroyed) {
                    macroRecordingActive = false
                    macroRecordingPendingFinishSave = false
                    macroRecordingProfileId = null
                    macroRecordingTargetPackage = null
                    hideMacroRecordingNotification()
                    return@post
                }
                if (pendingFinish != null) {
                    macroRecordingActive = false
                    macroRecordingPendingFinishSave = null
                    macroRecordingProfileId = null
                    macroRecordingTargetPackage = null
                    hideMacroRecordingNotification()
                    macroMainHandler.removeCallbacks(macroRecordCommandPoller)
                    restoreMacroControlVolume()
                    controlBubble.restoreAfterMacroEdit()
                    val message = when {
                        !pendingFinish -> "Perekaman Macro dibatalkan"
                        pendingPayload == null || pendingPayload.startsWith("ERROR:") -> pendingPayload ?: "Macro gagal dihentikan."
                        pendingSaved != null -> "Macro tersimpan: ${pendingSaved.name}"
                        else -> "Macro tidak tersimpan. Rekaman kosong atau penyimpanan penuh."
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                } else if (result == "OK") {
                    macroRecordingActive = true
                    val finishRequestedDuringStart = macroRecordingPendingFinishSave
                    if (finishRequestedDuringStart != null) {
                        finishMacroRecording(save = finishRequestedDuringStart)
                        return@post
                    }
                    showMacroRecordingNotification(device?.name ?: "Touchscreen")
                    macroMainHandler.removeCallbacks(macroRecordCommandPoller)
                    macroMainHandler.postDelayed(macroRecordCommandPoller, 200L)
                    Toast.makeText(this, "Recording aktif · Volume Up = SAVE · Volume Down = CANCEL", Toast.LENGTH_LONG).show()
                } else {
                    macroRecordingProfileId = null
                    macroRecordingTargetPackage = null
                    restoreMacroControlVolume()
                    controlBubble.restoreAfterMacroEdit()
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun finishMacroRecording(save: Boolean) {
        if (macroRecordingStartPending) {
            macroRecordingPendingFinishSave = save
            return
        }
        if (!macroRecordingActive || !macroFinalizeInProgress.compareAndSet(false, true)) return
        val profileId = macroRecordingProfileId
        macroExecutor.execute {
            val payload = MacroShizukuClient.stopRecording(this)
            val saved = if (save && !payload.startsWith("ERROR:")) {
                if (profileId == null) null else macroStore.saveRecording(profileId, payload)
            } else null
            val message = when {
                !save -> "Perekaman Macro dibatalkan"
                payload.startsWith("ERROR:") -> payload
                saved != null -> "Macro tersimpan: ${saved.name}"
                else -> "Macro tidak tersimpan. Pastikan rekaman berisi sentuhan dan ruang Macro masih tersedia."
            }
            macroMainHandler.post {
                macroRecordingActive = false
                macroRecordingPendingFinishSave = null
                macroRecordingProfileId = null
                macroRecordingTargetPackage = null
                macroFinalizeInProgress.set(false)
                macroMainHandler.removeCallbacks(macroRecordCommandPoller)
                hideMacroRecordingNotification()
                restoreMacroControlVolume()
                controlBubble.restoreAfterMacroEdit()
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }


    private fun captureMacroControlVolume() {
        macroOriginalMusicVolume = try {
            getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_MUSIC)
        } catch (_: Throwable) { null }
    }

    private fun restoreMacroControlVolume() {
        val previous = macroOriginalMusicVolume ?: return
        macroOriginalMusicVolume = null
        try {
            getSystemService(AudioManager::class.java)?.let { audio ->
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, previous, 0)
            }
        } catch (_: Throwable) { }
    }

    /**
     * Recording hides every Floating Panel window. A visible notification remains available
     * for status/instructions while hardware volume keys control Save and Cancel.
     */
    private fun canShowMacroRecordingControls(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Aktifkan izin notifikasi Game Suite agar status recording tetap terlihat saat Floating Panel disembunyikan.", Toast.LENGTH_LONG).show()
            return false
        }
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) {
            Toast.makeText(this, "Notifikasi Game Suite sedang diblokir. Aktifkan notifikasi sebelum merekam Macro.", Toast.LENGTH_LONG).show()
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val existing = manager.getNotificationChannel(MACRO_NOTIFICATION_CHANNEL)
            if (existing != null && existing.importance == NotificationManager.IMPORTANCE_NONE) {
                Toast.makeText(this, "Channel notifikasi Macro diblokir. Aktifkan di Setelan notifikasi Game Suite.", Toast.LENGTH_LONG).show()
                return false
            }
        }
        return true
    }

    private fun showMacroRecordingNotification(deviceName: String) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                MACRO_NOTIFICATION_CHANNEL,
                "Macro recording",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Status for recording touch macros" })
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, MACRO_NOTIFICATION_CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_macro_record_notification)
            .setContentTitle("Game Suite · Macro Recording")
            .setContentText("$deviceName · Floating Panel disembunyikan")
            .setStyle(Notification.BigTextStyle().bigText("Sentuhan sedang direkam. Tekan tombol fisik Volume Up untuk SAVE atau Volume Down untuk CANCEL. Floating Panel akan kembali setelah salah satu tindakan dipilih. Kontrol volume dikembalikan ke nilai semula setelah perekaman."))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        manager.notify(MACRO_NOTIFICATION_ID, notification)
    }

    private fun hideMacroRecordingNotification() {
        try { getSystemService(NotificationManager::class.java).cancel(MACRO_NOTIFICATION_ID) } catch (_: Exception) { }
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
        macroServiceDestroyed = true
        macroRecordingPendingFinishSave = false
        macroRecordingTargetPackage = null
        macroMainHandler.removeCallbacks(macroRecordCommandPoller)
        restoreMacroControlVolume()
        super.onDestroy()
        isRunning = false
        // Do not briefly recreate HUD overlays while the foreground service is shutting down.
        controlBubble.hide()
        crosshairOverlay.hide()
        statsOverlay.hide()
        ColorFilterManager.clear(this)
        DisplayScaler.reset(this)
        networkMonitor.stop()
        gameTimer.endSession()
        KeepAwakeController.releaseAll()
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        hideMacroRecordingNotification()
        try {
            macroExecutor.execute {
                if (macroRecordingActive || macroRecordingStartPending) MacroShizukuClient.stopRecording(this)
                MacroShizukuClient.stopPlayback(this)
                MacroShizukuClient.shutdown()
            }
            macroExecutor.shutdown()
        } catch (_: Exception) {
            try { MacroShizukuClient.shutdown() } catch (_: Exception) { }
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
