package com.gamespace.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/**
 * Polls the foreground app every 3 seconds (via ForegroundAppDetector —
 * usage-stats first, privileged shell as fallback) and auto-applies a
 * GameProfile's settings when that profile has autoApply=true and its
 * package comes to the foreground, reverting when it leaves. This is
 * what makes Game Suite behave like a real game suite instead of something
 * you have to remember to turn on/off by hand.
 *
 * 3-second polling is a deliberate trade-off: fast enough to feel
 * responsive, slow enough not to meaningfully drain battery or spam
 * UsageStatsManager/dumpsys calls.
 */
class GameMonitorService : Service() {

    companion object {
        const val CHANNEL_ID = "gs_monitor"
        const val NOTIF_ID = 3001
        private const val POLL_INTERVAL_MS = 1_500L

        /** Polls in a row the game must be absent before we tear the overlay down (6 s). */
        private const val LEAVE_POLLS = 3

        /** Apps that come to the foreground briefly while the user is still "in" the game. */
        private val TRANSIENT_PACKAGES = setOf("com.android.systemui")
    }

    private lateinit var handlerThread: HandlerThread
    private lateinit var handler: Handler
    private var currentAppliedProfileId: String? = null
    private var gameSeen = false      // a known game has been in the foreground this session
    private var missCount = 0         // consecutive polls without that game
    private var lastOverlayRecoveryAttemptAt = 0L
    private var overlayRecoveryBackoffMs = 3_000L
    private var lastProtectionPulseAt = 0L
    private lateinit var store: GameProfileStore

    override fun onCreate() {
        super.onCreate()
        store = GameProfileStore(this)
        handlerThread = HandlerThread("gs-monitor")
        handlerThread.start()
        handler = Handler(handlerThread.looper)
        startForeground(NOTIF_ID, buildNotification())
        handler.post(pollRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private val pollRunnable = object : Runnable {
        override fun run() {
            val pkg = ForegroundAppDetector.detect(this@GameMonitorService).packageName
            val armedIntroName = pkg?.let {
                GameLaunchIntroOverlay.consumeIfTarget(this@GameMonitorService, it)
            }
            if (armedIntroName != null) {
                GameLaunchIntroOverlay.show(this@GameMonitorService, armedIntroName)
            }
            // Nexus may temporarily launch its configured Target Software. Keep the
            // trigger game's session alive until that single sequence completes.
            if (GameSessionManager.shouldDeferAutoProfileSwitch(pkg, GameSessionManager.currentProfileId)) {
                handler.postDelayed(this, POLL_INTERVAL_MS)
                return
            }

            val game = if (pkg == null) null else store.loadAll().firstOrNull { it.packageName == pkg }

            when {
                game != null -> {
                    // One of the user's games is in front.
                    gameSeen = true
                    missCount = 0
                    if (game.autoApply) {
                        if (currentAppliedProfileId != game.id) {
                            OverlayRecoveryStore.beginGame(this@GameMonitorService, game.id)
                            currentAppliedProfileId = game.id
                            lastOverlayRecoveryAttemptAt = SystemClock.elapsedRealtime()
                            overlayRecoveryBackoffMs = 3_000L
                            val panelAllowed = OverlayRecoveryStore.shouldRecover(this@GameMonitorService, game.id)
                            // A registered game always gets its panel. autoApply only controls profile tweaks.
                            if (armedIntroName == null) {
                                GameLaunchIntroOverlay.showDetectedOnce(
                                    this@GameMonitorService,
                                    pkg ?: game.packageName.orEmpty(),
                                    game.displayName
                                )
                            }
                            if (game.autoApply) {
                                GameSessionManager.applyProfile(
                                    this@GameMonitorService,
                                    game,
                                    launchOverlay = panelAllowed,
                                )
                            } else {
                                GameSessionManager.startPanelForProfile(
                                    this@GameMonitorService,
                                    game,
                                    launchOverlay = panelAllowed,
                                )
                            }
                            if (!panelAllowed) {
                                Log.i("GameSuiteOverlayRecovery", "Panel restore suppressed because the user closed it for profile=${game.id}")
                            }
                        } else {
                            recoverOverlayIfNeeded(game)
                        }
                    } else {
                        if (currentAppliedProfileId != null) {
                            GameSessionManager.revertAll(this@GameMonitorService)
                            currentAppliedProfileId = null
                            stopService(Intent(this@GameMonitorService, OverlayService::class.java))
                        }
                        OverlayRecoveryStore.endGame(this@GameMonitorService)
                    }
                }
                pkg == null ||
                    pkg == this@GameMonitorService.packageName ||
                    pkg in TRANSIENT_PACKAGES -> {
                    // Unknown / our own panel screens (e.g. Edit Crosshair) / system dialogs:
                    // not a reason to tear anything down.
                }
                gameSeen -> {
                    // Some other app is in front after a game was running.
                    missCount++
                    if (missCount >= LEAVE_POLLS) endGameSession()
                }
            }

            runProtectionPulse(if (game != null) pkg else null)
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    /** Runs protection checks away from the UI thread, at most once every 30 seconds. */
    private fun runProtectionPulse(activeGamePackage: String?) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProtectionPulseAt < 30_000L) return
        lastProtectionPulseAt = now
        if (!ShizukuManager.hasPermission()) return

        if (GameProtectionController.anyFeatureEnabled(this)) {
            val repaired = GameProtectionController.repairEnabledFeatures(this)
            if (repaired.isNotEmpty()) Log.i("GameSuiteProtection", "Restored app protections: " + repaired.joinToString())
        }
        if (activeGamePackage != null &&
            GameModeProfileController.currentMode(this) != GameModeProfileController.Mode.BALANCED
        ) {
            GameModeProfileController.verifyAndRepairActiveMode(this)?.let { result ->
                if (result.success) Log.i("GameSuiteCoreEngine", result.message)
                else Log.w("GameSuiteCoreEngine", result.message)
            }
        }
    }

    /** Restart only the floating overlay when Android/OEM stopped it during an active game session. */
    private fun recoverOverlayIfNeeded(game: GameProfile) {
        if (!OverlayRecoveryStore.shouldRecover(this, game.id)) return
        if (OverlayService.isRunning) {
            if (!OverlayService.panelNeedsRecovery()) {
                overlayRecoveryBackoffMs = 3_000L
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (now - lastOverlayRecoveryAttemptAt < overlayRecoveryBackoffMs) return
            val requested = OverlayService.recoverDetachedPanel()
            lastOverlayRecoveryAttemptAt = now
            overlayRecoveryBackoffMs = (overlayRecoveryBackoffMs * 2L).coerceAtMost(18_000L)
            if (requested) Log.i("GameSuiteOverlayRecovery", "Requested main-thread recovery for detached floating panel")
            else Log.w("GameSuiteOverlayRecovery", "Floating panel recovery request could not be queued")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!Settings.canDrawOverlays(this)) {
            lastOverlayRecoveryAttemptAt = now
            overlayRecoveryBackoffMs = 60_000L
            Log.w("GameSuiteOverlayRecovery", "Recovery deferred: overlay permission is not granted")
            return
        }
        if (now - lastOverlayRecoveryAttemptAt < overlayRecoveryBackoffMs) return
        val intent = Intent(this, OverlayService::class.java).apply {
            action = if (game.autoApply) OverlayService.ACTION_RECOVERY_RESTORE
                else OverlayService.ACTION_START_GAME_PANEL
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            lastOverlayRecoveryAttemptAt = now
            overlayRecoveryBackoffMs = (overlayRecoveryBackoffMs * 2L).coerceAtMost(18_000L)
            Log.i("GameSuiteOverlayRecovery", "Requested panel recovery for profile=${game.id}")
        } catch (error: Exception) {
            lastOverlayRecoveryAttemptAt = now
            overlayRecoveryBackoffMs = (overlayRecoveryBackoffMs * 2L).coerceAtMost(24_000L)
            Log.w("GameSuiteOverlayRecovery", "Panel recovery start rejected; retry scheduled", error)
        }
    }

    /** Game left the foreground: revert settings AND remove the floating panel / HUD. */
    private fun endGameSession() {
        GameSessionManager.revertAll(this)
        OverlayRecoveryStore.endGame(this)
        // OverlayService.onDestroy() hides the bubble, stats HUD and crosshair.
        stopService(Intent(this, OverlayService::class.java))
        currentAppliedProfileId = null
        gameSeen = false
        missCount = 0
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (GameProtectionController.isRestartOnTaskRemovedEnabled(this)) {
            val restart = Intent(applicationContext, GameMonitorService::class.java).apply {
                action = "com.gamespace.app.ACTION_RESTART_AFTER_TASK_REMOVED"
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(restart)
                else startService(restart)
                Log.i("GameSuiteProtection", "Task-removed recovery start requested.")
            } catch (error: Exception) {
                Log.w("GameSuiteProtection", "Task-removed recovery was rejected by Android/OEM.", error)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        handlerThread.quitSafely()
        if (currentAppliedProfileId != null) {
            GameSessionManager.revertAll(this)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Game detection", NotificationManager.IMPORTANCE_MIN
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Game Suite — mendeteksi game otomatis")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }
}
