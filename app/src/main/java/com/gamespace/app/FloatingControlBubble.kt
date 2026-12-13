package com.gamespace.app

import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.graphics.ColorFilter
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import kotlin.math.abs
import kotlin.math.min
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.Executors

/**
 * CubeReactor dual-sidebar in-game HUD. All Floating Panel destinations are
 * rendered as overlay subpanels; no panel action starts a CubeReactor Activity.
 */
class FloatingControlBubble(
    private val context: Context,
    private val isCrosshairOn: () -> Boolean,
    private val isStatsOn: () -> Boolean,
    private val onToggleCrosshair: () -> Unit,
    private val onToggleStats: () -> Unit,
    private val networkMonitor: NetworkMonitor,
    @Suppress("UNUSED_PARAMETER") private val statsReaderProvider: () -> StatsOverlayView,
    private val gameTimer: GameTimerManager,
    private val stopwatch: StopwatchManager,
    private val notesStore: NotesStore,
    private val currentCrosshairStyle: () -> CrosshairStyle,
    private val onBeginCrosshairEdit: (CrosshairStyle) -> Boolean,
    private val onUpdateCrosshairEdit: (CrosshairStyle) -> Unit,
    private val onSaveCrosshairEdit: (CrosshairStyle) -> Boolean,
    private val onCancelCrosshairEdit: () -> Unit,
    private val monitorMetricsProvider: () -> MonitorMetrics,
    private val onMonitorMetricsChanged: (MonitorMetrics) -> Unit,
    private val onEditMacroTriggers: () -> Unit,
    private val onEditNexus: (String?) -> Unit = {},
    private val isSensitivityOn: () -> Boolean = { SensitivitySettingsStore.load(context).enabled },
    private val onToggleSensitivity: () -> Unit = {},
    private val onSensitivityChanged: (SensitivitySettings) -> Unit = {},
    private val onRecoveryEligibilityChanged: (Boolean) -> Unit = {},
    private val onPanelMonitoringChanged: (Boolean) -> Unit = {},
    private val isReactorCoreOn: () -> Boolean = { false },
    private val onToggleReactorCore: () -> Unit = {},
    private val isStopwatchOverlayOn: () -> Boolean = { false },
    private val onToggleStopwatchOverlay: () -> Unit = {},
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val statsReader = SystemStatsReader(context)
    private val macroStore = MacroStore(context)
    private val nexusStore = NexusStore(context)
    private val prefs = context.getSharedPreferences("gamesuite_floating_panel", Context.MODE_PRIVATE)
    private val windows = linkedMapOf<String, Pair<View, WindowManager.LayoutParams>>()

    private var expanded = false
    private var panelMonitoringActive = false
    private var premiumGateHidden = false
    private var premiumGateRestoreExpanded = false
    private var telemetryGeneration = 0L
    private var metricsReadToken = 0L
    private var fpsReadToken = 0L
    private var updateRunnable: Runnable? = null
    private var coreEngineGaugeView: HudCpuGaugeView? = null
    private var lastReportedFps: Float? = null
    private var lastTelemetrySnapshot: SystemStatsReader.Snapshot? = null
    private var quickToggleGrid: GridLayout? = null
    private val leftModeChoiceButtons = linkedMapOf<GameModeProfileController.Mode, TextView>()
    private val rajdhaniMedium: android.graphics.Typeface by lazy {
        runCatching { android.graphics.Typeface.createFromAsset(context.assets, "fonts/Rajdhani-Medium.ttf") }
            .getOrElse { android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL) }
    }
    private val rajdhaniSemiBold: android.graphics.Typeface by lazy {
        runCatching { android.graphics.Typeface.createFromAsset(context.assets, "fonts/Rajdhani-SemiBold.ttf") }
            .getOrElse { android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD) }
    }
    private val rajdhaniBold: android.graphics.Typeface by lazy {
        runCatching { android.graphics.Typeface.createFromAsset(context.assets, "fonts/Rajdhani-Bold.ttf") }
            .getOrElse { android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD) }
    }
    private val interMedium: android.graphics.Typeface by lazy {
        runCatching { android.graphics.Typeface.createFromAsset(context.assets, "fonts/Inter-Variable.ttf") }
            .getOrElse { android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
    }
    private var temperatureValueText: TextView? = null
    private var fpsValueText: TextView? = null
    private var clockValueText: TextView? = null
    private var verticalBrightnessSlider: NeonVerticalSliderView? = null
    private var verticalVolumeSlider: NeonVerticalSliderView? = null
    private var volumePercentText: TextView? = null
    private var brightnessPercentText: TextView? = null
    private var fpsReadInProgress = false
    private var metricsReadInProgress = false
    private var lastFpsReadAt = 0L
    private var stopwatchText: TextView? = null
    private var gameTimerText: TextView? = null
    private var notesEdit: EditText? = null
    private var volumeSeek: SeekBar? = null
    private var brightnessSeek: SeekBar? = null
    private var brightnessLabel: TextView? = null
    private val toggleLabels = linkedMapOf<String, TextView>()
    private var configurationReceiver: BroadcastReceiver? = null
    private var screenshotInProgress = false
    private var disposed = false
    private var collapseInProgress = false
    private var advancedContent: LinearLayout? = null
    private var advancedTitle: TextView? = null
    private var messageDismiss: Runnable? = null
    private var quickTogglesContent: LinearLayout? = null
    private var crosshairEditorActive = false
    private var crosshairEditRestoreExpandedPanel = false
    private var editingCrosshairStyle = CrosshairStyle()
    private var editorPositionLabel: TextView? = null
    private var crosshairPreviewView: CrosshairDrawView? = null
    private val quickSystemStatusViews = linkedMapOf<String, TextView>()
    private var quickToggleTitleView: TextView? = null
    private var quickToggleBackButton: View? = null
    private var quickToggleSection: String? = null
    private var shortcutContainer: LinearLayout? = null
    private var shortcutDeleteMode = false
    private var wifiStatusText: TextView? = null
    private var bluetoothStatusText: TextView? = null
    private var refreshRateStatusText: TextView? = null
    private var quickSystemBusy = false
    private var macroEditTemporarilyHidden = false
    private var macroRestoreExpandedPanel = false
    private var nexusEditTemporarilyHidden = false
    private var nexusRestoreExpandedPanel = false
    private var sensitivityDraft: SensitivitySettings? = null
    private var sensitivityOverlayActive = false
    private var sensitivityRestoreExpandedPanel = false
    private var sensitivityAdvancedView: SensitivityAdvancedOverlay? = null
    private var gameModeOverlayActive = false
    private var gameModeRestoreExpandedPanel = false
    private var gameModeOverlayView: GameModeOverlay? = null
    private var musicPanelOpen = false
    private var musicPanelRefreshRunnable: Runnable? = null
    private var musicPanelNowPlaying: TextView? = null
    private var musicPanelSubText: TextView? = null
    private var musicPanelPlayPause: TextView? = null
    private var musicPanelRepeatTrack: TextView? = null
    private var musicPanelRepeatPlaylist: TextView? = null
    private var musicPanelVinyl: VinylRecordView? = null
    private var musicPanelTone: MusicToneView? = null
    private var leftFooterControl: View? = null
    private var activeNavPage: String = "crosshair"
    private val navigationButtons = linkedMapOf<String, View>()
    private var modeHexagonView: GameModeHexagonView? = null
    private var modeStatusText: TextView? = null
    private var modeDetailText: TextView? = null
    private val modeChoiceButtons = linkedMapOf<GameModeProfileController.Mode, TextView>()
    @Volatile private var modeApplyPending = false
    private var networkPingValue: TextView? = null
    private var networkJitterValue: TextView? = null
    private var networkLossValue: TextView? = null
    private var networkQualityValue: TextView? = null
    private var networkConnectionValue: TextView? = null
    private var networkDownlinkValue: TextView? = null
    private var networkUplinkValue: TextView? = null
    private var networkProbeButton: TextView? = null
    private var networkProbeInProgress = false
    private var codexBodyText: TextView? = null
    private var codexTypingRunnable: Runnable? = null
    private var codexFullText: String = ""
    private var codexSoundPool: SoundPool? = null
    private var codexSoundId: Int = 0
    private var codexSoundReady: Boolean = false
    private val ioExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "gamesuite-floating-tools").apply { isDaemon = true }
    }
    private val NEON: Int get() = GameSuiteTheme.color(context)
    private val HUD_BG: Int = Color.parseColor("#080B10")
    private val HUD_PANEL: Int = Color.parseColor("#0F141B")
    private val HUD_TILE: Int = Color.parseColor("#111821")
    private val HUD_BORDER: Int = Color.parseColor("#1C2633")
    private val HUD_TEXT: Int = Color.parseColor("#E6EBF2")
    private val HUD_MUTED: Int = Color.parseColor("#7C8799")
    private val HUD_CYAN: Int get() = GameSuiteTheme.color(context)
    private val HUD_INK: Int = Color.parseColor("#04141A")
    private val HUD_TEMP: Int = Color.parseColor("#FBBF24")

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()
    private fun isLandscape(): Boolean = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /**
     * Use the actual safe display rectangle so overlay windows stay clear of status bars,
     * navigation bars and display cutouts. Older Android versions use display metrics.
     */
    private fun safeDisplayBounds(): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val metrics = wm.currentWindowMetrics
                val bounds = Rect(metrics.bounds)
                val insets = metrics.windowInsets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                bounds.inset(insets.left, insets.top, insets.right, insets.bottom)
                if (bounds.width() > 0 && bounds.height() > 0) return bounds
            }
        }
        val dm = context.resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    /** True while another full-screen editor intentionally owns the game screen. */
    private fun isIntentionalOverlayHide(): Boolean =
        macroEditTemporarilyHidden || screenshotInProgress || nexusEditTemporarilyHidden || sensitivityOverlayActive ||
            gameModeOverlayActive || crosshairEditorActive

    /** Publish a thread-safe recovery hint; actual WindowManager work stays on the main thread. */
    private fun notifyRecoveryEligibility() {
        val eligible = !disposed && !isIntentionalOverlayHide() &&
            windows.values.none { it.first.isAttachedToWindow }
        runCatching { onRecoveryEligibilityChanged(eligible) }
    }

    fun show() {
        disposed = false
        if (sensitivityOverlayActive || gameModeOverlayActive || crosshairEditorActive || nexusEditTemporarilyHidden) return
        if (windows.values.any { it.first.isAttachedToWindow }) return
        // A WindowManager detach can leave stale View references in the local map.
        if (windows.isNotEmpty()) {
            removeAllWindows()
            clearPanelReferences()
            expanded = false
            setPanelMonitoringActive(false)
            collapseInProgress = false
            stopPeriodicUpdates()
        }
        registerConfigurationReceiver()
        showEdgeIndicator()
    }

    /** Open the full Floating Panel from an independent overlay such as Reactor Core. */
    fun openPanel() {
        handler.post {
            if (!disposed && !expanded) expandPanel()
        }
    }

    /** Hide every overlay window while the full-screen rewarded-ad Activity is in front. */
    fun hideForPremiumGate() {
        if (disposed || premiumGateHidden) return
        premiumGateHidden = true
        premiumGateRestoreExpanded = expanded
        expanded = false
        setPanelMonitoringActive(false)
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
    }

    /** Restore the panel state that existed before the reward screen was opened. */
    fun restoreAfterPremiumGate() {
        if (disposed || !premiumGateHidden) return
        premiumGateHidden = false
        if (premiumGateRestoreExpanded) expandPanel() else showEdgeIndicator()
        premiumGateRestoreExpanded = false
    }

    /** True only when the panel is unexpectedly absent, not while an editor owns the screen. */
    fun needsUnexpectedRecovery(): Boolean {
        if (disposed || isIntentionalOverlayHide()) return false
        return windows.values.none { it.first.isAttachedToWindow }
    }

    /** Recreate a detached WindowManager handle without disturbing active editors. */
    fun recoverUnexpectedDetach(): Boolean {
        if (!needsUnexpectedRecovery()) return false
        return try {
            show()
            windows.values.any { it.first.isAttachedToWindow }
        } catch (error: Throwable) {
            android.util.Log.w("GameSuiteOverlayRecovery", "Floating panel reattach failed", error)
            false
        }
    }

    private fun registerConfigurationReceiver() {
        if (configurationReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                handler.post {
                    if (isIntentionalOverlayHide()) return@post
                    finishNotesEditing()
                    val wasExpanded = if (crosshairEditorActive) crosshairEditRestoreExpandedPanel else expanded
                    if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false, restoreUi = false)
                    collapseInProgress = false
                    stopPeriodicUpdates()
                    removeAllWindows()
                    expanded = false
                    setPanelMonitoringActive(false)
                    clearPanelReferences()
                    if (wasExpanded) expandPanel() else showEdgeIndicator()
                }
            }
        }
        configurationReceiver = receiver
        val filter = IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
        } catch (_: Exception) {
            configurationReceiver = null
        }
    }

    private fun unregisterConfigurationReceiver() {
        val receiver = configurationReceiver ?: return
        try { context.unregisterReceiver(receiver) } catch (_: Exception) { }
        configurationReceiver = null
    }

    private fun clearPanelReferences() {
        temperatureValueText = null
        fpsValueText = null
        clockValueText = null
        verticalBrightnessSlider = null
        verticalVolumeSlider = null
        volumePercentText = null
        brightnessPercentText = null
        fpsReadInProgress = false
        metricsReadInProgress = false
        lastFpsReadAt = 0L
        stopwatchText = null
        gameTimerText = null
        notesEdit = null
        volumeSeek = null
        brightnessSeek = null
        brightnessLabel = null
        toggleLabels.clear()
        advancedContent = null
        advancedTitle = null
        quickTogglesContent = null
        quickToggleTitleView = null
        quickToggleBackButton = null
        quickToggleSection = null
        editorPositionLabel = null
        shortcutContainer = null
        shortcutDeleteMode = false
        wifiStatusText = null
        bluetoothStatusText = null
        quickSystemStatusViews.clear()
        refreshRateStatusText = null
        quickSystemBusy = false
        sensitivityDraft = null
        leftFooterControl = null
        navigationButtons.clear()
        modeHexagonView = null
        modeStatusText = null
        modeDetailText = null
        modeChoiceButtons.clear()
        leftModeChoiceButtons.clear()
        coreEngineGaugeView = null
        quickToggleGrid = null
        lastReportedFps = null
        lastTelemetrySnapshot = null
        metricsReadToken++
        fpsReadToken++
        modeApplyPending = false
        networkPingValue = null
        networkJitterValue = null
        networkLossValue = null
        networkQualityValue = null
        networkConnectionValue = null
        networkDownlinkValue = null
        networkUplinkValue = null
        networkProbeButton = null
        networkProbeInProgress = false
        stopCodexTyping()
        codexBodyText = null
    }

    private fun overlayParams(
        width: Int,
        height: Int,
        gravity: Int,
        x: Int = 0,
        y: Int = 0,
        extraFlags: Int = 0
    ) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or extraFlags,
        PixelFormat.TRANSLUCENT
    ).apply {
        this.gravity = gravity
        this.x = x
        this.y = y
    }

    private fun addWindow(key: String, view: View, lp: WindowManager.LayoutParams): Boolean {
        return try {
            // Set the initial state before attaching to WindowManager to avoid a one-frame flash.
            // The reveal is started exactly once after every panel window has been placed.
            if (key != "indicator") {
                view.alpha = 0f
                view.scaleX = if (key == "crosshair_editor") 1f else 0.982f
                view.scaleY = if (key == "crosshair_editor") 1f else 0.982f
                view.translationY = when (key) {
                    "header", "middle" -> -dp(18).toFloat()
                    "bottom" -> dp(18).toFloat()
                    "crosshair_editor" -> 0f
                    else -> 0f
                }
                view.translationX = when (key) {
                    "left" -> -dp(24).toFloat()
                    "quick" -> dp(24).toFloat()
                    else -> 0f
                }
            }
            applyMmorpgTypeface(view)
            // Keep the game/app surface sharp; no blur-behind slices or software rendering.
            wm.addView(view, lp)
            windows[key] = view to lp
            notifyRecoveryEligibility()
            true
        } catch (e: Exception) {
            notifyRecoveryEligibility()
            Toast.makeText(context, "Floating Panel gagal dibuka: ${e.message ?: "overlay tidak tersedia"}", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun removeWindow(key: String) {
        val entry = windows.remove(key) ?: return
        notifyRecoveryEligibility()
        entry.first.animate().cancel()
        try { wm.removeView(entry.first) } catch (_: Exception) { }
    }

    private fun removeAllWindows() {
        windows.keys.toList().forEach { removeWindow(it) }
    }

    /** Closed state uses a slim Blade Energy grip; its larger frame remains the touch target. */
    private fun showEdgeIndicator() {
        val side = prefs.getString("edge_side", "right") ?: "right"
        val dm = context.resources.displayMetrics
        val screenHeightDp = (dm.heightPixels / dm.density).toInt()
        val savedYDp = prefs.getInt("edge_y_dp", screenHeightDp / 2)
        val y = dp(savedYDp.coerceIn(56, (screenHeightDp - 112).coerceAtLeast(56)))

        val touchFrame = FrameLayout(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "CubeReactor edge handle. Swipe inward or tap to open the Floating Panel."
        }
        val blade = BladeEnergyHandleView(context, side).apply {
            contentDescription = "Open CubeReactor Floating Panel"
            isFocusable = false
        }
        touchFrame.addView(blade, FrameLayout.LayoutParams(dp(28), dp(104), Gravity.CENTER))

        val gravity = Gravity.TOP or (if (side == "left") Gravity.START else Gravity.END)
        val lp = overlayParams(dp(30), dp(112), gravity, y = y)
        addWindow("indicator", touchFrame, lp)

        var downX = 0f
        var downY = 0f
        var movedVertically = false
        var openInward = false
        var flipSide = false
        touchFrame.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    blade.isPressed = true
                    movedVertically = false
                    openInward = false
                    flipSide = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    val threshold = dp(24)
                    if (abs(dx) > threshold && abs(dx) > abs(dy) * 1.15f) {
                        openInward = if (side == "right") dx < 0 else dx > 0
                        flipSide = !openInward
                    } else if (abs(dy) > dp(12) && abs(dy) > abs(dx)) {
                        movedVertically = true
                        lp.y = (y + dy.toInt()).coerceIn(dp(56), (dm.heightPixels - dp(112)).coerceAtLeast(dp(56)))
                        try { wm.updateViewLayout(touchFrame, lp) } catch (_: Exception) { }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    blade.isPressed = false
                    if (openInward || (!movedVertically && !flipSide)) {
                        expandPanel()
                    } else if (flipSide) {
                        prefs.edit().putString("edge_side", if (side == "right") "left" else "right").apply()
                        prefs.edit().putInt("edge_y_dp", (lp.y / context.resources.displayMetrics.density).toInt()).apply()
                        removeWindow("indicator")
                        showEdgeIndicator()
                    } else {
                        prefs.edit().putInt("edge_y_dp", (lp.y / context.resources.displayMetrics.density).toInt()).apply()
                    }
                    true
                }
                else -> true
            }
        }
    }

    private fun expandPanel() {
        if (expanded) return
        removeWindow("indicator")
        expanded = true
        val density = context.resources.displayMetrics.density.coerceAtLeast(0.1f)
        val safe = safeDisplayBounds()
        val left = (safe.left / density).toInt()
        val top = (safe.top / density).toInt()
        val width = (safe.width() / density).toInt().coerceAtLeast(180)
        val height = (safe.height() / density).toInt().coerceAtLeast(200)
        val dockH = 48
        val panelX = left + 8
        val panelW = (width - 16).coerceAtLeast(1)
        val bodyY = top + 5
        val bodyH = (height - 5 - 7 - dockH - 6).coerceAtLeast(1)
        val deckGap = 7
        val leftW = ((panelW - deckGap * 2) * 0.255f).toInt().coerceAtLeast(1)
        val middleW = ((panelW - deckGap * 2) * 0.455f).toInt().coerceAtLeast(1)
        val quickW = (panelW - deckGap * 2 - leftW - middleW).coerceAtLeast(1)
        val middleX = panelX + leftW + deckGap
        val quickX = middleX + middleW + deckGap
        val dockY = bodyY + bodyH + 7

        val leftDeck = buildLeftDeck()
        val middleDeck = buildMainContentPanel()
        val quickDeck = buildQuickTogglesDeck()
        val dock = buildBottomControls()
        val leftLp = overlayParams(dp(leftW), dp(bodyH), Gravity.TOP or Gravity.START, x = dp(panelX), y = dp(bodyY))
        val middleLp = overlayParams(dp(middleW), dp(bodyH), Gravity.TOP or Gravity.START, x = dp(middleX), y = dp(bodyY))
        val quickLp = overlayParams(dp(quickW), dp(bodyH), Gravity.TOP or Gravity.START, x = dp(quickX), y = dp(bodyY))
        val dockLp = overlayParams(dp(panelW), dp(dockH), Gravity.TOP or Gravity.START, x = dp(panelX), y = dp(dockY))
        val leftOk = addWindow("left", leftDeck, leftLp)
        val middleOk = addWindow("middle", middleDeck, middleLp)
        val quickOk = addWindow("quick", quickDeck, quickLp)
        val dockOk = addWindow("bottom", dock, dockLp)
        if (!leftOk || !middleOk || !quickOk || !dockOk) {
            removeAllWindows()
            expanded = false
            setPanelMonitoringActive(false)
            clearPanelReferences()
            showEdgeIndicator()
            return
        }
        setPanelMonitoringActive(true)
        listOf("left", "middle", "quick", "bottom").forEach { key ->
            windows[key]?.first?.let { view ->
                view.animate().cancel()
                view.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .translationX(0f).translationY(0f)
                    .setStartDelay(0L).setDuration(430L)
                    .setInterpolator(DecelerateInterpolator(1.65f)).start()
            }
        }
        refreshAll()
        startPeriodicUpdates()
    }

    private fun collapsePanel() {
        if (!expanded || collapseInProgress) return
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false, restoreUi = false)
        finishNotesEditing()
        expanded = false
        setPanelMonitoringActive(false)
        collapseInProgress = true
        stopPeriodicUpdates()
        val panelEntries = windows.filterKeys { it != "indicator" }.toList()
        if (panelEntries.isEmpty()) {
            collapseInProgress = false
            clearPanelReferences()
            showEdgeIndicator()
            return
        }
        var remaining = panelEntries.size
        panelEntries.forEach { (key, entry) ->
            entry.first.animate().cancel()
            val exitX = when (key) {
                "left" -> -dp(24).toFloat()
                "quick" -> dp(24).toFloat()
                else -> 0f
            }
            val exitY = when (key) {
                "header", "middle" -> -dp(18).toFloat()
                "bottom" -> dp(18).toFloat()
                else -> 0f
            }
            entry.first.animate()
                .alpha(0f).scaleX(0.988f).scaleY(0.988f)
                .translationX(exitX).translationY(exitY)
                .setDuration(300L)
                .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                .withEndAction {
                    removeWindow(key)
                    remaining -= 1
                    if (remaining == 0 && collapseInProgress) {
                        collapseInProgress = false
                        clearPanelReferences()
                        showEdgeIndicator()
                    }
                }.start()
        }
    }

    private fun buildHeader(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(1), dp(12), dp(1))
            background = HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
        }
        val identity = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        identity.addView(ImageView(context).apply {
            setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "CubeReactor bolt mark"
        }, LinearLayout.LayoutParams(dp(25), dp(25)).apply { rightMargin = dp(8) })
        identity.addView(TextView(context).apply {
            text = "CubeReactor"
            textSize = 16f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_TEXT)
            tag = "hud-heading"
            contentDescription = "CubeReactor"
        }, LinearLayout.LayoutParams(-2, dp(36)))
        val live = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(5), 0)
        }
        val dot = View(context).apply {
            background = rounded(HUD_CYAN, dp(4).toFloat())
            contentDescription = "Live status"
        }
        live.addView(dot, LinearLayout.LayoutParams(dp(6), dp(6)).apply { rightMargin = dp(5) })
        live.addView(TextView(context).apply {
            text = "LIVE"
            textSize = 11f
            letterSpacing = 0.20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_CYAN)
            tag = "hud-label"
        })
        identity.addView(live)
        root.addView(identity, LinearLayout.LayoutParams(-1, -1))
        return root
    }

    private fun headerDivider(): View = View(context).apply {
        setBackgroundColor(Color.argb(54, 255, 255, 255))
    }

    private fun telemetrySegment(
        icon: String,
        label: String,
        initialValue: String,
        accent: Int
    ): Pair<View, TextView> {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), 0, dp(5), 0)
            background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(8))
        }
        val rail = View(context).apply {
            background = rounded(accent, dp(2).toFloat())
            alpha = 0.92f
        }
        card.addView(rail, LinearLayout.LayoutParams(dp(2), dp(14)).apply {
            rightMargin = dp(5)
        })
        val iconKind = when (icon.uppercase()) {
            "CPU", "RAM" -> "device"
            "BAT", "TEMP", "THERMAL" -> "thermal"
            "FPS", "DISPLAY", "HZ" -> "monitor"
            "NET", "WIFI" -> "net"
            else -> "info"
        }
        card.addView(
            HudLineIconView(context, iconKind, accent),
            LinearLayout.LayoutParams(dp(17), dp(20))
        )
        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), 0, 0, 0)
        }
        textColumn.addView(TextView(context).apply {
            text = label
            textSize = 6.4f
            letterSpacing = 0.09f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(132, 148, 173))
            maxLines = 1
        })
        val valueView = TextView(context).apply {
            text = initialValue
            textSize = 9.8f
            letterSpacing = 0.015f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(246, 248, 253))
            maxLines = 1
            setShadowLayer(dp(2).toFloat(), 0f, 0f, Color.argb(52, 205, 224, 255))
        }
        textColumn.addView(valueView)
        card.addView(textColumn, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f))
        return card to valueView
    }

    private fun buildVerticalControl(brightness: Boolean): View {
        val current = if (brightness) (BrightnessController.getCurrent(context) ?: 0).coerceIn(0, 255)
            else VolumeController.getCurrent(context, VolumeController.Stream.MEDIA).coerceIn(0, VolumeController.getMax(context, VolumeController.Stream.MEDIA).coerceAtLeast(1))
        val maximum = if (brightness) 255 else VolumeController.getMax(context, VolumeController.Stream.MEDIA).coerceAtLeast(1)
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(8), dp(5), dp(8))
            background = panelBackground(28)
            elevation = dp(15).toFloat()
        }
        shell.addView(
            HudLineIconView(context, if (brightness) "sun" else "volume", Color.WHITE),
            LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(38))
        )
        val slider = NeonVerticalSliderView(context, GameSuiteTheme.color(context), current, maximum) { value ->
            if (brightness) {
                if (!BrightnessController.isGranted(context)) {
                    showMessage("Izinkan WRITE_SETTINGS untuk mengubah brightness")
                    openWriteSettings()
                } else {
                    if (BrightnessController.setCurrent(context, value)) {
                        brightnessSeek?.progress = value
                        brightnessPercentText?.text = "${(value * 100f / 255f).toInt()}%"
                    } else showMessage("Android menolak perubahan brightness. Periksa izin Modify system settings.")
                }
            } else {
                if (VolumeController.setVolume(context, VolumeController.Stream.MEDIA, value)) {
                    volumeSeek?.progress = value
                    val maxVolume = VolumeController.getMax(context, VolumeController.Stream.MEDIA).coerceAtLeast(1)
                    volumePercentText?.text = "${(value * 100f / maxVolume).toInt()}%"
                } else showMessage("Volume gagal diubah")
            }
        }.apply {
            isEnabled = !brightness || BrightnessController.isGranted(context)
            contentDescription = if (brightness) "System brightness" else "Media volume"
        }
        if (brightness) verticalBrightnessSlider = slider else verticalVolumeSlider = slider
        shell.addView(slider, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(5); bottomMargin = dp(5)
        })
        shell.addView(
            HudLineIconView(context, if (brightness) "sun" else "volume", Color.rgb(197, 197, 205)),
            LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(30))
        )
        return shell
    }

    private fun headerButton(label: String, action: () -> Unit): View = FrameLayout(context).apply {
        background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(10))
        isClickable = true
        isFocusable = true
        contentDescription = when (label) {
            "gear" -> "Open settings"
            "minimize" -> "Minimize Floating Panel"
            "collapse" -> "Hide Floating Panel. The edge handle stays available."
            "back" -> "Back to Quick Toggle choices"
            else -> "Close"
        }
        val kind = when (label) {
            "gear" -> "gear"
            "minimize" -> "minimize"
            "back" -> "chevron-left"
            "collapse" -> if ((prefs.getString("edge_side", "right") ?: "right") == "left") {
                "chevron-left"
            } else {
                "chevron-right"
            }
            else -> "close"
        }
        addView(HudLineIconView(context, kind, HUD_TEXT), FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
        setOnClickListener { animateTapFeedback(this); action() }
    }

    private fun loadShortcutPackages(): MutableList<String> {
        val saved = prefs.getStringSet("app_shortcuts", null)
        val defaults = listOf("com.whatsapp", "com.instagram.android")
        val packages = (saved?.toList() ?: defaults.filter { packageInstalled(it) }).distinct().toMutableList()
        return packages.filter { packageInstalled(it) }.toMutableList()
    }

    private fun packageInstalled(packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0)
        true
    } catch (_: Exception) { false }

    private fun saveShortcutPackages(packages: List<String>) {
        prefs.edit().putStringSet("app_shortcuts", packages.toSet()).apply()
    }

    private fun refreshShortcutBar() {
        val row = shortcutContainer ?: return
        row.removeAllViews()
        val packages = loadShortcutPackages()
        packages.forEach { packageName ->
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(3), dp(3), dp(3), dp(3))
                background = if (shortcutDeleteMode) rounded(Color.parseColor("#88401828"), dp(7).toFloat()) else cardBackground()
                isClickable = true
                isFocusable = true
                minimumHeight = dp(54)
                setOnClickListener {
                    animateTapFeedback(this)
                    if (shortcutDeleteMode) {
                        val updated = loadShortcutPackages().filterNot { it == packageName }
                        saveShortcutPackages(updated)
                        shortcutDeleteMode = false
                        refreshShortcutBar()
                        showMessage("Shortcut dihapus")
                    } else {
                        launchShortcutPopup(packageName)
                    }
                }
                setOnLongClickListener {
                    shortcutDeleteMode = !shortcutDeleteMode
                    refreshShortcutBar()
                    showMessage(if (shortcutDeleteMode) "Pilih shortcut untuk menghapusnya" else "Mode hapus ditutup")
                    true
                }
            }
            val icon = ImageView(context).apply {
                try { setImageDrawable(context.packageManager.getApplicationIcon(packageName)) }
                catch (_: Exception) { setImageResource(android.R.drawable.sym_def_app_icon) }
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            icon.isClickable = false
            icon.isFocusable = false
            tile.addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)))
            val label = try {
                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(packageName, 0)).toString()
            } catch (_: Exception) { packageName.substringAfterLast('.') }
            tile.addView(TextView(context).apply {
                text = if (shortcutDeleteMode) "− $label" else label
                textSize = 8f
                setTextColor(if (shortcutDeleteMode) Color.rgb(255, 110, 130) else Color.WHITE)
                maxLines = 1
                gravity = Gravity.CENTER
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(dp(64), dp(14)))
            row.addView(tile, LinearLayout.LayoutParams(dp(72), dp(58)).apply { rightMargin = dp(5) })
        }

        val addTile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = cardBackground()
            isClickable = true
            isFocusable = true
            minimumHeight = dp(54)
            contentDescription = if (shortcutDeleteMode) "Close shortcut removal mode" else "Add installed app shortcut"
            setOnClickListener {
                animateTapFeedback(this)
                if (shortcutDeleteMode) {
                    shortcutDeleteMode = false
                    refreshShortcutBar()
                } else {
                    openShortcutPicker()
                }
            }
        }
        addTile.addView(TextView(context).apply {
            text = if (shortcutDeleteMode) "✓" else "+"
            textSize = 23f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_CYAN)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(24), dp(24)))
        addTile.addView(TextView(context).apply {
            text = if (shortcutDeleteMode) "DONE" else "ADD APP"
            textSize = 7f
            letterSpacing = 0.04f
            setTextColor(HUD_MUTED)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(64), dp(14)))
        row.addView(addTile, LinearLayout.LayoutParams(dp(72), dp(58)))
    }

    private fun openShortcutPicker() {
        if (!expanded) return
        removeWindow("shortcut_picker")
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = panelBackground(18)
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(context).apply {
            text = "ADD APP SHORTCUT"
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON)
            tag = "gs-accent"
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        titleRow.addView(smallActionButton("CLOSE") { removeWindow("shortcut_picker") },
            LinearLayout.LayoutParams(dp(62), dp(34)))
        panel.addView(titleRow)

        val loading = smallLabel("Memuat aplikasi terinstal…")
        panel.addView(loading)
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = true }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        panel.addView(scroll, LinearLayout.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val dm = context.resources.displayMetrics
        val attached = addWindow("shortcut_picker", panel, overlayParams(
            (dm.widthPixels - dp(44)).coerceAtLeast(dp(250)),
            (dm.heightPixels - dp(150)).coerceAtLeast(dp(250)),
            Gravity.CENTER
        ))
        if (!attached) {
            showMessage("Pemilih aplikasi gagal dibuka")
            return
        }

        // Discover packages and load icons off the UI thread so the picker appears immediately.
        ioExecutor.execute {
            val installed: List<Triple<String, String, Drawable>> = try {
                val pm = context.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
                    .distinctBy { it.activityInfo.packageName }
                    .filter { it.activityInfo.packageName != context.packageName }
                    .mapNotNull { info ->
                        val packageName = info.activityInfo.packageName
                        try {
                            Triple(packageName, info.loadLabel(pm).toString(), info.loadIcon(pm))
                        } catch (_: Exception) {
                            null
                        }
                    }
                    .sortedBy { it.second.lowercase(Locale.getDefault()) }
            } catch (_: Exception) {
                emptyList()
            }

            handler.post {
                if (!expanded || windows["shortcut_picker"]?.first !== panel) return@post
                list.removeAllViews()
                loading.text = if (installed.isEmpty()) {
                    "Tidak ada aplikasi yang bisa diluncurkan."
                } else {
                    "${installed.size} APLIKASI TERINSTAL · PILIH UNTUK MENAMBAHKAN"
                }

                installed.forEach { (pkg, label, appIcon) ->
                    val alreadyAdded = pkg in loadShortcutPackages()
                    val appRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(8), dp(7), dp(8), dp(7))
                        background = cardBackground()
                        isClickable = true
                        isFocusable = true
                        contentDescription = "$label app shortcut"
                        setOnClickListener {
                            animateTapFeedback(this)
                            val current = loadShortcutPackages()
                            when {
                                pkg in current -> showMessage("Aplikasi sudah ada di shortcut")
                                current.size >= 8 -> showMessage("Slot shortcut penuh. Hapus satu aplikasi terlebih dahulu.")
                                else -> {
                                    saveShortcutPackages(current + pkg)
                                    shortcutDeleteMode = false
                                    refreshShortcutBar()
                                    removeWindow("shortcut_picker")
                                    showMessage("Shortcut $label ditambahkan")
                                }
                            }
                        }
                    }
                    appRow.addView(ImageView(context).apply {
                        setImageDrawable(appIcon)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }, LinearLayout.LayoutParams(dp(30), dp(30)))
                    appRow.addView(TextView(context).apply {
                        text = label
                        textSize = 11f
                        setTextColor(Color.WHITE)
                        setPadding(dp(10), 0, 0, 0)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, dp(34), 1f))
                    appRow.addView(TextView(context).apply {
                        text = if (alreadyAdded) "ADDED" else "+"
                        textSize = 10f
                        setTextColor(if (alreadyAdded) HUD_MUTED else NEON)
                    })
                    list.addView(appRow, LinearLayout.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) })
                }
            }
        }
    }

    private fun launchShortcutPopup(packageName: String) {
        if (!packageInstalled(packageName)) {
            showMessage("Aplikasi tidak ditemukan")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            showMessage("Jendela floating memerlukan Android 7.0 atau lebih baru")
            return
        }

        val pm = context.packageManager
        // ActivityOptions launch bounds are ignored when Android does not expose
        // freeform window management. Do not silently turn a floating shortcut
        // into a normal fullscreen launch on unsupported devices.
        if (!pm.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)) {
            showMessage("Freeform tidak didukung oleh fitur sistem perangkat; aplikasi tidak dibuka fullscreen.")
            return
        }

        val launchIntent = pm.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            showMessage("Aplikasi tidak punya launcher activity")
            return
        }

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            // Public Android API only: request a smaller freeform window.
            // The final window mode and placement remain controlled by Android/ROM.
            val metrics = context.resources.displayMetrics
            val screenWidth = metrics.widthPixels.coerceAtLeast(1)
            val screenHeight = metrics.heightPixels.coerceAtLeast(1)
            val landscape = screenWidth >= screenHeight
            val targetWidth = (screenWidth * if (landscape) 0.62f else 0.76f)
                .toInt().coerceIn(1, screenWidth)
            val targetHeight = (screenHeight * if (landscape) 0.72f else 0.62f)
                .toInt().coerceIn(1, screenHeight)
            val left = (screenWidth - targetWidth) / 2
            val top = (screenHeight - targetHeight) / 2
            val bounds = Rect(left, top, left + targetWidth, top + targetHeight)
            val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
            context.startActivity(launchIntent, options.toBundle())
            showMessage("Permintaan floating dikirim · hasil akhir ditentukan Android/ROM")
        } catch (error: Exception) {
            showMessage("Gagal meminta jendela floating: ${error.message ?: "perangkat tidak mendukung"}")
        }
    }

    private fun buildLeftDeck(): LinearLayout {
        val deck = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(9))
            background = HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(context).apply {
            text = "CORE ENGINE"
            textSize = 11f
            letterSpacing = 0.17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_MUTED)
            tag = "hud-label"
        }, LinearLayout.LayoutParams(0, dp(24), 1f))
        val live = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val engineMode = GameModeProfileController.pendingMode(context) ?: GameModeProfileController.currentMode(context)
        val engineColor = modeDisplayColor(engineMode)
        live.addView(View(context).apply {
            background = rounded(engineColor, dp(4).toFloat())
            contentDescription = if (engineMode == GameModeProfileController.Mode.BALANCED) "Core Engine standby" else "Core Engine live"
        }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { rightMargin = dp(5) })
        live.addView(TextView(context).apply {
            text = if (GameModeProfileController.pendingMode(context) != null) "REPAIR" else if (engineMode == GameModeProfileController.Mode.BALANCED) "STANDBY" else "LIVE"
            textSize = 8f
            letterSpacing = 0.16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(engineColor)
            tag = "hud-label"
        })
        top.addView(live)
        deck.addView(top)

        val cpuGauge = HudCpuGaugeView(context).apply {
            setAccent(GameSuiteTheme.color(context))
            minimumHeight = dp(48)
            contentDescription = "Core Engine CPU load gauge"
        }
        coreEngineGaugeView = cpuGauge
        deck.addView(cpuGauge, LinearLayout.LayoutParams(-1, 0, 1.15f))

        val stats = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun stat(label: String, initial: String, accent: Int): Pair<View, TextView> {
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(2), dp(2), dp(2))
                background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(8))
            }
            val value = TextView(context).apply {
                text = initial
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(accent)
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
            }
            box.addView(value)
            box.addView(TextView(context).apply {
                text = label
                textSize = 8f
                letterSpacing = 0.13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(HUD_MUTED)
                gravity = Gravity.CENTER
            })
            return box to value
        }
        val temp = stat("SUHU", "—°", HUD_TEMP)
        temperatureValueText = temp.second
        stats.addView(temp.first, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(4) })
        val fps = stat("FPS", "—", HUD_TEXT)
        fpsValueText = fps.second
        stats.addView(fps.first, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(4) })
        val time = stat("SESI", "--:--", HUD_TEXT)
        clockValueText = time.second
        stats.addView(time.first, LinearLayout.LayoutParams(0, dp(38), 1f))
        deck.addView(stats, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(3) })

        val active = GameModeProfileController.currentMode(context)
        val modeHexagon = GameModeHexagonView(context, active).apply {
            minimumHeight = dp(48)
            contentDescription = "Six-axis Core Engine mode visualization"
        }
        modeHexagonView = modeHexagon
        deck.addView(modeHexagon, LinearLayout.LayoutParams(-1, 0, 1f))
        val pendingMode = GameModeProfileController.pendingMode(context)
        modeStatusText = TextView(context).apply {
            text = pendingMode?.let { "RECOVERY PENDING  ·  " + it.title.uppercase(Locale.getDefault()) }
                ?: (if (active == GameModeProfileController.Mode.BALANCED) "STANDBY  ·  " else "ACTIVE  ·  ") + active.title.uppercase(Locale.getDefault())
            textSize = 8f
            letterSpacing = 0.10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(modeDisplayColor(active))
            gravity = Gravity.CENTER
            setPadding(0, dp(1), 0, dp(2))
            includeFontPadding = false
        }
        deck.addView(modeStatusText, LinearLayout.LayoutParams(-1, dp(17)))

        deck.addView(TextView(context).apply {
            text = "ENGINE PROFILES"
            textSize = 8f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_MUTED)
            tag = "hud-label"
            setPadding(0, dp(1), 0, dp(1))
        }, LinearLayout.LayoutParams(-1, dp(15)))
        val modes = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        leftModeChoiceButtons.clear()
        val orderedModes = listOf(
            GameModeProfileController.Mode.PERFORMANCE,
            GameModeProfileController.Mode.BALANCED,
            GameModeProfileController.Mode.BATTERY_SAVER
        )
        orderedModes.forEach { mode ->
            val label = when (mode) {
                GameModeProfileController.Mode.PERFORMANCE -> "SINGULARITY"
                GameModeProfileController.Mode.BALANCED -> "BALANCED"
                GameModeProfileController.Mode.BATTERY_SAVER -> "SAVER"
            }
            val chip = TextView(context).apply {
                text = label
                textSize = 8.2f
                letterSpacing = 0.015f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                minimumHeight = dp(32)
                setPadding(dp(1), 0, dp(1), 0)
                isClickable = true
                isFocusable = true
                contentDescription = label + " performance profile"
                setOnClickListener { applyInlineGameMode(mode) }
            }
            leftModeChoiceButtons[mode] = chip
            modes.addView(chip, LinearLayout.LayoutParams(0, dp(32), 1f).apply {
                if (mode != orderedModes.last()) rightMargin = dp(4)
            })
        }
        deck.addView(modes, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(2) })
        refreshLeftModeButtons(active)
        return deck
    }

    private fun buildQuickTogglesDeck(): LinearLayout {
        toggleLabels.clear()
        val deck = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(9))
            background = HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
        }
        val quickHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "QUICK TOGGLE"
            textSize = 11f
            letterSpacing = 0.20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_CYAN)
            tag = "hud-label"
            gravity = Gravity.CENTER_VERTICAL
        }
        quickToggleTitleView = title
        quickHeader.addView(title, LinearLayout.LayoutParams(0, dp(28), 1f))

        val backButton = headerButton("back") { showQuickToggleSection(null) }.apply {
            visibility = View.GONE
        }
        quickToggleBackButton = backButton
        quickHeader.addView(backButton, LinearLayout.LayoutParams(dp(34), dp(34)).apply {
            rightMargin = dp(4)
        })
        quickHeader.addView(headerButton("collapse") {
            collapsePanel()
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        deck.addView(quickHeader, LinearLayout.LayoutParams(-1, dp(44)))

        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        quickTogglesContent = content
        scroll.addView(content)
        deck.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })
        showQuickToggleSection(null)

        deck.addView(buildVolumeControl(), LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(5) })
        deck.addView(buildBrightnessControl(), LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(2) })
        return deck
    }

    private fun showQuickToggleSection(section: String?) {
        quickToggleSection = section?.takeIf { it == "system" || it == "shortcut" }
        quickToggleTitleView?.text = when (quickToggleSection) {
            "system" -> "SYSTEM"
            "shortcut" -> "SHORTCUT"
            else -> "QUICK TOGGLE"
        }
        quickToggleBackButton?.visibility = if (quickToggleSection == null) View.GONE else View.VISIBLE

        val content = quickTogglesContent ?: return
        content.removeAllViews()
        toggleLabels.clear()
        quickToggleGrid = null
        when (quickToggleSection) {
            "system" -> buildQuickToggles(content)
            "shortcut" -> buildShortcutQuickSection(content)
            else -> buildQuickToggleChooser(content)
        }
    }

    private fun buildQuickToggleChooser(content: LinearLayout) {
        content.addView(sectionLabel("CHOOSE QUICK ACCESS"))
        content.addView(hudShortcutCard(
            "tools",
            "Shortcut",
            "WhatsApp · Instagram · installed apps"
        ) {
            showQuickToggleSection("shortcut")
        }, LinearLayout.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(9) })
        content.addView(hudShortcutCard(
            "gear",
            "System",
            "Monitor · Nexus · Sensitivity · game controls"
        ) {
            showQuickToggleSection("system")
        }, LinearLayout.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        ))
    }

    private fun buildShortcutQuickSection(content: LinearLayout) {
        content.addView(sectionLabel("APP SHORTCUTS"))
        content.addView(smallLabel("Tap an app to request a floating window. Hold an app icon to enter remove mode."))
        val horizontalScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        shortcutContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        horizontalScroll.addView(shortcutContainer)
        content.addView(horizontalScroll, LinearLayout.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, dp(70)
        ).apply { topMargin = dp(7) })
        refreshShortcutBar()
        content.addView(smallLabel("ADD APP lists installed launcher apps. Fullscreen fallback is disabled."))
    }

    private fun buildNavigationRail(): LinearLayout {
        // Retained compatibility builder; the active HUD B layout uses buildBottomControls().
        val rail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(7), dp(4), dp(7))
            background = panelBackground(14)
        }
        val items = listOf(
            Triple("crosshair", "aim", "AIM"),
            Triple("network", "net", "NET"),
            Triple("tools", "wrench", "TOOLS"),
            Triple("information", "info", "INFO")
        )
        items.forEach { (key, kind, caption) ->
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = caption
                setOnClickListener { showNavigationPage(key, playSound = key == "information") }
            }
            tile.addView(HudLineIconView(context, kind, HUD_MUTED),
                LinearLayout.LayoutParams(dp(22), dp(22)))
            tile.addView(TextView(context).apply {
                text = caption
                textSize = 7f
                letterSpacing = 0.12f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(HUD_MUTED)
            }, LinearLayout.LayoutParams(-1, dp(16)))
            navigationButtons[key] = tile
            rail.addView(tile, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        return rail
    }    private fun buildMainContentPanel(): LinearLayout {
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(9))
            background = HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
        }
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        advancedTitle = TextView(context).apply {
            textSize = 22f
            letterSpacing = 0.12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_TEXT)
            tag = "hud-heading"
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        heading.addView(advancedTitle, LinearLayout.LayoutParams(0, dp(32), 1f))
        heading.addView(TextView(context).apply {
            text = "OVERLAY"
            textSize = 10f
            letterSpacing = 0.20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_MUTED)
            tag = "hud-label"
        })
        shell.addView(heading, LinearLayout.LayoutParams(-1, dp(34)))
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, dp(2), 0, dp(3))
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(5))
        }
        advancedContent = content
        scroll.addView(content, android.view.ViewGroup.LayoutParams(-1, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        showNavigationPage(activeNavPage, playSound = false)
        return shell
    }

    private fun buildBottomControls(): LinearLayout {
        val dock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(2), dp(7), dp(2))
            background = HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
        }
        navigationButtons.clear()
        val tabs = listOf(
            Triple("crosshair", "AIM", "aim"),
            Triple("network", "NET", "net"),
            Triple("tools", "TOOLS", "wrench"),
            Triple("information", "INFO", "info")
        )
        tabs.forEach { (key, label, iconKind) ->
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = dp(44)
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener { showNavigationPage(key, playSound = key == "information") }
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                tag = "hud-tab-row"
            }
            row.addView(HudLineIconView(context, iconKind, HUD_MUTED), LinearLayout.LayoutParams(dp(19), dp(19)).apply {
                rightMargin = dp(6)
            })
            row.addView(TextView(context).apply {
                text = label
                textSize = 13f
                letterSpacing = 0.13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(HUD_MUTED)
                gravity = Gravity.CENTER_VERTICAL
            })
            item.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
            item.addView(View(context).apply {
                tag = "hud-tab-indicator"
                setBackgroundColor(Color.TRANSPARENT)
            }, LinearLayout.LayoutParams(-1, dp(2)))
            navigationButtons[key] = item
            dock.addView(item, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
        refreshNavigationSelection()
        return dock
    }

    private fun refreshNavigationSelection() {
        navigationButtons.forEach { (key, view) ->
            val selected = key == activeNavPage
            view.background = null
            view.alpha = if (selected) 1f else 0.78f
            fun tintTree(child: View) {
                when (child) {
                    is TextView -> child.setTextColor(if (selected) HUD_CYAN else HUD_MUTED)
                    is HudLineIconView -> child.setTint(if (selected) HUD_CYAN else HUD_MUTED)
                }
                if (child.tag == "hud-tab-indicator") {
                    child.setBackgroundColor(if (selected) HUD_CYAN else Color.TRANSPARENT)
                }
                if (child is android.view.ViewGroup) {
                    for (index in 0 until child.childCount) tintTree(child.getChildAt(index))
                }
            }
            tintTree(view)
        }
    }

    private fun showNavigationPage(page: String, playSound: Boolean = true) {
        if (playSound && page=="information") playCodexSfx()
        activeNavPage=page
        refreshNavigationSelection()
        stopCodexTyping()
        stopMusicPanelRefresh()
        finishNotesEditing()
        val content=advancedContent ?: return
        content.removeAllViews()
        advancedTitle?.text = when (page) {
            "crosshair" -> "CROSSHAIR SYSTEM"
            "network" -> "NETWORK INTELLIGENCE"
            "tools" -> "ADVANCED TOOLS"
            else -> "CubeReactor CODEX"
        }
        when(page) {
            "crosshair" -> renderCrosshairHome(content)
            "network" -> renderNetworkPanel(content)
            "tools" -> buildAdvancedTools(content)
            else -> renderInformationIndex(content)
        }
        applyMmorpgTypeface(content)
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(150L)
            .setInterpolator(DecelerateInterpolator(1.35f)).start()
    }

    private fun renderCrosshairHome(content: LinearLayout) {
        addUtilityIdentity(content, "CROSSHAIR SYSTEM")
        val preview = FrameLayout(context).apply {
            background = HudCutCornerDrawable(Color.parseColor("#0B1218"), Color.parseColor("#1F3A46"), dp(14), dashed = true)
            contentDescription = "Preview crosshair saat ini"
        }
        preview.addView(CrosshairPreviewView(context) { currentCrosshairStyle() },
            FrameLayout.LayoutParams(-1, -1))
        content.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            bottomMargin = dp(9)
        })
        val cards = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        cards.addView(hudShortcutCard("editor", "Live Editor", "Posisi, ukuran, warna") {
            openCrosshairEditor()
        }, LinearLayout.LayoutParams(0, dp(76), 1f).apply { rightMargin = dp(5) })
        cards.addView(hudShortcutCard("monitor", "Monitor", "CPU, GPU, RAM, baterai") {
            renderMonitorPanel()
        }, LinearLayout.LayoutParams(0, dp(76), 1f).apply { leftMargin = dp(5) })
        content.addView(cards, LinearLayout.LayoutParams(-1, dp(76)))
    }

    private fun renderSingularityHome(content: LinearLayout) {
        modeChoiceButtons.clear()
        val active = GameModeProfileController.currentMode(context)
        val pending = GameModeProfileController.pendingMode(context)
        content.addView(sectionLabel("CORE PROFILE  ·  INSTANT APPLY"))
        val choices = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val modes = listOf(
            GameModeProfileController.Mode.PERFORMANCE,
            GameModeProfileController.Mode.BALANCED,
            GameModeProfileController.Mode.BATTERY_SAVER
        )
        modes.forEach { mode ->
            val tile = TextView(context).apply {
                text = when (mode) {
                    GameModeProfileController.Mode.PERFORMANCE -> "SINGULARITY"
                    GameModeProfileController.Mode.BALANCED -> "BALANCED"
                    GameModeProfileController.Mode.BATTERY_SAVER -> "SAVER"
                }
                textSize = 11f
                letterSpacing = 0.05f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(2), dp(9), dp(2), dp(9))
                isClickable = true
                isFocusable = true
                setOnClickListener { applyInlineGameMode(mode) }
            }
            modeChoiceButtons[mode] = tile
            choices.addView(tile, LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                if (mode != modes.last()) marginEnd = dp(4)
            })
        }
        content.addView(choices, LinearLayout.LayoutParams(-1, dp(38)))
        refreshModeChoiceButtons(active)

        val core = GameModeHexagonView(context, pending ?: active)
        if (pending != null) core.setDormant()
        modeHexagonView = core
        content.addView(core, LinearLayout.LayoutParams(-1, dp(158)).apply {
            topMargin = dp(2)
            bottomMargin = dp(1)
        })
        modeStatusText = TextView(context).apply {
            text = (pending?.let { "RECOVERY PENDING  ·  " + it.title.uppercase(Locale.getDefault()) }
                ?: "ACTIVE  ·  " + active.title.uppercase(Locale.getDefault()))
            textSize = 8.4f
            letterSpacing = 0.08f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(modeDisplayColor(pending ?: active))
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(3))
        }
        content.addView(modeStatusText)
        modeDetailText = TextView(context).apply {
            text = if (pending != null) {
                "Core Engine is retrying the ${pending.title} transition. Tweaks remain pending until Android confirms the complete profile."
            } else when (active) {
                GameModeProfileController.Mode.PERFORMANCE -> "Killer frame profile · Power HAL, GameManager, refresh-rate, ART, dan optimasi sesi sesuai dukungan perangkat."
                GameModeProfileController.Mode.BALANCED -> "Kinerja dan konsumsi daya seimbang. Nilai yang diubah oleh CubeReactor dipulihkan ke baseline."
                GameModeProfileController.Mode.BATTERY_SAVER -> "Profil hemat daya untuk sesi lebih ringan. Hasil bergantung pada Android dan dukungan ROM."
            }
            textSize = 11f
            typeface = interMedium
            setTextColor(HUD_MUTED)
            gravity = Gravity.CENTER
            maxLines = 3
            setPadding(dp(3), dp(1), dp(3), dp(4))
        }
        content.addView(modeDetailText)
        content.addView(TextView(context).apply {
            text = "THERMAL GUARD  ·  SYSTEM PROTECTION KEPT ON"
            textSize = 6.5f
            letterSpacing = 0.055f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(130, 145, 164))
        })
        if (modeApplyPending) {
            val destination = GameModeProfileController.pendingMode(context) ?: active
            modeStatusText?.text = "VERIFYING  ·  " + destination.title.uppercase(Locale.getDefault())
            refreshModeChoiceButtons(active)
        }
    }

    private fun modeDisplayColor(mode: GameModeProfileController.Mode): Int = when (mode) {
        GameModeProfileController.Mode.PERFORMANCE -> Color.rgb(239, 244, 252) // silver-white
        GameModeProfileController.Mode.BALANCED -> Color.rgb(49, 200, 255)    // blue plasma
        GameModeProfileController.Mode.BATTERY_SAVER -> Color.rgb(57, 255, 106) // green plasma
    }

    private fun refreshModeChoiceButtons(active: GameModeProfileController.Mode) {
        modeChoiceButtons.forEach { (mode, view) ->
            val selected = mode == active
            val color = modeDisplayColor(mode)
            view.isEnabled = !modeApplyPending
            view.alpha = if (modeApplyPending && !selected) 0.45f else 1f
            view.background = HudCutCornerDrawable(
                if (selected) HUD_CYAN else HUD_TILE,
                if (selected) HUD_CYAN else HUD_BORDER,
                dp(8)
            )
            view.setTextColor(if (selected) HUD_INK else HUD_MUTED)
            view.typeface = android.graphics.Typeface.DEFAULT_BOLD
            view.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
    }

    private fun refreshLeftModeButtons(active: GameModeProfileController.Mode) {
        val pending = GameModeProfileController.pendingMode(context)
        modeStatusText?.text = when {
            modeApplyPending -> "VERIFYING  ·  " + (pending ?: active).title.uppercase(Locale.getDefault())
            pending != null -> "RECOVERY PENDING  ·  " + pending.title.uppercase(Locale.getDefault())
            else -> (if (active == GameModeProfileController.Mode.BALANCED) "STANDBY  ·  " else "ACTIVE  ·  ") + active.title.uppercase(Locale.getDefault())
        }
        leftModeChoiceButtons.forEach { (mode, view) ->
            val selected = mode == active
            val color = modeDisplayColor(mode)
            view.isEnabled = !modeApplyPending
            view.alpha = if (modeApplyPending && !selected) 0.48f else 1f
            view.background = HudCutCornerDrawable(
                if (selected) color else HUD_TILE,
                color,
                dp(8)
            )
            view.setTextColor(if (selected) Color.rgb(5, 10, 15) else color)
        }
    }

    private fun applyInlineGameMode(mode: GameModeProfileController.Mode) {
        if (!ShizukuFeatureGate.requireReady(context, "Game Mode")) return
        if (modeApplyPending) return
        val previous = GameModeProfileController.currentMode(context)
        val previouslyPending = GameModeProfileController.pendingMode(context)
        val recoveryPass = previous == mode || previouslyPending == mode
        modeApplyPending = true
        modeStatusText?.text = (if (recoveryPass) "VERIFYING  ·  " else "APPLYING  ·  ") + mode.title.uppercase(Locale.getDefault())
        modeStatusText?.setTextColor(modeDisplayColor(mode))
        modeDetailText?.text = "Menerapkan profil ke Android dan memverifikasi perubahan melalui Shizuku…"
        modeHexagonView?.setMode(mode, animate = true)
        modeHexagonView?.setDormant()
        refreshModeChoiceButtons(previous)
        refreshLeftModeButtons(previous)
        ioExecutor.execute {
            val result = try {
                GameModeProfileController.apply(context.applicationContext, mode, recoveryPass = recoveryPass)
            } catch (error: Throwable) {
                GameModeProfileController.ApplyResult(false, "Gagal menerapkan mode: " + (error.message ?: error.javaClass.simpleName))
            }
            handler.post {
                val actualMode = GameModeProfileController.currentMode(context)
                val pendingMode = GameModeProfileController.pendingMode(context)
                val trulyActive = result.success && actualMode == mode && pendingMode == null
                modeApplyPending = false
                val shownMode = if (trulyActive) mode else (pendingMode ?: actualMode)
                modeHexagonView?.setMode(shownMode, animate = true)
                modeHexagonView?.activateSmooth()
                modeStatusText?.text = when {
                    trulyActive && mode == GameModeProfileController.Mode.BALANCED -> "STANDBY  ·  BALANCED"
                    trulyActive -> "ACTIVE  ·  " + mode.title.uppercase(Locale.getDefault())
                    pendingMode != null -> "RECOVERY PENDING  ·  " + pendingMode.title.uppercase(Locale.getDefault())
                    else -> "NOT APPLIED  ·  " + actualMode.title.uppercase(Locale.getDefault())
                }
                modeStatusText?.setTextColor(modeDisplayColor(shownMode))
                modeDetailText?.text = buildString {
                    append(result.message)
                    if (result.applied.isNotEmpty()) {
                        append("\n")
                        append(result.applied.take(5).joinToString("  ·  "))
                        if (result.applied.size > 5) append("  ·  +" + (result.applied.size - 5) + " more")
                    }
                    if (result.warnings.isNotEmpty()) {
                        append("\nCatatan: ")
                        append(result.warnings.take(2).joinToString("  ·  "))
                    }
                }
                refreshModeChoiceButtons(shownMode)
                refreshLeftModeButtons(shownMode)
                if (trulyActive && !recoveryPass && mode == GameModeProfileController.Mode.PERFORMANCE) {
                    modeHexagonView?.playSingularityActivation()
                    SingularityActivationSfx.play(context.applicationContext)
                }
                if (trulyActive) showMessage(mode.title + " aktif dan terverifikasi")
                else if (pendingMode != null) showMessage(mode.title + " menunggu recovery Core Engine")
                else showMessage(mode.title + " gagal diterapkan")
            }
        }
    }

    private fun renderNetworkPanel(content: LinearLayout) {
        addUtilityIdentity(content, "NETWORK INTELLIGENCE")
        content.addView(sectionLabel("NETWORK INTELLIGENCE"))
        content.addView(TextView(context).apply {
            text = "LIVE CONNECTION TELEMETRY  ·  GAME SESSION"
            textSize = 7.4f
            letterSpacing = 0.13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(125, 140, 160))
            setPadding(dp(2), 0, 0, dp(10))
        })

        val hero = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(12), dp(13), dp(12))
            background = HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val identity = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        identity.addView(TextView(context).apply {
            text = "ACTIVE LINK"
            textSize = 7.5f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(143, 154, 174))
        })
        networkConnectionValue = TextView(context).apply {
            text = "CHECKING CONNECTION…"
            textSize = 9.2f
            letterSpacing = 0.035f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(222, 229, 240))
            setPadding(0, dp(5), 0, 0)
            maxLines = 2
        }
        identity.addView(networkConnectionValue)
        top.addView(identity, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(NetworkPulseView(context, NEON), LinearLayout.LayoutParams(dp(66), dp(66)))
        hero.addView(top)

        val separator = View(context).apply {
            setBackgroundColor(Color.argb(42, 190, 202, 220))
        }
        hero.addView(separator, LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(4)
            bottomMargin = dp(10)
        })

        val latencyRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val latencyColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        latencyColumn.addView(TextView(context).apply {
            text = "TCP LATENCY"
            textSize = 7.6f
            letterSpacing = 0.13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(149, 161, 181))
        })
        networkPingValue = TextView(context).apply {
            text = "—"
            textSize = 31f
            letterSpacing = -0.035f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, dp(1), 0, 0)
        }
        latencyColumn.addView(networkPingValue)
        latencyColumn.addView(TextView(context).apply {
            text = "ms  ·  TCP CONNECT ESTIMATE"
            textSize = 6.7f
            letterSpacing = 0.07f
            setTextColor(Color.rgb(119, 133, 154))
        })
        latencyRow.addView(latencyColumn, LinearLayout.LayoutParams(0, -2, 1f))

        networkQualityValue = TextView(context).apply {
            text = "SAMPLING"
            textSize = 7.2f
            letterSpacing = 0.08f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setTextColor(Color.rgb(190, 199, 214))
            background = rounded(Color.argb(34, 190, 199, 214), dp(18).toFloat())
        }
        latencyRow.addView(networkQualityValue)
        hero.addView(latencyRow)
        content.addView(hero, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12)
        })

        content.addView(sectionLabel("SIGNAL METRICS"))
        val metricGrid = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun metricCard(title: String, initial: String, unit: String, assign: (TextView) -> Unit) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(10), dp(8), dp(10))
                background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))
            }
            card.addView(TextView(context).apply {
                text = title
                textSize = 7.1f
                letterSpacing = 0.095f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(143, 155, 175))
            })
            val value = TextView(context).apply {
                text = initial
                textSize = 20f
                typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
                setTextColor(Color.rgb(239, 243, 250))
                setPadding(0, dp(5), 0, 0)
            }
            assign(value)
            card.addView(value)
            card.addView(TextView(context).apply {
                text = unit
                textSize = 6.7f
                letterSpacing = 0.035f
                setTextColor(Color.rgb(113, 128, 149))
            })
            metricGrid.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (title != "PACKET LOSS") rightMargin = dp(7)
            })
        }
        metricCard("JITTER", "—", "ms  ·  VARIATION") { networkJitterValue = it }
        metricCard("PACKET LOSS", "—", "%  ·  FAILED SAMPLES") { networkLossValue = it }
        content.addView(metricGrid, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12)
        })

        content.addView(sectionLabel("LINK CAPACITY  ·  ANDROID ESTIMATE"))
        val linkGrid = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun rateCard(title: String, assign: (TextView) -> Unit, trailing: Boolean) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(9), dp(8), dp(9))
                background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))
            }
            card.addView(TextView(context).apply {
                text = title
                textSize = 7f
                letterSpacing = 0.09f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(137, 151, 171))
            })
            val value = TextView(context).apply {
                text = "—"
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(218, 231, 245))
                setPadding(0, dp(4), 0, 0)
            }
            assign(value)
            card.addView(value)
            linkGrid.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (!trailing) rightMargin = dp(7)
            })
        }
        rateCard("↓  DOWNLINK", { networkDownlinkValue = it }, false)
        rateCard("↑  UPLINK", { networkUplinkValue = it }, true)
        content.addView(linkGrid, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12)
        })

        networkProbeButton = smallActionButton("RUN NETWORK DIAGNOSTIC") {
            runNetworkPingTest()
        }
        networkProbeButton?.apply {
            textSize = 8.7f
            letterSpacing = 0.055f
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        content.addView(networkProbeButton, LinearLayout.LayoutParams(-1, dp(44)).apply {
            bottomMargin = dp(9)
        })

        content.addView(TextView(context).apply {
            text = "Latency memakai estimasi waktu koneksi TCP ke 8.8.8.8:53, bukan ICMP ping murni. Packet loss dihitung dari sampel koneksi yang gagal. Downlink dan uplink adalah estimasi bandwidth dari Android, bukan hasil speed test aktual."
            textSize = 7.1f
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(Color.rgb(126, 139, 158))
            setPadding(dp(2), dp(1), dp(2), dp(4))
        })
        refreshNetworkPanel()
    }

    private data class NetworkLinkSnapshot(
        val transport: String,
        val status: String,
        val downstreamMbps: Float?,
        val upstreamMbps: Float?
    )

    private fun networkLinkSnapshot(): NetworkLinkSnapshot {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return NetworkLinkSnapshot("UNKNOWN", "SERVICE UNAVAILABLE", null, null)
            val active = manager.activeNetwork
                ?: return NetworkLinkSnapshot("OFFLINE", "NO ACTIVE NETWORK", null, null)
            val caps = manager.getNetworkCapabilities(active)
                ?: return NetworkLinkSnapshot("UNKNOWN", "CAPABILITY UNAVAILABLE", null, null)
            val transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "BLUETOOTH"
                else -> "OTHER NETWORK"
            }
            val status = when {
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "INTERNET VERIFIED"
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "INTERNET NOT VERIFIED"
                else -> "LOCAL NETWORK"
            }
            NetworkLinkSnapshot(
                transport,
                status,
                caps.linkDownstreamBandwidthKbps.takeIf { it > 0 }?.div(1000f),
                caps.linkUpstreamBandwidthKbps.takeIf { it > 0 }?.div(1000f)
            )
        } catch (_: Exception) {
            NetworkLinkSnapshot("UNKNOWN", "STATUS UNAVAILABLE", null, null)
        }
    }

    private fun formatNetworkRate(value: Float?): String = value?.let {
        if (it >= 10f) String.format(Locale.US, "%.0f Mbps", it)
        else String.format(Locale.US, "%.1f Mbps", it)
    } ?: "—"

    private fun refreshNetworkPanel() {
        if (activeNavPage != "network") return
        val r = networkMonitor.latest()
        networkPingValue?.text = r.pingMs?.toString() ?: "—"
        networkJitterValue?.text = r.jitterMs?.toString() ?: "—"
        networkLossValue?.text = "${r.packetLossPercent}%"

        val quality = when (r.quality) {
            PingMonitor.PingQuality.GOOD -> Triple("GOOD", Color.rgb(106, 231, 164), Color.rgb(35, 124, 88))
            PingMonitor.PingQuality.OK -> Triple("FAIR", Color.rgb(106, 190, 255), Color.rgb(48, 105, 151))
            PingMonitor.PingQuality.BAD -> Triple("UNSTABLE", Color.rgb(255, 123, 123), Color.rgb(151, 54, 66))
            PingMonitor.PingQuality.UNKNOWN -> Triple("SAMPLING", Color.rgb(190, 199, 214), Color.rgb(100, 110, 126))
        }
        networkQualityValue?.apply {
            text = quality.first
            setTextColor(quality.second)
            background = rounded(
                Color.argb(42, Color.red(quality.third), Color.green(quality.third), Color.blue(quality.third)),
                dp(18).toFloat()
            )
        }

        val link = networkLinkSnapshot()
        val statusColor = when (link.status) {
            "INTERNET VERIFIED" -> Color.rgb(106, 231, 164)
            "INTERNET NOT VERIFIED" -> Color.rgb(255, 195, 104)
            "LOCAL NETWORK" -> Color.rgb(116, 190, 255)
            else -> Color.rgb(255, 133, 133)
        }
        networkConnectionValue?.apply {
            text = "${link.transport}  ·  ${link.status}"
            setTextColor(statusColor)
        }
        networkDownlinkValue?.text = formatNetworkRate(link.downstreamMbps)
        networkUplinkValue?.text = formatNetworkRate(link.upstreamMbps)
    }

    private fun runNetworkPingTest() {
        if (networkProbeInProgress) return
        networkProbeInProgress = true
        networkProbeButton?.apply {
            isEnabled = false
            text = "RUNNING DIAGNOSTIC…"
            alpha = 0.72f
        }
        networkPingValue?.text = "…"
        ioExecutor.execute {
            val result = runCatching { PingMonitor.measure() }.getOrNull()
            handler.post {
                networkProbeInProgress = false
                networkProbeButton?.apply {
                    isEnabled = true
                    text = "RUN NETWORK DIAGNOSTIC"
                    alpha = 1f
                }
                if (!expanded || activeNavPage != "network") return@post
                networkPingValue?.text = result?.ms?.let { "~$it" } ?: "TIMEOUT"
                showMessage(result?.ms?.let { "TCP connection probe: ~${it} ms" } ?: "Diagnostic gagal terhubung")
            }
        }
    }

    private data class CodexEntry(val title:String,val subtitle:String,val body:String)
    private fun codexEntries():List<CodexEntry> = listOf(
        CodexEntry("Crosshair System","AIM INTERFACE · VISUAL MODULE","Crosshair menyediakan titik referensi visual yang dapat ditempatkan di atas permainan. Buka editor untuk mengubah posisi, bentuk, ukuran, dan warna. Status ON/OFF hanya mengatur overlay crosshair; pengaturan lain tetap tersimpan terpisah."),
        CodexEntry("Network Intelligence","NETWORK STATUS · LIVE","Menampilkan kualitas koneksi, waktu respons, dan kestabilan jaringan. Angka throughput berasal dari informasi jaringan Android, bukan tes kecepatan unduh."),
        CodexEntry("Singularity","CORE ENGINE · PERFORMANCE","Mode ini mengutamakan performa saat bermain. Core Engine memeriksa pengaturan yang dikelolanya dan mencoba memulihkannya bila berubah. Hasil penerapan bergantung pada izin Shizuku dan dukungan ROM; perlindungan suhu Android tetap aktif."),
        CodexEntry("Sensitivity","TOUCH RESPONSE","Atur skala X/Y, akselerasi, smoothing, dan area fokus. Efeknya bergantung pada dukungan input serta karakteristik game yang sedang berjalan."),
        CodexEntry("Macro Trigger","SEQUENCE TOOL · USER CONFIGURED","Macro mengelola trigger dan urutan tindakan yang dikonfigurasi pengguna. Editor digunakan untuk membuat atau mengubah pemetaan. Saat Macro dimatikan, trigger yang dikelola runtime akan dihentikan melalui mekanisme layanan yang sudah ada."),
        CodexEntry("Nexus","SEQUENTIAL TRIGGER · TARGET","Nexus menyediakan template urutan Trigger → Target yang dikelola secara terpisah. Pilih dan terapkan template untuk game aktif sebelum mengaktifkannya. Runtime tetap mengikuti pemeriksaan izin Shizuku serta urutan dan pembatalan yang sudah diterapkan."),
        CodexEntry("Monitor HUD","DEVICE STATUS · LIVE","Menampilkan FPS, CPU, GPU, RAM, suhu, baterai, dan waktu yang dapat dibaca dari perangkat. Metrik yang tidak tersedia ditandai —."),
        CodexEntry("Tools & Theme Studio","TOOLS & APPEARANCE","Bagian ini berisi pengaturan sistem, monitor, refresh rate, informasi perangkat, audio, musik, catatan, dan pilihan warna aksen panel.")
    )

    private fun renderInformationIndex(content:LinearLayout) {
        stopCodexTyping()
        content.removeAllViews()
        advancedTitle?.text="ⓘ  CubeReactor CODEX"
        content.addView(sectionLabel("FIELD ARCHIVE  ·  SELECT A CHAPTER"))
        content.addView(smallLabel("Pilih topik yang ingin dibaca. Teks berjalan seperti dialog game; sentuh area teks atau tombol SKIP untuk menampilkan seluruh isi sekaligus."))
        codexEntries().forEachIndexed { i,entry ->
            content.addView(toolRow("✦",entry.title,entry.subtitle) {
                playCodexSfx()
                renderCodexEntry(i)
            })
        }
    }

    private fun renderCodexEntry(index:Int) {
        val entries=codexEntries()
        if(entries.isEmpty()) return
        val selected=index.coerceIn(0,entries.lastIndex)
        val entry=entries[selected]
        val content=advancedContent ?: return
        stopCodexTyping()
        content.removeAllViews()
        advancedTitle?.text="CODEX  /  CHAPTER ${selected+1}"
        content.addView(smallActionButton("←  CHAPTER INDEX") {
            playCodexSfx();renderInformationIndex(content)
        },LinearLayout.LayoutParams(-1,dp(36)).apply { bottomMargin=dp(8) })
        val chapter=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(12),dp(12),dp(11))
            background=HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
        }
        chapter.addView(TextView(context).apply {
            text="CubeReactor  ·  FIELD ARCHIVE";textSize=7.5f;letterSpacing=0.14f
            typeface=android.graphics.Typeface.DEFAULT_BOLD;setTextColor(Color.rgb(154,165,190))
        })
        chapter.addView(TextView(context).apply {
            text=entry.title;textSize=19f
            typeface= android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON);setShadowLayer(dp(9).toFloat(),0f,0f,NEON);setPadding(0,dp(5),0,dp(2))
        })
        chapter.addView(TextView(context).apply {
            text=entry.subtitle;textSize=8f;letterSpacing=0.08f
            setTextColor(Color.rgb(155,164,183))
        })
        val body=TextView(context).apply {
            text="";textSize=12f;setTextColor(Color.rgb(226,230,239))
            setPadding(0,dp(15),0,dp(8));setLineSpacing(dp(4).toFloat(),1.04f)
            isClickable=true;isFocusable=true;contentDescription="Tap to skip the text reveal"
            setOnClickListener { playCodexSfx();skipCodexTyping() }
        }
        codexBodyText=body
        chapter.addView(body,LinearLayout.LayoutParams(-1,-2))
        chapter.addView(TextView(context).apply {
            text="TAP THE TEXT TO REVEAL ALL";textSize=7f;letterSpacing=0.12f
            setTextColor(NEON);tag="gs-accent"
        })
        content.addView(chapter,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(9) })
        val actions=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL }
        actions.addView(smallActionButton("SKIP TEXT") {
            playCodexSfx();skipCodexTyping()
        },LinearLayout.LayoutParams(0,dp(38),1f).apply { rightMargin=dp(5) })
        actions.addView(smallActionButton(if(selected==entries.lastIndex) "BACK TO INDEX" else "NEXT CHAPTER") {
            playCodexSfx()
            if(selected==entries.lastIndex) renderInformationIndex(content) else renderCodexEntry(selected+1)
        },LinearLayout.LayoutParams(0,dp(38),1f).apply { leftMargin=dp(5) })
        content.addView(actions)
        startCodexTyping(entry.body,body)
    }

    private fun startCodexTyping(fullText:String,target:TextView) {
        stopCodexTyping()
        codexFullText=fullText
        target.text=""
        var cursor=0
        val task=object:Runnable {
            override fun run() {
                if(target!==codexBodyText||!target.isAttachedToWindow) {
                    codexTypingRunnable=null;return
                }
                cursor=(cursor+3).coerceAtMost(fullText.length)
                target.text=fullText.substring(0,cursor)
                if(cursor<fullText.length) handler.postDelayed(this,18L) else codexTypingRunnable=null
            }
        }
        codexTypingRunnable=task
        handler.post(task)
    }

    private fun skipCodexTyping() {
        val body=codexBodyText ?: return
        val task=codexTypingRunnable
        if(task!=null) {
            handler.removeCallbacks(task)
            codexTypingRunnable=null
            body.text=codexFullText
        }
    }

    private fun stopCodexTyping() {
        codexTypingRunnable?.let { handler.removeCallbacks(it) }
        codexTypingRunnable=null
    }

    private fun ensureCodexSfx() {
        if(codexSoundPool!=null) return
        val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val pool=SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attributes).build()
        codexSoundPool=pool
        pool.setOnLoadCompleteListener { _,sampleId,status -> if(sampleId==codexSoundId) codexSoundReady=status==0 }
        codexSoundId=pool.load(context,R.raw.codex_touch,1)
    }

    private fun playCodexSfx() {
        ensureCodexSfx()
        val pool=codexSoundPool
        if(pool!=null&&codexSoundReady&&codexSoundId!=0) pool.play(codexSoundId,0.24f,0.24f,2,0,1.04f)
        else runCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.playSoundEffect(android.view.SoundEffectConstants.CLICK)
        }
    }

    private fun releaseCodexSfx() {
        stopCodexTyping()
        try { codexSoundPool?.release() } catch (_:Exception) { }
        codexSoundPool=null;codexSoundId=0;codexSoundReady=false
    }

    private fun buildAdvancedTools(content: LinearLayout) {
        advancedContent = content
        advancedTitle?.text = "▤  ARSENAL  ·  UTILITIES"
        content.addView(sectionLabel("ADVANCED SYSTEM TOOLS"))
        content.addView(toolRow("⌘", "Quick System", "Wireless · Display · Focus · Screenshot") { renderQuickSystemPanel() })
        content.addView(toolRow("▤", "Monitor Settings", "HUD · ON/OFF") { renderMonitorPanel() })
        content.addView(toolRow("✧", "Nexus", "Sequential Auto Tap · Trigger → Target") { renderNexusPanel() })
        content.addView(toolRow("⌁", "Macro Trigger", "Touch mapping · Trigger → Target") { renderMacroPanel() })
        content.addView(toolRow("◌", "Sensitivity", "X/Y scale · acceleration · smoothing · focus area") { renderSensitivityPanel() })
        content.addView(toolRow("◉", "Device Info", "Informasi perangkat aktual") { renderDeviceInfoPanel() })
        content.addView(toolRow("◉", "Offline Music", "Local tracks · Playlists · Repeat controls") { renderMusicPanel() })
        content.addView(toolRow("✦", "Theme Studio", "Crimson · Ice · Toxic · Violet") {
            if (PremiumFeatureAccess.requireUnlocked(context, PremiumFeature.THEME_STUDIO)) renderThemePanel()
        })

        val sessionTitle = TextView(context).apply {
            text = "SESSION TOOLS"
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON)
            tag = "gs-accent"
            setPadding(dp(4), dp(12), 0, dp(5))
        }
        content.addView(sessionTitle)
        stopwatchText = smallLabel("STOPWATCH HUD  ·  ${if (isStopwatchOverlayOn()) "VISIBLE" else "HIDDEN"}  ·  ${stopwatch.formatted()}")
        content.addView(stopwatchText)
        content.addView(smallLabel("Use Quick Toggle to show or hide the floating stopwatch. Play/Pause, Reset and Close are available on its compact game-branded HUD."))
        gameTimerText = smallLabel("Play time ${gameTimer.formatted()}")
        content.addView(gameTimerText)

        content.addView(smallActionButton("Game Notes  ·  Show/Hide") {
            val edit = notesEdit ?: return@smallActionButton
            if (edit.visibility == View.VISIBLE) {
                finishNotesEditing()
                edit.visibility = View.GONE
            } else {
                val id = GameSessionManager.currentProfileId
                edit.visibility = View.VISIBLE
                edit.isEnabled = id != null
                edit.setText(if (id != null) notesStore.getNote(id) else "Tidak ada sesi game aktif")
                if (id != null) {
                    setLeftPanelFocusable(true)
                    edit.requestFocus()
                    edit.postDelayed({
                        if (edit.isAttachedToWindow && edit.visibility == View.VISIBLE) {
                            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                                .showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }, 120L)
                }
            }
        })
        notesEdit = EditText(context).apply {
            visibility = View.GONE
            minLines = 2
            maxLines = 5
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isFocusable = true
            isFocusableInTouchMode = true
            textSize = 11f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "Catatan untuk game aktif..."
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = panelBackground(10)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    finishNotesEditing()
                    true
                } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    GameSessionManager.currentProfileId?.let { notesStore.saveNote(it, s?.toString().orEmpty()) }
                }
            })
        }
        content.addView(notesEdit)
    }

    private fun addUtilityIdentity(content: LinearLayout, title: String) {
        val upper = title.uppercase(Locale.getDefault())
        val spec = when {
            "CROSSHAIR" in upper || "AIM" in upper -> Triple("aim", "AIM / VISUAL TARGET", Color.rgb(74, 204, 255))
            "NEXUS" in upper -> Triple("nexus", "SEQUENTIAL TARGET CONTROL", Color.rgb(118, 201, 255))
            "NETWORK" in upper -> Triple("net", "LINK / CONNECTION", Color.rgb(79, 213, 190))
            "MONITOR" in upper -> Triple("monitor", "LIVE TELEMETRY", Color.rgb(91, 225, 173))
            "REFRESH" in upper -> Triple("refresh", "DISPLAY / FRAME RATE", Color.rgb(124, 166, 255))
            "DISPLAY" in upper -> Triple("display", "DISPLAY / FRAME CONTROL", Color.rgb(124, 166, 255))
            "MUSIC" in upper -> Triple("music", "AUDIO / LOCAL PLAYBACK", Color.rgb(206, 151, 255))
            "DEVICE" in upper -> Triple("device", "HARDWARE / DEVICE DATA", Color.rgb(255, 190, 105))
            "THEME" in upper -> Triple("palette", "VISUAL / PERSONALIZATION", Color.rgb(255, 126, 161))
            "QUICK SYSTEM" in upper -> Triple("gear", "ANDROID / SYSTEM ACTIONS", Color.rgb(255, 174, 92))
            "MACRO" in upper -> Triple("macro", "INPUT / SEQUENCE CONTROL", Color.rgb(255, 115, 145))
            "SENSITIVITY" in upper -> Triple("touch", "TOUCH / RESPONSE CONTROL", Color.rgb(110, 199, 255))
            else -> Triple("wrench", "CubeReactor / UTILITY", HUD_CYAN)
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(9), dp(10), dp(9))
            background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))
            contentDescription = title + " utility identity"
        }
        val iconFrame = FrameLayout(context).apply {
            background = HudCutCornerDrawable(
                Color.argb(32, Color.red(spec.third), Color.green(spec.third), Color.blue(spec.third)),
                spec.third, dp(9)
            )
        }
        iconFrame.addView(HudLineIconView(context, spec.first, spec.third),
            FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER))
        card.addView(iconFrame, LinearLayout.LayoutParams(dp(43), dp(43)).apply { rightMargin = dp(10) })
        val copy = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(TextView(context).apply {
            text = spec.second
            textSize = 7f
            letterSpacing = 0.13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(spec.third)
        })
        copy.addView(TextView(context).apply {
            text = title
            textSize = 13f
            letterSpacing = 0.025f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_TEXT)
            maxLines = 1
        }, LinearLayout.LayoutParams(-1, dp(21)))
        copy.addView(TextView(context).apply {
            text = when {
                "CROSSHAIR" in upper -> "Reticle editor and placement tools"
                "NETWORK" in upper -> "Connection quality and latency diagnostics"
                "MONITOR" in upper -> "Choose the live indicators shown in the HUD"
                "REFRESH" in upper -> "Display refresh modes reported by Android"
                "MUSIC" in upper -> "Local audio library and playback controls"
                "DEVICE" in upper -> "Hardware, display and Android information"
                "THEME" in upper -> "Accent palette and panel appearance"
                "QUICK SYSTEM" in upper -> "Fast access to supported system controls"
                "MACRO" in upper -> "Configure user-defined input sequences"
                "NEXUS" in upper -> "Sequential trigger and target configuration"
                else -> "Dedicated CubeReactor utility"
            }
            textSize = 8.2f
            setTextColor(HUD_MUTED)
            maxLines = 1
        })
        card.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(card, LinearLayout.LayoutParams(-1, dp(61)).apply { bottomMargin = dp(8) })
    }

    private fun prepareAdvancedSubpanel(title: String, builder: (LinearLayout) -> Unit) {
        stopMusicPanelRefresh()
        val content = advancedContent ?: return
        finishNotesEditing()
        content.removeAllViews()
        advancedTitle?.text = "‹  $title  ›"
        content.addView(smallActionButton("← BACK TO ${activeNavPage.uppercase(Locale.getDefault())}") { showAdvancedHome() },
            LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(7) })
        addUtilityIdentity(content, title)
        builder(content)
        content.alpha = 0f
        content.translationY = dp(8).toFloat()
        applyMmorpgTypeface(content)
        content.animate().alpha(1f).translationY(0f).setDuration(420L)
            .setInterpolator(DecelerateInterpolator(1.45f)).start()
    }

    private fun showAdvancedHome() {
        stopMusicPanelRefresh()
        val content = advancedContent ?: return
        content.removeAllViews()
        when (activeNavPage) {
            "crosshair" -> renderCrosshairHome(content)
            "network" -> renderNetworkPanel(content)
            "controller" -> renderSingularityHome(content)
            "information" -> renderInformationIndex(content)
            else -> buildAdvancedTools(content)
        }
        applyMmorpgTypeface(content)
        content.alpha = 0f
        content.translationY = dp(7).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(360L).start()
    }

    private fun openGameModeSelector() {
        if (!ShizukuFeatureGate.requireReady(context, "Game Mode")) return
        if (disposed || gameModeOverlayActive) return
        gameModeRestoreExpandedPanel = expanded
        gameModeOverlayActive = true
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false, restoreUi = false)
        collapseInProgress = false
        expanded = false
        setPanelMonitoringActive(false)
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()

        val view = GameModeOverlay(
            context = context,
            initialMode = GameModeProfileController.currentMode(context),
            accent = NEON,
            onDismiss = { closeGameModeSelector() },
            onModeSelected = { mode ->
                val owner = gameModeOverlayView
                if (owner != null) ioExecutor.execute {
                    val result = try {
                        GameModeProfileController.apply(context.applicationContext, mode)
                    } catch (error: Throwable) {
                        GameModeProfileController.ApplyResult(
                            false,
                            "Gagal menerapkan mode: ${error.message ?: error.javaClass.simpleName}"
                        )
                    }
                    handler.post {
                        if (!disposed && gameModeOverlayActive && gameModeOverlayView === owner) {
                            owner.setResult(mode, result)
                            if (result.success) showMessage(result.message)
                            else showMessage("${mode.title} gagal diterapkan")
                        }
                    }
                }
            }
        )
        gameModeOverlayView = view
        val params = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START,
            extraFlags = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        if (!addWindow("game_mode_overlay", view, params)) {
            gameModeOverlayView = null
            gameModeOverlayActive = false
            restorePanelAfterGameMode()
            showMessage("Game Mode tidak bisa dibuka. Periksa izin overlay.")
            return
        }
        view.post {
            if (!disposed && gameModeOverlayActive && windows["game_mode_overlay"]?.first === view) {
                view.animate().cancel()
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setDuration(280L)
                    .setInterpolator(DecelerateInterpolator(1.45f))
                    .start()
            }
        }
    }

    private fun closeGameModeSelector() {
        if (!gameModeOverlayActive) return
        removeWindow("game_mode_overlay")
        gameModeOverlayView = null
        gameModeOverlayActive = false
        restorePanelAfterGameMode()
    }

    private fun restorePanelAfterGameMode() {
        if (disposed) return
        val restoreExpanded = gameModeRestoreExpandedPanel
        gameModeRestoreExpandedPanel = false
        expanded = false
        setPanelMonitoringActive(false)
        clearPanelReferences()
        if (restoreExpanded) expandPanel() else showEdgeIndicator()
        notifyRecoveryEligibility()
    }

    private fun renderSensitivityPanel() {
        if (!PremiumFeatureAccess.requireUnlocked(context, PremiumFeature.SENSITIVITY)) return
        if (!ShizukuFeatureGate.requireReady(context, "Sensitivity")) return
        val stored = SensitivitySettingsStore.load(context)
        val dm = context.resources.displayMetrics
        @Suppress("DEPRECATION")
        val displayRotation = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        val initial = stored.copy(
            focusCx = (stored.focusCx.toFloat() * dm.widthPixels / stored.screenW.coerceAtLeast(1)).toInt(),
            focusCy = (stored.focusCy.toFloat() * dm.heightPixels / stored.screenH.coerceAtLeast(1)).toInt(),
            focusRadius = (stored.focusRadius.toFloat() * dm.widthPixels / stored.screenW.coerceAtLeast(1)).toInt(),
            screenW = dm.widthPixels.coerceAtLeast(1),
            screenH = dm.heightPixels.coerceAtLeast(1),
            rotation = displayRotation.coerceIn(0, 3)
        ).normalized()
        openSensitivityAdvanced(initial)
    }

    /** Replace every Floating Panel window with the full-width Sensitivity design. */
    private fun openSensitivityAdvanced(initial: SensitivitySettings) {
        if (disposed || sensitivityOverlayActive) return
        sensitivityRestoreExpandedPanel = expanded
        sensitivityOverlayActive = true
        finishNotesEditing()
        stopPeriodicUpdates()
        collapseInProgress = false
        removeAllWindows()
        expanded = false
        setPanelMonitoringActive(false)
        clearPanelReferences()

        val view = SensitivityAdvancedOverlay(
            context = context,
            initial = initial,
            onDismiss = { closeSensitivityAdvanced() },
            onSave = { updated ->
                onSensitivityChanged(updated)
                closeSensitivityAdvanced()
            },
            onEditFocus = { focusSettings -> openSensitivityFocusEditor(focusSettings) }
        )
        sensitivityAdvancedView = view
        if (!addSensitivityEditorWindow("sensitivity_advanced", view)) {
            sensitivityAdvancedView = null
            sensitivityOverlayActive = false
            restorePanelAfterSensitivityEditor()
            showMessage("Panel Sensitivity tidak dapat dibuka. Periksa izin overlay.")
        }
    }

    private fun addSensitivityEditorWindow(key: String, view: View): Boolean {
        val params = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START,
            extraFlags = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        val attached = addWindow(key, view, params)
        if (attached) {
            // addWindow() intentionally starts overlay windows transparent; unlike the main
            // Floating Panel, this full-screen editor has its own reveal path.
            view.post {
                if (!disposed && (sensitivityOverlayActive) && windows[key]?.first === view && view.isAttachedToWindow) {
                    view.animate().cancel()
                    view.animate()
                        .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                        .setDuration(420L)
                        .setInterpolator(DecelerateInterpolator(1.55f))
                        .start()
                }
            }
        }
        return attached
    }

    private fun openSensitivityFocusEditor(settings: SensitivitySettings) {
        val advanced = sensitivityAdvancedView ?: return
        removeWindow("sensitivity_advanced")
        val focus = SensitivityFocusOverlay(context, settings) { updated ->
            removeWindow("sensitivity_focus_editor")
            if (updated != null) advanced.updateDraft(updated)
            if (sensitivityOverlayActive && !disposed) {
                if (!addSensitivityEditorWindow("sensitivity_advanced", advanced)) {
                    sensitivityAdvancedView = null
                    sensitivityOverlayActive = false
                    restorePanelAfterSensitivityEditor()
                    showMessage("Panel Sensitivity gagal dipulihkan")
                }
            }
        }
        if (!addSensitivityEditorWindow("sensitivity_focus_editor", focus)) {
            addSensitivityEditorWindow("sensitivity_advanced", advanced)
            showMessage("Editor Area Fokus tidak dapat dibuka. Periksa izin overlay.")
        }
    }

    private fun closeSensitivityAdvanced() {
        if (!sensitivityOverlayActive) return
        removeWindow("sensitivity_advanced")
        removeWindow("sensitivity_focus_editor")
        sensitivityAdvancedView = null
        sensitivityOverlayActive = false
        val restore = sensitivityRestoreExpandedPanel
        if (!restore) sensitivityRestoreExpandedPanel = false
        sensitivityDraft = null
        expanded = false
        setPanelMonitoringActive(false)
        clearPanelReferences()
        if (restore) restorePanelAfterSensitivityEditor() else showEdgeIndicator()
        notifyRecoveryEligibility()
    }

    private fun restorePanelAfterSensitivityEditor() {
        expanded = false
        setPanelMonitoringActive(false)
        if (disposed) return
        if (sensitivityRestoreExpandedPanel) {
            sensitivityRestoreExpandedPanel = false
            expandPanel()
        } else {
            showEdgeIndicator()
        }
        notifyRecoveryEligibility()
    }

    private fun simpleSeek(onValue: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) onValue(progress) }
        override fun onStartTrackingTouch(bar: SeekBar?) {}
        override fun onStopTrackingTouch(bar: SeekBar?) {}
    }

    private fun contentResetForSubpanel(title: String) {
        advancedTitle?.text = "‹  $title  ›"
        advancedContent?.removeAllViews()
        advancedContent?.addView(smallActionButton("← BACK TO ADVANCED TOOLS") { showAdvancedHome() })
    }

    private fun renderMacroPanel() {
        if (!ShizukuFeatureGate.requireReady(context, "Macro Trigger")) return
        prepareAdvancedSubpanel("MACRO TRIGGER") { content ->
            val profileId = GameSessionManager.currentProfileId
            val enabled = macroStore.isEnabled(profileId)
            val triggers = macroStore.loadTriggers(profileId)
            content.addView(sectionLabel("TOUCH MAPPING · THIS GAME"))
            content.addView(smallLabel(if (enabled) {
                "MACRO ON · ${triggers.size}/${MacroStore.MAX_TRIGGERS} Trigger tersimpan"
            } else {
                "MACRO OFF · aktifkan dari Quick Toggles sebelum memakai Trigger"
            }))
            content.addView(smallLabel("Setiap Trigger adalah tombol virtual. Target menentukan koordinat tombol game yang akan disentuh otomatis. Tidak ada perekaman gerakan jari atau Macro Library."))
            content.addView(smallActionButton("OPEN TRIGGER EDITOR") {
                when {
                    profileId == null -> showMessage("Mulai sesi game dari Library sebelum mengatur Macro")
                    !macroStore.isEnabled(profileId) -> showMessage("Aktifkan Macro ON melalui Quick Toggles terlebih dahulu")
                    else -> onEditMacroTriggers()
                }
            })
            content.addView(sectionLabel("SAVED TRIGGERS"))
            if (triggers.isEmpty()) {
                content.addView(smallLabel("Belum ada Trigger. Buka editor untuk menambahkan tombol dan memasang Target."))
            } else {
                triggers.forEachIndexed { index, trigger ->
                    val mode = when (trigger.mode) {
                        MacroTriggerMode.TAP -> "TAP"
                        MacroTriggerMode.REPEAT -> "ULANG"
                        MacroTriggerMode.DOUBLE -> "DOBEL"
                        MacroTriggerMode.RELEASE -> "LEPAS"
                    }
                    val target = if (trigger.hasTarget) {
                        "Target ${(trigger.targetX!! * 100).toInt()}%, ${(trigger.targetY!! * 100).toInt()}%"
                    } else "Target belum dipasang"
                    content.addView(smallLabel("T${index + 1} · $mode · $target"))
                }
            }
            content.addView(smallActionButton("CHECK SHIZUKU TOUCH ENGINE") {
                val status = smallLabel("Memeriksa Shizuku shell UID 2000…")
                content.addView(status)
                ioExecutor.execute {
                    val result = MacroShizukuClient.runtimeInfo(context)
                    handler.post {
                        status.text = if (result.startsWith("ERROR:")) result else try {
                            val info = org.json.JSONObject(result)
                            if (info.optInt("uid", -1) == 2000) {
                                "READY · UID 2000 · Trigger → Target"
                            } else {
                                "UNSUPPORTED · Shizuku harus berjalan sebagai ADB shell (UID 2000)."
                            }
                        } catch (_: Exception) { "Runtime Macro tidak terbaca: $result" }
                    }
                }
            })
            content.addView(smallLabel("TAP: sekali ketuk · ULANG: berulang selama Trigger ditahan · DOBEL: dua ketukan · LEPAS: ketuk saat jari dilepas. Maksimal dua Trigger per game. Semua mode menggunakan Shizuku, tanpa root/libsu."))
        }
    }

    private fun renderMusicPanel() {
        prepareAdvancedSubpanel("OFFLINE MUSIC") { content ->
            content.addView(sectionLabel("GAME SESSION AUDIO"))
            val hero = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(8), dp(9), dp(8))
                background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))
            }
            musicPanelVinyl = VinylRecordView(context).apply { setAccentColor(NEON) }
            hero.addView(musicPanelVinyl, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginEnd = dp(9)
            })
            val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            musicPanelNowPlaying = TextView(context).apply {
                text = "Choose a track below"
                textSize = 11f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            }
            info.addView(musicPanelNowPlaying)
            musicPanelSubText = TextView(context).apply {
                text = "OFFLINE AUDIO  ·  READY"
                textSize = 8f
                setTextColor(Color.rgb(157, 165, 177))
                setPadding(0, dp(3), 0, dp(4))
            }
            info.addView(musicPanelSubText)
            musicPanelTone = MusicToneView(context).apply {
                setAccentColor(NEON)
                setFrameInterval(16L)
            }
            info.addView(musicPanelTone, LinearLayout.LayoutParams(dp(118), dp(15)))
            hero.addView(info, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f))
            content.addView(hero, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(7)
            })

            val transport = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            transport.addView(smallActionButton("PREVIOUS") {
                GameSuiteMusicPlayer.previous(context)
                refreshMusicPanelControls()
            }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(4) })
            musicPanelPlayPause = smallActionButton("PLAY") {
                if (!GameSuiteMusicPlayer.toggle(context, GameSuiteMusicPlayer.OWNER_GAME)) {
                    showMessage("Pilih lagu atau playlist terlebih dahulu")
                }
                refreshMusicPanelControls()
            }
            transport.addView(musicPanelPlayPause, LinearLayout.LayoutParams(0, dp(36), 1.1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
            transport.addView(smallActionButton("NEXT") {
                GameSuiteMusicPlayer.next(context)
                refreshMusicPanelControls()
            }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(4) })
            content.addView(transport, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(38)).apply {
                bottomMargin = dp(6)
            })

            val repeatRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            musicPanelRepeatTrack = smallActionButton("REPEAT TRACK · OFF") {
                val state = GameSuiteMusicPlayer.snapshot(context)
                GameSuiteMusicPlayer.setRepeatTrack(context, !state.repeatTrack)
                refreshMusicPanelControls()
            }
            repeatRow.addView(musicPanelRepeatTrack, LinearLayout.LayoutParams(0, dp(35), 1f).apply {
                marginEnd = dp(4)
            })
            musicPanelRepeatPlaylist = smallActionButton("REPEAT PLAYLIST · OFF") {
                val state = GameSuiteMusicPlayer.snapshot(context)
                GameSuiteMusicPlayer.setRepeatPlaylist(context, !state.repeatPlaylist)
                refreshMusicPanelControls()
            }
            repeatRow.addView(musicPanelRepeatPlaylist, LinearLayout.LayoutParams(0, dp(35), 1f).apply {
                marginStart = dp(4)
            })
            content.addView(repeatRow, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(37)).apply {
                bottomMargin = dp(8)
            })

            content.addView(sectionLabel("SELECT A LOCAL TRACK"))
            val tracks = MusicLibraryStore.tracks(context)
            if (tracks.isEmpty()) {
                content.addView(smallLabel("Belum ada lagu. Import file audio dari Library → Music Library. Floating Panel tidak menyediakan fitur tambah file."))
            } else {
                tracks.forEach { track ->
                    content.addView(smallActionButton("♪  ${track.title}  ·  ${track.artist}") {
                        if (!GameSuiteMusicPlayer.playTrack(context, track.id, GameSuiteMusicPlayer.OWNER_GAME)) {
                            showMessage("File audio tidak ditemukan")
                        }
                        refreshMusicPanelControls()
                    }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(36)).apply {
                        bottomMargin = dp(4)
                    })
                }
            }

            content.addView(sectionLabel("PLAYLISTS"))
            val playlists = MusicLibraryStore.playlists(context)
            if (playlists.isEmpty()) {
                content.addView(smallLabel("Buat playlist dari Library → Music Library."))
            } else {
                playlists.forEach { playlist ->
                    content.addView(smallActionButton("▶  ${playlist.name}  ·  ${playlist.trackIds.size} tracks") {
                        if (!GameSuiteMusicPlayer.playPlaylist(context, playlist.id, GameSuiteMusicPlayer.OWNER_GAME)) {
                            showMessage("Playlist kosong atau file tidak tersedia")
                        }
                        refreshMusicPanelControls()
                    }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(36)).apply {
                        bottomMargin = dp(4)
                    })
                }
            }
        }
        musicPanelOpen = true
        val pulse = object : Runnable {
            override fun run() {
                if (disposed || !musicPanelOpen) return
                refreshMusicPanelControls()
                handler.postDelayed(this, 900L)
            }
        }
        musicPanelRefreshRunnable = pulse
        handler.post(pulse)
        refreshMusicPanelControls()
    }

    private fun refreshMusicPanelControls() {
        val state = GameSuiteMusicPlayer.snapshot(context)
        musicPanelNowPlaying?.text = state.track?.title ?: "Choose a track below"
        musicPanelSubText?.text = when {
            state.preparing -> "LOADING LOCAL AUDIO…"
            state.playing -> "${state.position}/${state.queueSize}  ·  ${state.queueTitle}"
            state.track != null -> "PAUSED  ·  ${state.queueTitle}"
            else -> "OFFLINE AUDIO  ·  READY"
        }
        musicPanelPlayPause?.text = if (state.preparing) "LOADING" else if (state.playing) "PAUSE" else "PLAY"
        musicPanelRepeatTrack?.text = "REPEAT TRACK  ·  ${if (state.repeatTrack) "ON" else "OFF"}"
        musicPanelRepeatPlaylist?.text = "REPEAT PLAYLIST  ·  ${if (state.repeatPlaylist) "ON" else "OFF"}"
        musicPanelVinyl?.active = state.playing
        musicPanelTone?.active = state.playing
    }

    private fun stopMusicPanelRefresh() {
        musicPanelRefreshRunnable?.let(handler::removeCallbacks)
        musicPanelRefreshRunnable = null
        musicPanelOpen = false
        musicPanelVinyl?.active = false
        musicPanelTone?.active = false
        musicPanelNowPlaying = null
        musicPanelSubText = null
        musicPanelPlayPause = null
        musicPanelRepeatTrack = null
        musicPanelRepeatPlaylist = null
        musicPanelVinyl = null
        musicPanelTone = null
    }

    private fun activeNexusPackage(): String? {
        val profileId = GameSessionManager.currentProfileId ?: return null
        return GameProfileStore(context).loadAll().firstOrNull { it.id == profileId }?.packageName
    }

    private fun refreshNexusRuntime() {
        runCatching {
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_NEXUS_REFRESH
            })
        }.onFailure { showMessage("Nexus tidak dapat diperbarui: ${it.message ?: "service error"}") }
    }

    private fun renderNexusPanel() {
        if (!PremiumFeatureAccess.requireUnlocked(context, PremiumFeature.NEXUS)) return
        if (!ShizukuFeatureGate.requireReady(context, "Nexus")) return
        prepareAdvancedSubpanel("NEXUS · SEQUENTIAL AUTO TAP") { content ->
            val packageName = activeNexusPackage()
            if (packageName == null) {
                content.addView(sectionLabel("NO ACTIVE GAME"))
                content.addView(smallLabel("Mulai sesi game dari Library untuk mengelola template Nexus per aplikasi."))
                content.addView(smallActionButton("BACK TO ADVANCED TOOLS") { showAdvancedHome() })
                return@prepareAdvancedSubpanel
            }

            val templates = nexusStore.templatesForTrigger(packageName)
            val active = nexusStore.activeTemplate(packageName)
            val enabled = nexusStore.isEnabled(packageName)
            content.addView(sectionLabel("TEMPLATE LIBRARY · THIS GAME"))
            content.addView(smallLabel("Target Software: $packageName"))
            content.addView(smallLabel(if (enabled) {
                "NEXUS ON · ${active?.name ?: "template belum dipilih"}"
            } else {
                "NEXUS OFF · pilih template lalu aktifkan melalui Quick Toggles"
            }))
            content.addView(smallActionButton("＋  CREATE NEW TEMPLATE") { onEditNexus(null) })
            content.addView(sectionLabel("SAVED TEMPLATES · ${templates.size}"))
            if (templates.isEmpty()) {
                content.addView(smallLabel("Belum ada template untuk game ini. Buat dan atur sendiri, lalu simpan agar bisa dipakai kembali."))
            } else {
                templates.forEach { template ->
                    val isActive = active?.id == template.id
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(9), dp(8), dp(9), dp(8))
                        background = HudCutCornerDrawable(if (isActive) Color.parseColor("#0C2A33") else HUD_TILE, if (isActive) HUD_CYAN else HUD_BORDER, dp(12))
                    }
                    card.addView(smallLabel((if (isActive) "✓  " else "") + template.name))
                    card.addView(smallLabel("${template.triggerAppName} → ${template.targetAppName} · ${template.targets.size} targets"))
                    card.addView(smallLabel(template.targets.mapIndexed { index, target -> "${index + 1}. ${target.label} · ${target.delayBeforeMs} ms" }.joinToString("   ")))
                    val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    actions.addView(smallActionButton(if (isActive) "APPLIED" else "APPLY") {
                        if (nexusStore.setActiveTemplate(packageName, template.id)) {
                            refreshNexusRuntime()
                            showMessage("Template ${template.name} diterapkan")
                            renderNexusPanel()
                        } else showMessage("Template Nexus tidak dapat diterapkan")
                    }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(5) })
                    actions.addView(smallActionButton("EDIT") { onEditNexus(template.id) },
                        LinearLayout.LayoutParams(0, dp(36), 0.8f).apply { rightMargin = dp(5) })
                    actions.addView(smallActionButton("DELETE") {
                        nexusStore.deleteTemplate(template.id)
                        refreshNexusRuntime()
                        renderNexusPanel()
                    }, LinearLayout.LayoutParams(0, dp(36), 0.9f))
                    card.addView(actions)
                    content.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(8)
                    })
                }
            }
            content.addView(sectionLabel("ENGINE"))
            content.addView(smallLabel("Nexus memakai penyimpanan, overlay bubble, proses Shizuku, dan urutan eksekusi sendiri. Satu trigger menjalankan target 1 sampai terakhir satu per satu; tidak ada repeat."))
            content.addView(smallLabel("Catatan Android: target tap hanya diterima aplikasi yang sedang berada di layar depan. Tidak memakai Accessibility Service."))
        }
    }



    /** Hide the Floating Panel only while the independent Nexus editor owns the game screen. */
    fun hideForNexusEdit() {
        if (disposed || nexusEditTemporarilyHidden) return
        nexusEditTemporarilyHidden = true
        nexusRestoreExpandedPanel = expanded
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false, restoreUi = false)
        expanded = false
        setPanelMonitoringActive(false)
        collapseInProgress = false
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
    }

    /** Restore the previous Floating Panel state after Nexus editing is finished. */
    fun restoreAfterNexusEdit() {
        if (disposed) return
        val reopenExpanded = nexusRestoreExpandedPanel
        nexusEditTemporarilyHidden = false
        nexusRestoreExpandedPanel = false
        try {
            if (reopenExpanded) {
                expandPanel()
                handler.postDelayed({ if (!disposed && expanded) renderNexusPanel() }, 180L)
            } else if (windows.isEmpty()) {
                showEdgeIndicator()
            }
        } catch (_: Throwable) {
            expanded = false
            setPanelMonitoringActive(false)
            collapseInProgress = false
            stopPeriodicUpdates()
            removeAllWindows()
            clearPanelReferences()
        }
        handler.postDelayed({
            if (!disposed && !isIntentionalOverlayHide() && windows.isEmpty()) {
                runCatching { showEdgeIndicator() }
            }
        }, 400L)
    }

    /** Hide every Floating Panel window while the Trigger/Target editor owns the game screen. */
    fun hideForMacroEdit() {
        if (disposed || macroEditTemporarilyHidden) return
        macroEditTemporarilyHidden = true
        macroRestoreExpandedPanel = expanded
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false, restoreUi = false)
        expanded = false
        setPanelMonitoringActive(false)
        collapseInProgress = false
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
    }

    /** Restore the prior Floating Panel state after the Trigger editor closes. */
    fun restoreAfterMacroEdit() {
        if (disposed) return
        // Recovery is intentionally idempotent: it is safe to call after any editor failure path.
        val reopenExpanded = macroRestoreExpandedPanel
        macroEditTemporarilyHidden = false
        macroRestoreExpandedPanel = false
        try {
            if (reopenExpanded) {
                expandPanel()
                handler.postDelayed({ if (!disposed && expanded) renderMacroPanel() }, 180L)
            } else if (windows.isEmpty()) {
                showEdgeIndicator()
            }
        } catch (_: Throwable) {
            expanded = false
            setPanelMonitoringActive(false)
            collapseInProgress = false
            stopPeriodicUpdates()
            removeAllWindows()
            clearPanelReferences()
        }
        // WindowManager can briefly reject an addView while the game changes orientation/activity.
        // Retry the compact edge handle so the user never has to reopen CubeReactor manually.
        handler.postDelayed({
            if (!disposed && !isIntentionalOverlayHide() && windows.isEmpty()) {
                try {
                    expanded = false
                    setPanelMonitoringActive(false)
                    showEdgeIndicator()
                } catch (_: Throwable) { }
            }
        }, 350L)
        handler.postDelayed({
            if (!disposed && !isIntentionalOverlayHide() && windows.isEmpty()) {
                try { showEdgeIndicator() } catch (_: Throwable) { }
            }
        }, 1000L)
    }

    private fun renderQuickSystemPanel() = prepareAdvancedSubpanel("QUICK SYSTEM") { content ->
        quickSystemStatusViews.clear()
        content.addView(sectionLabel("WIRELESS"))
        addQuickSystemSwitchCard(content, "Wi-Fi", "wifi")
        addQuickSystemSwitchCard(content, "Bluetooth", "bluetooth")

        content.addView(sectionLabel("SCREEN & DISPLAY"))
        addQuickSystemSwitchCard(content, "Auto Rotate", "auto_rotate")
        addQuickSystemSwitchCard(content, "Auto Brightness", "auto_brightness")
        addQuickSystemSwitchCard(content, "Keep Screen On", "keep_screen")

        content.addView(sectionLabel("FOCUS"))
        addQuickSystemSwitchCard(content, "Do Not Disturb", "dnd")

        content.addView(sectionLabel("CAPTURE"))
        content.addView(toolRow("▧", "Screenshot sekarang", "Tangkap layar game langsung via Shizuku") { takeScreenshot() })
        content.addView(smallLabel("Status dibaca dari Android. Tombol ON/OFF hanya dikonfirmasi setelah perubahan sistem diperiksa."))
        refreshQuickSystemStatus()
    }

    private fun addQuickSystemSwitchCard(content: LinearLayout, title: String, key: String) {
        val name = when (key) {
            "wifi" -> "WI-FI"
            "bluetooth" -> "BLUETOOTH"
            "auto_rotate" -> "AUTO ROTATE"
            "auto_brightness" -> "AUTO BRIGHTNESS"
            "keep_screen" -> "KEEP SCREEN"
            "dnd" -> "DO NOT DISTURB"
            else -> title.uppercase(Locale.getDefault())
        }
        val status = smallLabel("$name · MEMERIKSA…")
        quickSystemStatusViews[key] = status
        content.addView(buildSystemSwitchCard(title, status,
            { setQuickSystem(key, true) }, { setQuickSystem(key, false) }))
        quickSystemState(key)?.let { setQuickSystemStatus(key, it) }
    }

    private fun buildSystemSwitchCard(title: String, status: TextView, enable: () -> Unit, disable: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(9), dp(8), dp(9))
            background = cardBackground()
        }
        val textBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(context).apply {
            text = title
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        textBox.addView(status)
        row.addView(textBox, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f))
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(smallActionButton("ON") { enable() }, LinearLayout.LayoutParams(dp(38), dp(32)))
        actions.addView(smallActionButton("OFF") { disable() }, LinearLayout.LayoutParams(dp(38), dp(32)).apply { leftMargin = dp(3) })
        row.addView(actions)
        return row.apply {
            layoutParams = LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
    }

    private fun quickSystemState(key: String): Boolean? = when (key) {
        "wifi", "bluetooth" -> null
        "dnd" -> if (DndController.isGranted(context)) DndController.isDndOn(context) else null
        "auto_brightness" -> AutoBrightnessController.isAutoOn(context)
        "keep_screen" -> KeepAwakeController.isHeld()
        "auto_rotate" -> RotationController.isAutoRotateOn(context)
        else -> null
    }

    private fun setQuickSystemStatus(key: String, enabled: Boolean?) {
        val name = when (key) {
            "wifi" -> "WI-FI"
            "bluetooth" -> "BLUETOOTH"
            "dnd" -> "DO NOT DISTURB"
            "auto_brightness" -> "AUTO BRIGHTNESS"
            "keep_screen" -> "KEEP SCREEN"
            "auto_rotate" -> "AUTO ROTATE"
            else -> key.uppercase(Locale.getDefault())
        }
        val state = when (enabled) {
            true -> "ON"
            false -> "OFF"
            null -> if (key == "dnd") "PERMISSION REQUIRED" else "UNAVAILABLE"
        }
        quickSystemStatusViews[key]?.text = "$name · $state"
    }

    private fun refreshQuickSystemStatus() {
        if (quickSystemBusy) return
        ioExecutor.execute {
            val wifi = QuickSystemController.readWifiEnabled(context)
            val bluetooth = QuickSystemController.readBluetoothEnabled(context)
            handler.post {
                setQuickSystemStatus("wifi", wifi)
                setQuickSystemStatus("bluetooth", bluetooth)
                listOf("dnd", "auto_brightness", "keep_screen", "auto_rotate").forEach { key ->
                    setQuickSystemStatus(key, quickSystemState(key))
                }
            }
        }
    }

    private fun setQuickSystem(which: String, enabled: Boolean) {
        if (quickSystemBusy) return
        quickSystemBusy = true
        val label = when (which) {
            "auto_rotate" -> "Auto Rotate"
            "auto_brightness" -> "Auto Brightness"
            "keep_screen" -> "Keep Screen On"
            "dnd" -> "Do Not Disturb"
            "wifi" -> "Wi-Fi"
            "bluetooth" -> "Bluetooth"
            else -> which
        }
        showMessage("${if (enabled) "Mengaktifkan" else "Menonaktifkan"} $label…")
        ioExecutor.execute {
            var success = false
            var requestDndPermission = false
            var requestWriteSettings = false
            when (which) {
                "wifi", "bluetooth" -> success = QuickSystemController.setEnabled(context, which, enabled)
                "dnd" -> {
                    if (!DndController.isGranted(context)) requestDndPermission = true
                    else success = runCatching { DndController.setDndOn(context, enabled) }.getOrDefault(false) &&
                        DndController.isDndOn(context) == enabled
                }
                "auto_brightness" -> {
                    if (!Settings.System.canWrite(context)) requestWriteSettings = true
                    else success = AutoBrightnessController.setAutoOn(context, enabled) &&
                        AutoBrightnessController.isAutoOn(context) == enabled
                }
                "auto_rotate" -> {
                    if (!Settings.System.canWrite(context)) requestWriteSettings = true
                    else success = RotationController.setAutoRotate(context, enabled) &&
                        RotationController.isAutoRotateOn(context) == enabled
                }
                "keep_screen" -> {
                    runCatching { KeepAwakeController.setKeepAwake(context, enabled) }
                    success = KeepAwakeController.isHeld() == enabled
                }
            }
            val wifi = if (which == "wifi" || which == "bluetooth") QuickSystemController.readWifiEnabled(context) else null
            val bluetooth = if (which == "wifi" || which == "bluetooth") QuickSystemController.readBluetoothEnabled(context) else null
            handler.post {
                quickSystemBusy = false
                if (which == "wifi" || which == "bluetooth") {
                    setQuickSystemStatus("wifi", wifi)
                    setQuickSystemStatus("bluetooth", bluetooth)
                } else {
                    setQuickSystemStatus(which, quickSystemState(which))
                }
                when {
                    requestDndPermission -> {
                        showMessage("Izinkan Notification Policy Access untuk memakai DND")
                        runCatching {
                            context.startActivity(DndController.requestAccessIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                    requestWriteSettings -> openWriteSettings()
                    success -> showMessage("$label ${if (enabled) "aktif" else "nonaktif"}")
                    else -> showMessage("$label gagal diubah; status sistem tidak terkonfirmasi")
                }
            }
        }
    }

    private fun renderMonitorPanel() = prepareAdvancedSubpanel("MONITOR SETTINGS") { content ->
        content.addView(sectionLabel("MONITOR HUD · INDICATOR CONTROLS"))
        content.addView(smallLabel("Atur indikator yang ditampilkan pada Monitor HUD. ON menampilkan metrik; OFF menyembunyikannya."))
        addToggle(content, "Monitor HUD", { isStatsOn() }) { onToggleStats() }

        addMetricToggle(content, "FPS", { monitorMetricsProvider().fps }, trackState = false) { m ->
            if (!m.fps && !ShizukuFeatureGate.requireReady(context, "FPS Monitor")) return@addMetricToggle
            onMonitorMetricsChanged(m.copy(fps = !m.fps))
        }
        addMetricToggle(content, "CPU USAGE", { monitorMetricsProvider().cpu }, trackState = false) { m ->
            onMonitorMetricsChanged(m.copy(cpu = !m.cpu))
        }
        addMetricToggle(content, "GPU CLOCK", { monitorMetricsProvider().gpu }, trackState = false) { m ->
            onMonitorMetricsChanged(m.copy(gpu = !m.gpu))
        }
        addMetricToggle(content, "RAM USAGE", { monitorMetricsProvider().ram }, trackState = false) { m ->
            onMonitorMetricsChanged(m.copy(ram = !m.ram))
        }
        addMetricToggle(content, "TEMPERATURE", { monitorMetricsProvider().temperature }, trackState = false) { m ->
            onMonitorMetricsChanged(m.copy(temperature = !m.temperature))
        }
        addMetricToggle(content, "BATTERY", { monitorMetricsProvider().battery }, trackState = false) { m ->
            onMonitorMetricsChanged(m.copy(battery = !m.battery))
        }
        addMetricToggle(content, "CLOCK", { monitorMetricsProvider().clock }, trackState = false) { m ->
            onMonitorMetricsChanged(m.copy(clock = !m.clock))
        }

        content.addView(smallLabel("Quick Toggles hanya mengendalikan Monitor HUD utama. Pilihan ON/OFF setiap indikator diatur dari halaman ini."))
    }

    private fun rebuildQuickTogglesContent() {
        val content = quickTogglesContent ?: return
        toggleLabels.clear()
        content.removeAllViews()
        buildQuickToggles(content)
        applyMmorpgTypeface(content)
    }

    private fun renderDeviceInfoPanel() = prepareAdvancedSubpanel("DEVICE INFO") { content ->
        val info = DeviceInfoProvider.collect(context)
        content.addView(sectionLabel("DEVICE"))
        listOf(
            "${info.manufacturer} ${info.model}",
            "Android ${info.androidVersion} · API ${info.sdkInt}",
            "CPU cores: ${info.cpuCores}",
            "RAM total: ${info.ramTotalMb} MB",
            "Display: ${info.screenWidthPx} × ${info.screenHeightPx} px · ${info.densityDpi} dpi",
            "Refresh: ${info.refreshRateHz} Hz",
            "GPU/OpenGL ES: ${info.glEsVersion}",
            "ABIs: ${info.abis.joinToString(", ")}"
        ).forEach { content.addView(smallLabel(it)) }
    }

    private fun renderThemePanel() {
        prepareAdvancedSubpanel("THEME STUDIO") { content ->
        val currentHex = prefs.getString("theme_accent", "#FF1744") ?: "#FF1744"
        val selected = GameSuiteTheme.accents.firstOrNull { it.hex.equals(currentHex, true) }
            ?: GameSuiteTheme.accents.first()
        val selectedColor = runCatching { Color.parseColor(selected.hex) }.getOrDefault(NEON)

        content.addView(sectionLabel("ARKCUBE SPECTRUM  /  COLOR ARCHITECTURE"))
        content.addView(smallLabel("A curated accent system. Setiap pilihan mengubah garis, indikator, meter, ikon, dan kontrol Floating Panel."))

        val preview = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = HudCutCornerDrawable(Color.rgb(12, 17, 25), selectedColor, dp(15))
            elevation = dp(5).toFloat()
        }
        preview.addView(TextView(context).apply {
            text = "ACTIVE COLOR PROFILE"
            textSize = 8f
            letterSpacing = 0.15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_MUTED)
        })
        preview.addView(TextView(context).apply {
            text = selected.name
            textSize = 19f
            letterSpacing = 0.08f
            typeface = rajdhaniBold
            setTextColor(Color.WHITE)
            setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.argb(130,
                Color.red(selectedColor), Color.green(selectedColor), Color.blue(selectedColor)))
            setPadding(0, dp(2), 0, dp(5))
        })
        val spectrum = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val previewColors = listOf("#FF1744", "#F2C85C", "#39FF6A", "#31C8FF", "#B56CFF", "#FF4FD8")
        previewColors.forEach { hex ->
            spectrum.addView(View(context).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(3).toFloat()
                    setColor(Color.parseColor(hex))
                }
            }, LinearLayout.LayoutParams(0, dp(5), 1f).apply { rightMargin = dp(3) })
        }
        preview.addView(spectrum)
        content.addView(preview, LinearLayout.LayoutParams(-1, dp(88)).apply {
            topMargin = dp(6)
            bottomMargin = dp(8)
        })

        val applyAccent: (GameSuiteTheme.Accent) -> Unit = { option ->
            prefs.edit().putString("theme_accent", option.hex).apply()
            windows.values.forEach { (view, _) -> applyThemeToTree(view) }
            coreEngineGaugeView?.setAccent(NEON)
            refreshToggleStates()
            showMessage("Tema ${option.name} diterapkan")
            renderThemePanel()
        }

        content.addView(sectionLabel("CURATED PALETTE  ·  ${GameSuiteTheme.accents.size} COLORS"))
        GameSuiteTheme.accents.groupBy { it.family }.forEach { (family, options) ->
            content.addView(smallLabel(family))
            val grid = GridLayout(context).apply {
                columnCount = 3
                useDefaultMargins = false
                alignmentMode = GridLayout.ALIGN_BOUNDS
            }
            options.forEach { option ->
                val optionColor = Color.parseColor(option.hex)
                val active = option.hex.equals(currentHex, true)
                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(5), dp(4), dp(5))
                    background = HudCutCornerDrawable(
                        if (active) Color.rgb(23, 29, 40) else Color.rgb(13, 18, 26),
                        if (active) optionColor else HUD_BORDER,
                        dp(10)
                    )
                    isClickable = true
                    isFocusable = true
                    addView(View(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(optionColor)
                            setStroke(dp(if (active) 2 else 1),
                                if (active) Color.WHITE else Color.argb(150,
                                    Color.red(optionColor), Color.green(optionColor), Color.blue(optionColor)))
                        }
                        elevation = dp(3).toFloat()
                    }, LinearLayout.LayoutParams(dp(23), dp(23)))
                    addView(TextView(context).apply {
                        text = option.name
                        textSize = 8f
                        maxLines = 1
                        gravity = Gravity.CENTER
                        letterSpacing = 0.015f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setTextColor(if (active) Color.WHITE else HUD_MUTED)
                        setPadding(0, dp(4), 0, 0)
                    })
                    if (active) addView(TextView(context).apply {
                        text = "SELECTED"
                        textSize = 6f
                        letterSpacing = 0.08f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setTextColor(optionColor)
                        setPadding(0, dp(2), 0, 0)
                    })
                    setOnClickListener { applyAccent(option) }
                }
                val params = GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f)
                ).apply {
                    width = 0
                    height = dp(62)
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
                grid.addView(tile, params)
            }
            content.addView(grid, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(5)
            })
        }
        content.addView(smallLabel("Pilihan disimpan otomatis dan diterapkan ke Floating Panel tanpa mengubah warna Game Mode hexagon."))
        }
    }

    private fun applyThemeToTree(view: View) {
        val accent = NEON
        val line = view.background as? GameSuiteLineDrawable
        if (line != null) view.background = line.withAccent(accent)
        val cut = view.background as? HudCutCornerDrawable
        if (cut != null) view.background = cut.withAccent(accent)
        val glow = view.background as? NeonGlowDrawable
        if (glow != null) view.background = glow.withGlow(accent)
        if (view is TextView && (view.tag == "gs-accent" || view.tag == "hud-label")) {
            view.setTextColor(accent)
            view.setShadowLayer(dp(5).toFloat(), 0f, 0f, Color.argb(54, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
        if (view is HudLineIconView) view.setTint(accent)
        if (view is BladeEnergyHandleView) view.setThemeAccent(accent)
        if (view is HudCpuGaugeView) view.setAccent(accent)
        if (view is NeonVerticalSliderView) view.setAccent(accent)
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) applyThemeToTree(view.getChildAt(index))
        }
    }

    private fun setLeftPanelFocusable(focusable: Boolean) {
        val entry = windows["left"] ?: return
        val layoutParams = entry.second
        val notFocusable = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val notTouchModal = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        layoutParams.flags = if (focusable) {
            (layoutParams.flags and notFocusable.inv()) or notTouchModal
        } else {
            (layoutParams.flags or notFocusable) and notTouchModal.inv()
        }
        layoutParams.softInputMode = if (focusable) {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        } else {
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        try { wm.updateViewLayout(entry.first, layoutParams) } catch (_: Exception) { }
        windows["right"]?.first?.visibility = if (focusable) View.GONE else View.VISIBLE
    }

    private fun finishNotesEditing() {
        val edit = notesEdit ?: return
        if (edit.hasFocus()) {
            try {
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(edit.windowToken, 0)
            } catch (_: Exception) { }
        }
        edit.clearFocus()
        setLeftPanelFocusable(false)
    }

    private fun takeScreenshot() {
        if (!ShizukuFeatureGate.requireReady(context, "Screenshot Capture")) return
        if (crosshairEditorActive) finishCrosshairEditor(save = false, restoreUi = false)
        if (screenshotInProgress) {
            showMessage("Screenshot sedang diproses…")
            return
        }
        screenshotInProgress = true
        finishNotesEditing()
        expanded = false
        setPanelMonitoringActive(false)
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
        // Give WindowManager a moment to detach the HUD before the shell screencap runs.
        handler.postDelayed({
            ScreenshotCapture.capture(context) { result ->
                screenshotInProgress = false
                if (!disposed && windows.isEmpty()) showEdgeIndicator()
                showMessage(result.message)
            }
        }, 220L)
    }

    private fun buildQuickToggles(content: LinearLayout) {
        quickToggleGrid = GridLayout(context).apply {
            columnCount = 2
            useDefaultMargins = false
            alignmentMode = GridLayout.ALIGN_BOUNDS
        }
        content.addView(quickToggleGrid, LinearLayout.LayoutParams(-1, -2))
        addToggle(content, "Sensitivity", { isSensitivityOn() }, compact = true) {
            if (!PremiumFeatureAccess.requireUnlocked(context, PremiumFeature.SENSITIVITY)) return@addToggle
            if (!SensitivitySettingsStore.load(context).enabled &&
                !ShizukuFeatureGate.requireReady(context, "Sensitivity")) return@addToggle
            onToggleSensitivity()
        }
        addToggle(content, "Nexus", { ShizukuFeatureGate.isReady() && (activeNexusPackage()?.let { nexusStore.isEnabled(it) } ?: false) }, compact = true) {
            val packageName = activeNexusPackage()
            if (packageName == null) {
                showMessage("Mulai sesi game dari Library sebelum mengaktifkan Nexus")
            } else {
                val next = !nexusStore.isEnabled(packageName)
                if (next && !PremiumFeatureAccess.requireUnlocked(context, PremiumFeature.NEXUS)) return@addToggle
                if (next && !ShizukuFeatureGate.requireReady(context, "Nexus")) return@addToggle
                if (next && nexusStore.activeTemplate(packageName) == null) {
                    showMessage("Pilih atau Apply template di Advanced Tools > Nexus terlebih dahulu")
                } else if (next && !ShizukuManager.hasBinder()) {
                    showMessage("Jalankan Shizuku terlebih dahulu untuk mengaktifkan Nexus")
                } else if (next && !ShizukuManager.hasPermission()) {
                    ShizukuManager.requestPermission()
                    showMessage("Berikan izin Shizuku kepada CubeReactor, lalu aktifkan Nexus kembali")
                } else {
                    nexusStore.setEnabled(packageName, next)
                    refreshNexusRuntime()
                    showMessage(if (next) "Nexus ON · Trigger siap" else "Nexus OFF · sequence dihentikan")
                }
            }
        }
        addToggle(content, "Macro", { ShizukuFeatureGate.isReady() && macroStore.isEnabled(GameSessionManager.currentProfileId) }, compact = true) {
            val profileId = GameSessionManager.currentProfileId
            val next = !macroStore.isEnabled(profileId)
            if (next && !ShizukuFeatureGate.requireReady(context, "Macro")) return@addToggle
            macroStore.setEnabled(profileId, next)
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_MACRO_REFRESH_TRIGGERS
            })
            showMessage(if (next) "Macro ON · Trigger aktif" else "Macro OFF · semua Trigger dihentikan")
        }
        addToggle(content, "Crosshair", { isCrosshairOn() }, compact = true) { onToggleCrosshair() }
        addToggle(content, "Monitor HUD", { isStatsOn() }, compact = true) { onToggleStats() }
        addToggle(content, "Stopwatch HUD", { isStopwatchOverlayOn() }, compact = true) {
            onToggleStopwatchOverlay()
        }
        addToggle(content, "Reactor Core", { isReactorCoreOn() }, compact = true) {
            onToggleReactorCore()
        }
    }

    private fun addToggle(
        content: LinearLayout,
        title: String,
        state: () -> Boolean,
        trackState: Boolean = true,
        compact: Boolean = false,
        action: () -> Unit
    ) {
        val tile = LinearLayout(context).apply {
            orientation = if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (compact) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER_VERTICAL
            setPadding(
                dp(if (compact) 11 else 11), dp(if (compact) 9 else 10),
                dp(if (compact) 9 else 9), dp(if (compact) 9 else 10)
            )
            minimumHeight = dp(if (compact) 68 else 48)
            background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))
            isClickable = true
            isFocusable = true
        }
        val label = TextView(context).apply {
            text = title
            textSize = 13f
            typeface = interMedium
            setTextColor(HUD_TEXT)
            maxLines = if (compact) 1 else 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = if (compact) Gravity.START else Gravity.CENTER_VERTICAL
        }
        val status = TextView(context).apply {
            textSize = 7f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(2), dp(3), dp(2))
            minWidth = dp(24)
            visibility = if (compact) View.GONE else View.VISIBLE
        }
        val iconKind = when (title) {
            "Sensitivity" -> "sensitivity"
                "Nexus" -> "nexus"
            "Macro" -> "macro"
            "Crosshair" -> "crosshair"
            "Monitor HUD" -> "monitor"
            "Reactor Core" -> "thermal"
            "Stopwatch HUD" -> "stopwatch"
            "Do Not Disturb" -> "moon"
            "Auto Brightness" -> "sun"
            "Keep Screen On" -> "display"
            "Auto Rotate" -> "rotate"
            else -> "info"
        }
        val icon = HudLineIconView(context, iconKind, HUD_MUTED)
        tile.addView(icon, LinearLayout.LayoutParams(dp(if (compact) 21 else 28), dp(if (compact) 21 else 28)).apply {
            if (compact) bottomMargin = dp(7) else rightMargin = dp(8)
        })
        if (compact) {
            tile.addView(label, LinearLayout.LayoutParams(-1, -2))
            tile.addView(status)
        } else {
            tile.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            tile.addView(status)
        }
        if (compact) {
            val grid = quickToggleGrid
            if (grid != null) {
                grid.addView(tile, GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f)
                ).apply {
                    width = 0
                    height = dp(68)
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
        } else {
            content.addView(tile, LinearLayout.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(7) })
        }
        if (trackState) toggleLabels[title] = status
        setToggleStatus(status, state())
        tile.setOnClickListener {
            animateTapFeedback(tile)
            action()
            setToggleStatus(status, state())
        }
    }

    private fun applyMmorpgTypeface(view: View) {
        if (view is TextView) {
            view.typeface = when (view.tag) {
                "hud-heading" -> rajdhaniBold
                "hud-label" -> rajdhaniSemiBold
                else -> interMedium
            }
        }
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) applyMmorpgTypeface(view.getChildAt(index))
        }
    }

    private fun sectionLabel(value: String) = TextView(context).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.16f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(HUD_CYAN)
        tag = "hud-label"
        setPadding(dp(4), dp(7), dp(4), dp(4))
    }

    private fun addMetricToggle(
        content: LinearLayout,
        title: String,
        state: () -> Boolean,
        trackState: Boolean = true,
        action: (MonitorMetrics) -> Unit
    ) {
        addToggle(content, title, state, trackState = trackState) { action(monitorMetricsProvider()) }
    }

    private fun setToggleStatus(view: TextView, enabled: Boolean) {
        view.text = if (enabled) "ON" else "OFF"
        view.setTextColor(if (enabled) HUD_CYAN else HUD_MUTED)
        val tile = view.parent as? LinearLayout
        tile?.background = HudCutCornerDrawable(
            if (enabled) Color.parseColor("#0C2A33") else HUD_TILE,
            if (enabled) HUD_CYAN else HUD_BORDER,
            dp(12)
        )
        val labelColor = if (enabled) Color.parseColor("#E6FBFF") else HUD_TEXT
        (tile?.getChildAt(0) as? HudLineIconView)?.setTint(labelColor)
        val titleView = tile?.getChildAt(1) as? TextView
        titleView?.setTextColor(labelColor)
        val title = titleView?.text?.toString() ?: "Quick toggle"
        tile?.contentDescription = title + " · " + if (enabled) "ON" else "OFF"
        tile?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun buildVolumeControl(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(2))
        }
        box.addView(HudLineIconView(context, "volume", HUD_MUTED), LinearLayout.LayoutParams(dp(22), dp(22)).apply {
            rightMargin = dp(5)
        })
        box.addView(TextView(context).apply {
            text = "VOLUME"; textSize = 10f; letterSpacing = 0.12f; setTextColor(HUD_MUTED); typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(dp(54), dp(36)))
        volumeSeek = SeekBar(context).apply {
            max = VolumeController.getMax(context, VolumeController.Stream.MEDIA).coerceAtLeast(1)
            progress = VolumeController.getCurrent(context, VolumeController.Stream.MEDIA).coerceIn(0, max)
            tintSeekBar(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val percent = (progress * 100f / max.coerceAtLeast(1)).toInt()
                    volumePercentText?.text = "$percent%"
                    if (fromUser) {
                        if (!VolumeController.setVolume(context, VolumeController.Stream.MEDIA, progress)) showMessage("Volume gagal diubah")
                        verticalVolumeSlider?.setValue(progress, false)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        box.addView(volumeSeek, LinearLayout.LayoutParams(0, dp(34), 1f))
        volumePercentText = TextView(context).apply {
            text = "${(volumeSeek?.progress ?: 0) * 100 / (volumeSeek?.max ?: 1)}%"
            textSize = 10f; setTextColor(Color.rgb(221, 221, 228)); gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }
        box.addView(volumePercentText, LinearLayout.LayoutParams(dp(44), dp(36)))
        return box
    }

    private fun buildBrightnessControl(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(2))
        }
        box.addView(HudLineIconView(context, "sun", HUD_CYAN), LinearLayout.LayoutParams(dp(22), dp(22)).apply {
            rightMargin = dp(5)
        })
        brightnessLabel = TextView(context).apply {
            text = "CAHAYA"; textSize = 10f; letterSpacing = 0.12f; setTextColor(HUD_MUTED); typeface = android.graphics.Typeface.DEFAULT_BOLD
            setOnClickListener { if (!BrightnessController.isGranted(context)) openWriteSettings() }
        }
        box.addView(brightnessLabel, LinearLayout.LayoutParams(dp(54), dp(36)))
        brightnessSeek = SeekBar(context).apply {
            max = 255
            progress = (BrightnessController.getCurrent(context) ?: 0).coerceIn(0, 255)
            isEnabled = BrightnessController.isGranted(context)
            tintSeekBar(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val percent = (progress * 100f / 255f).toInt()
                    brightnessPercentText?.text = "$percent%"
                    if (fromUser) {
                        if (!BrightnessController.setCurrent(context, progress)) {
                            showMessage("Izinkan WRITE_SETTINGS untuk mengubah brightness")
                            openWriteSettings()
                        }
                        verticalBrightnessSlider?.setValue(progress, false)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        box.addView(brightnessSeek, LinearLayout.LayoutParams(0, dp(34), 1f))
        brightnessPercentText = TextView(context).apply {
            text = "${((brightnessSeek?.progress ?: 0) * 100f / 255f).toInt()}%"
            textSize = 10f; setTextColor(Color.rgb(221, 221, 228)); gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }
        box.addView(brightnessPercentText, LinearLayout.LayoutParams(dp(44), dp(36)))
        return box
    }

    private fun tintSeekBar(seek: SeekBar) {
        seek.progressTintList = android.content.res.ColorStateList.valueOf(HUD_CYAN)
        seek.thumbTintList = android.content.res.ColorStateList.valueOf(HUD_CYAN)
        seek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(HUD_BORDER)
        seek.minimumHeight = dp(34)
    }

    private fun toolRow(icon: String, title: String, subtitle: String, action: () -> Unit): View {
        val kind = when {
            title.contains("Quick System", true) -> "gear"
            title.contains("Monitor", true) -> "monitor"
            title.contains("Refresh", true) -> "refresh"
            title.contains("Nexus", true) -> "nexus"
            title.contains("Macro", true) -> "macro"
            title.contains("Sensitivity", true) -> "touch"
            title.contains("Device", true) -> "device"
            title.contains("Music", true) -> "music"
            title.contains("Theme", true) -> "palette"
            title.contains("Network", true) -> "net"
            title.contains("Crosshair", true) || title.contains("Aim", true) -> "aim"
            title.contains("Thermal", true) -> "thermal"
            title.contains("Timer", true) -> "stopwatch"
            else -> "wrench"
        }
        return hudShortcutCard(kind, title, subtitle, action).apply {
            layoutParams = LinearLayout.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                dp(60)
            ).apply { bottomMargin = dp(7) }
        }
    }

    private fun smallLabel(value: String) = TextView(context).apply {
        text = value
        textSize = 10f
        typeface = interMedium
        setTextColor(HUD_MUTED)
        setPadding(dp(4), dp(5), dp(4), dp(5))
    }

    private fun smallActionButton(label: String, action: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 11f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(HUD_TEXT)
        setPadding(dp(5), dp(6), dp(5), dp(6))
        background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))
        isClickable = true
        isFocusable = true
        minimumHeight = dp(44)
        setOnClickListener { animateTapFeedback(this); action() }
    }

    private fun animateTapFeedback(view: View) {
        view.animate().cancel()
        view.scaleX = 0.96f
        view.scaleY = 0.96f
        view.animate().scaleX(1f).scaleY(1f)
            .setDuration(145L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    private fun openCrosshairEditor() {
        if (crosshairEditorActive) return
        if (GameSessionManager.currentProfileId == null) {
            showMessage("Tidak ada sesi game aktif untuk mengedit crosshair")
            return
        }
        finishNotesEditing()
        val candidate = currentCrosshairStyle()
        if (!onBeginCrosshairEdit(candidate)) {
            showMessage("Crosshair tidak bisa ditampilkan. Periksa izin overlay CubeReactor.")
            return
        }

        crosshairEditRestoreExpandedPanel = expanded
        editingCrosshairStyle = candidate
        crosshairEditorActive = true
        expanded = false
        setPanelMonitoringActive(false)
        collapseInProgress = false
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()

        val safe = safeDisplayBounds()
        val density = context.resources.displayMetrics.density.coerceAtLeast(0.1f)
        val safeWidthDp = (safe.width() / density).toInt()
        val safeHeightDp = (safe.height() / density).toInt()
        val editorWidthDp = (if (isLandscape()) 306 else 380).coerceAtMost(safeWidthDp - 20).coerceAtLeast(220)
        val editorHeightDp = (if (isLandscape()) 390 else 470).coerceAtMost(safeHeightDp - 20).coerceAtLeast(240)
        val editor = buildCrosshairEditorView()
        if (!addWindow("crosshair_editor", editor, overlayParams(
                dp(editorWidthDp),
                dp(editorHeightDp),
                Gravity.BOTTOM or Gravity.END,
                x = dp(12),
                y = dp(12),
                extraFlags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            ))
        ) {
            crosshairEditorActive = false
            onCancelCrosshairEdit()
            clearPanelReferences()
            if (crosshairEditRestoreExpandedPanel) expandPanel() else showEdgeIndicator()
            crosshairEditRestoreExpandedPanel = false
            showMessage("Editor Crosshair gagal dibuka")
            return
        }
        editor.animate().alpha(1f).setDuration(340L)
            .setInterpolator(DecelerateInterpolator(1.5f)).start()
    }

    /**
     * Compact Live Editor dock. The game remains visible outside this card; the real reticle
     * is moved directly on the game through the separate CrosshairOverlayView window.
     */
    private fun buildCrosshairEditorView(): LinearLayout {
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))
            isClickable = true
            isFocusable = false
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleBox.addView(TextView(context).apply {
            text = "LIVE CROSSHAIR EDITOR"
            textSize = 12f
            letterSpacing = 0.09f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_TEXT)
        })
        titleBox.addView(TextView(context).apply {
            text = "DRAG THE RETICLE DIRECTLY IN-GAME"
            textSize = 7.5f
            letterSpacing = 0.08f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_MUTED)
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(titleBox, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(TextView(context).apply {
            text = "LIVE"
            textSize = 8f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_CYAN)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = HudCutCornerDrawable(HUD_TILE, HUD_CYAN, dp(8))
        })
        shell.addView(header, LinearLayout.LayoutParams(-1, dp(34)))

        editorPositionLabel = TextView(context).apply {
            text = "POSITION  ·  X ${editingCrosshairStyle.offsetXDp}  /  Y ${editingCrosshairStyle.offsetYDp}"
            textSize = 8f
            letterSpacing = 0.08f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(HUD_MUTED)
            setPadding(dp(2), dp(4), dp(2), dp(5))
        }
        shell.addView(editorPositionLabel)

        val controlsScroll = ScrollView(context).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(1), dp(2), dp(1), dp(5))
        }
        controlsScroll.addView(controls)
        controls.addView(sectionLabel("RETICLE SHAPE"))
        val shapes = listOf(
            CrosshairShape.DOT,
            CrosshairShape.CROSS,
            CrosshairShape.CIRCLE,
            CrosshairShape.MINIMAL_DOT,
            CrosshairShape.FOUR_LINE
        )
        val shapeRowOne = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val shapeRowTwo = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        shapes.forEachIndexed { index, shape ->
            val tile = FrameLayout(context).apply {
                background = HudCutCornerDrawable(
                    if (editingCrosshairStyle.shape == shape) Color.parseColor("#0C2A33") else HUD_TILE,
                    if (editingCrosshairStyle.shape == shape) HUD_CYAN else HUD_BORDER, dp(10)
                )
                contentDescription = "Pilih bentuk crosshair ${index + 1}"
                isClickable = true
                isFocusable = true
            }
            tile.addView(CrosshairDrawView(context).apply {
                style = editingCrosshairStyle.copy(
                    shape = shape,
                    sizeDp = 22,
                    thicknessDp = editingCrosshairStyle.thicknessDp.coerceIn(1, 4)
                )
            }, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
            tile.setOnClickListener {
                updateEditingStyle(editingCrosshairStyle.copy(shape = shape))
                for (i in 0 until (shapeRowOne.childCount + shapeRowTwo.childCount)) {
                    val target = if (i < shapeRowOne.childCount) shapeRowOne.getChildAt(i)
                        else shapeRowTwo.getChildAt(i - shapeRowOne.childCount)
                    target.background = HudCutCornerDrawable(
                        if (i == index) Color.parseColor("#0C2A33") else HUD_TILE,
                        if (i == index) HUD_CYAN else HUD_BORDER, dp(10)
                    )
                }
            }
            val targetRow = if (index < 3) shapeRowOne else shapeRowTwo
            targetRow.addView(tile, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginEnd = dp(5)
                bottomMargin = dp(4)
            })
        }
        controls.addView(shapeRowOne)
        controls.addView(shapeRowTwo)

        controls.addView(sectionLabel("COLOR"))
        val palette = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val paletteHex = listOf("#FF1744", "#39FF6A", "#3AA7FF", "#F2C85C", "#FFFFFF", "#FF00FF")
        paletteHex.forEach { hex ->
            val swatch = View(context)
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(hex))
                val selected = editingCrosshairStyle.colorHex.equals(hex, true)
                setStroke(dp(if (selected) 2 else 1), if (selected) Color.WHITE else Color.argb(90, 255, 255, 255))
            }
            swatch.contentDescription = "Pilih warna $hex"
            swatch.isClickable = true
            swatch.setOnClickListener {
                updateEditingStyle(editingCrosshairStyle.copy(colorHex = hex))
                for (i in 0 until palette.childCount) {
                    val selected = paletteHex[i].equals(hex, true)
                    palette.getChildAt(i).background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor(paletteHex[i]))
                        setStroke(dp(if (selected) 2 else 1), if (selected) Color.WHITE else Color.argb(90, 255, 255, 255))
                    }
                }
            }
            palette.addView(swatch, LinearLayout.LayoutParams(dp(25), dp(25)).apply {
                marginEnd = dp(8)
                topMargin = dp(3)
                bottomMargin = dp(4)
            })
        }
        controls.addView(palette)

        addEditorSlider(controls, "SIZE", 6, 72, editingCrosshairStyle.sizeDp) {
            updateEditingStyle(editingCrosshairStyle.copy(sizeDp = it))
        }
        addEditorSlider(controls, "THICKNESS", 1, 10, editingCrosshairStyle.thicknessDp) {
            updateEditingStyle(editingCrosshairStyle.copy(thicknessDp = it))
        }
        addEditorSlider(controls, "OPACITY", 0, 100, editingCrosshairStyle.opacityPercent) {
            updateEditingStyle(editingCrosshairStyle.copy(opacityPercent = it))
        }
        addEditorSlider(controls, "ROTATION", 0, 360, editingCrosshairStyle.rotationDeg.toInt()) {
            updateEditingStyle(editingCrosshairStyle.copy(rotationDeg = it.toFloat()))
        }
        shell.addView(controlsScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        footer.addView(smallActionButton("CANCEL") { finishCrosshairEditor(save = false) },
            LinearLayout.LayoutParams(0, dp(40), 0.72f).apply { marginEnd = dp(7) })
        footer.addView(smallActionButton("SAVE & LOCK") { finishCrosshairEditor(save = true) },
            LinearLayout.LayoutParams(0, dp(40), 1.28f))
        shell.addView(footer, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
        return shell
    }

    private fun addEditorSlider(
        content: LinearLayout,
        label: String,
        minValue: Int,
        maxValue: Int,
        initialValue: Int,
        onChanged: (Int) -> Unit
    ): SeekBar {
        val title = smallLabel("$label · $initialValue")
        content.addView(title)
        val seek = SeekBar(context).apply {
            max = maxValue - minValue
            progress = (initialValue - minValue).coerceIn(0, max)
            tintSeekBar(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val value = minValue + progress
                        title.text = "$label · $value"
                        onChanged(value)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        content.addView(seek, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(34)))
        seek.tag = title
        return seek
    }

    private fun updateEditingStyle(style: CrosshairStyle) {
        if (!crosshairEditorActive) return
        editingCrosshairStyle = style
        onUpdateCrosshairEdit(style)
        crosshairPreviewView?.style = style
        editorPositionLabel?.text = "POSITION  ·  X ${style.offsetXDp}  /  Y ${style.offsetYDp}"
    }

    fun onCrosshairMovePosition(style: CrosshairStyle) {
        if (!crosshairEditorActive) return
        editingCrosshairStyle = style
        editorPositionLabel?.text = "POSITION  ·  X ${style.offsetXDp}  /  Y ${style.offsetYDp}"
    }

    /** Close after game switch without restoring the previous session's reticle. */
    fun exitCrosshairEditorExternally() {
        if (!crosshairEditorActive) return
        val restoreExpanded = crosshairEditRestoreExpandedPanel
        crosshairEditorActive = false
        removeWindow("crosshair_editor")
        crosshairPreviewView = null
        editorPositionLabel = null
        crosshairEditRestoreExpandedPanel = false
        expanded = false
        setPanelMonitoringActive(false)
        collapseInProgress = false
        clearPanelReferences()
        if (restoreExpanded) expandPanel() else showEdgeIndicator()
    }

    private fun finishCrosshairEditor(
        save: Boolean,
        @Suppress("UNUSED_PARAMETER") rebuild: Boolean = true,
        restoreUi: Boolean = true
    ) {
        if (!crosshairEditorActive) return
        val restoreExpanded = crosshairEditRestoreExpandedPanel
        if (save) {
            val overlayVisible = onSaveCrosshairEdit(editingCrosshairStyle)
            showMessage(if (overlayVisible) "Crosshair disimpan dan dikunci" else "Profil tersimpan, tetapi overlay tidak dapat ditampilkan")
        } else {
            onCancelCrosshairEdit()
            showMessage("Perubahan crosshair dibatalkan")
        }
        crosshairEditorActive = false
        removeWindow("crosshair_editor")
        crosshairPreviewView = null
        editorPositionLabel = null
        crosshairEditRestoreExpandedPanel = false
        expanded = false
        setPanelMonitoringActive(false)
        collapseInProgress = false
        clearPanelReferences()
        if (restoreUi) {
            if (restoreExpanded) expandPanel() else showEdgeIndicator()
        }
    }

    private fun openWriteSettings() {
        if (!Settings.System.canWrite(context)) {
            showMessage("Aktifkan izin Modify system settings untuk mengubah brightness")
            try {
                context.startActivity(BrightnessController.requestAccessIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                showMessage("Buka Setelan Android → Aplikasi → CubeReactor → Modify system settings")
            }
        }
    }

    private fun showMessage(message: String) {
        handler.post {
            messageDismiss?.let(handler::removeCallbacks)
            removeWindow("system_message")
            val banner = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(11))
                background = HudCutCornerDrawable(Color.rgb(27, 8, 15), Color.rgb(255, 54, 84), dp(12))
                elevation = dp(18).toFloat()
                isClickable = false
                isFocusable = false
            }
            banner.addView(TextView(context).apply {
                text = "CUBEREACTOR  /  SYSTEM NOTIFICATION"
                textSize = 9f
                letterSpacing = .13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(255, 92, 119))
                maxLines = 1
            })
            banner.addView(TextView(context).apply {
                text = message
                textSize = 12f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setTextColor(Color.WHITE)
                setPadding(0, dp(4), 0, 0)
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val safe = safeDisplayBounds()
            val width = (safe.width() - dp(24)).coerceAtLeast(dp(220))
            val params = overlayParams(
                width,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                y = dp(14),
                extraFlags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            )
            if (addWindow("system_message", banner, params)) {
                banner.animate().alpha(1f).translationY(0f).setDuration(180L).start()
                val dismiss = Runnable { removeWindow("system_message") }
                messageDismiss = dismiss
                handler.postDelayed(dismiss, 3600L)
            } else {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startPeriodicUpdates() {
        stopPeriodicUpdates()
        val runnable = object : Runnable {
            override fun run() {
                if (!expanded || !panelMonitoringActive) return
                updateMetrics()
                stopwatchText?.text = "STOPWATCH HUD  ·  ${if (isStopwatchOverlayOn()) "VISIBLE" else "HIDDEN"}  ·  ${stopwatch.formatted()}"
                gameTimerText?.text = "Play time ${gameTimer.formatted()}"
                if (!stopwatch.isRunning()) { /* state text remains truthful; user can start it */ }
                brightnessLabel?.text = "Brightness"
                brightnessSeek?.let { seek ->
                    seek.isEnabled = BrightnessController.isGranted(context)
                    if (!seek.isPressed) BrightnessController.getCurrent(context)?.let {
                        seek.progress = it.coerceIn(0, seek.max)
                        verticalBrightnessSlider?.setValue(it, false)
                        brightnessPercentText?.text = "${(it * 100f / 255f).toInt()}%"
                    }
                }
                volumeSeek?.let { seek ->
                    if (!seek.isPressed) {
                        val current = VolumeController.getCurrent(context, VolumeController.Stream.MEDIA).coerceIn(0, seek.max)
                        seek.progress = current
                        verticalVolumeSlider?.setValue(current, false)
                        volumePercentText?.text = "${(current * 100f / seek.max.coerceAtLeast(1)).toInt()}%"
                    }
                }
                verticalBrightnessSlider?.isEnabled = BrightnessController.isGranted(context)
                refreshToggleStates()
                refreshNetworkPanel()
                requestFpsUpdate()
                handler.postDelayed(this, 2000L)
            }
        }
        updateRunnable = runnable
        handler.post(runnable)
    }

    private fun setPanelMonitoringActive(active: Boolean) {
        if (panelMonitoringActive == active) return
        panelMonitoringActive = active
        if (!active) {
            telemetryGeneration++
            metricsReadToken++
            fpsReadToken++
            metricsReadInProgress = false
            fpsReadInProgress = false
            statsReader.resetCpuBaseline()
            lastTelemetrySnapshot = null
            lastReportedFps = null
            stopPeriodicUpdates()
        }
        runCatching { onPanelMonitoringChanged(active) }
    }

    private fun stopPeriodicUpdates() {
        updateRunnable?.let { handler.removeCallbacks(it) }
        updateRunnable = null
    }

    private fun updateMetrics() {
        if (!expanded || !panelMonitoringActive || metricsReadInProgress) return
        metricsReadInProgress = true
        val generation = telemetryGeneration
        val token = ++metricsReadToken
        ioExecutor.execute {
            var snap = statsReader.snapshot(null)
            if (snap.cpuUsagePercent == null || (snap.cpuTempC == null && snap.batteryTempC == null)) {
                val shellTelemetry = if (PrivilegedExec.isAvailable()) {
                    PrivilegedExec.run("cat /proc/stat; echo __GS_THERMAL__; dumpsys thermalservice")
                } else null
                if (shellTelemetry != null) {
                    val procLine = shellTelemetry.substringBefore("__GS_THERMAL__")
                        .lineSequence().firstOrNull { it.startsWith("cpu ") }
                    val thermalDump = shellTelemetry.substringAfter("__GS_THERMAL__", "")
                    snap = statsReader.snapshot(null, procLine, thermalDump)
                    if (snap.cpuUsagePercent == null && procLine != null) {
                        try { Thread.sleep(140L) } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                        }
                        val nextProcLine = PrivilegedExec.run("cat /proc/stat")
                            ?.lineSequence()?.firstOrNull { it.startsWith("cpu ") }
                        if (nextProcLine != null) snap = statsReader.snapshot(null, nextProcLine, thermalDump)
                    }
                }
            }
            handler.post {
                if (token != metricsReadToken) return@post
                metricsReadInProgress = false
                if (!expanded || !panelMonitoringActive || generation != telemetryGeneration) return@post
                lastTelemetrySnapshot = snap
                coreEngineGaugeView?.setUsage(snap.cpuUsagePercent)
                // Sensor source stays internal; the compact stat tile displays only temperature.
                val temp = when {
                    snap.batteryTempC != null -> "%.0f°".format(Locale.US, snap.batteryTempC)
                    snap.cpuTempC != null -> "%.0f°".format(Locale.US, snap.cpuTempC)
                    else -> "—°"
                }
                temperatureValueText?.text = temp
                clockValueText?.text = gameTimer.formatted()
            }
        }
    }

    private fun requestFpsUpdate() {
        val now = System.currentTimeMillis()
        if (fpsReadInProgress || !expanded || !panelMonitoringActive || now - lastFpsReadAt < 2500L) return
        lastFpsReadAt = now
        fpsReadInProgress = true
        val generation = telemetryGeneration
        val token = ++fpsReadToken
        ioExecutor.execute {
            val fps = try {
                val profilePackage = GameSessionManager.currentProfileId?.let { id ->
                    GameProfileStore(context).loadAll().firstOrNull { it.id == id }?.packageName
                }
                val foreground = profilePackage
                    ?: ForegroundAppDetector.detect(context).packageName
                    ?: if (PrivilegedExec.isAvailable()) PrivilegedExec.foregroundPackage() else null
                foreground?.let { PrivilegedExec.estimateFps(it) }
            } catch (_: Exception) { null }
            handler.post {
                if (token != fpsReadToken) return@post
                fpsReadInProgress = false
                if (expanded && panelMonitoringActive && generation == telemetryGeneration) {
                    lastReportedFps = fps?.toFloat()
                    fpsValueText?.text = fps?.toString() ?: "—"
                }
            }
        }
    }

    fun refreshAll() {
        if (!expanded || !panelMonitoringActive) return
        refreshToggleStates()
        updateMetrics()
        refreshNetworkPanel()
    }

    private fun refreshToggleStates() {
        toggleLabels["Sensitivity"]?.let { setToggleStatus(it, isSensitivityOn()) }
        toggleLabels["Nexus"]?.let { setToggleStatus(it, activeNexusPackage()?.let { pkg -> nexusStore.isEnabled(pkg) } ?: false) }
        toggleLabels["Macro"]?.let { setToggleStatus(it, macroStore.isEnabled(GameSessionManager.currentProfileId)) }
        toggleLabels["Crosshair"]?.let { setToggleStatus(it, isCrosshairOn()) }
        toggleLabels["Monitor HUD"]?.let { setToggleStatus(it, isStatsOn()) }
        // Android system switches refresh inside Advanced Tools → Quick System.
    }

    private fun hudShortcutCard(
        icon: String,
        title: String,
        subtitle: String,
        action: () -> Unit
    ): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8))
            background = HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44)
            setOnClickListener { animateTapFeedback(this); action() }
        }
        card.addView(HudLineIconView(context, icon, HUD_CYAN), LinearLayout.LayoutParams(dp(23), dp(23)).apply {
            rightMargin = dp(9)
        })
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        text.addView(TextView(context).apply {
            this.text = title
            textSize = 14f
            typeface = interMedium
            setTextColor(HUD_TEXT)
            maxLines = 1
        })
        text.addView(TextView(context).apply {
            this.text = subtitle
            textSize = 11f
            typeface = interMedium
            setTextColor(HUD_MUTED)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        card.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        return card
    }

    private fun panelBackground(radius: Int = 14): Drawable =
        HudCutCornerDrawable(HUD_PANEL, HUD_BORDER, dp(14))

    private fun cardBackground(): Drawable =
        HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))

    private fun glassRowBackground(): Drawable =
        HudCutCornerDrawable(HUD_TILE, HUD_BORDER, dp(12))

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(color)
    }

    fun hide() {
        stopMusicPanelRefresh()
        GameSuiteMusicPlayer.stopIfOwner(context, GameSuiteMusicPlayer.OWNER_GAME)
        disposed = true
        sensitivityOverlayActive = false
        sensitivityRestoreExpandedPanel = false
        sensitivityAdvancedView = null
        gameModeOverlayActive = false
        gameModeRestoreExpandedPanel = false
        gameModeOverlayView = null
        macroEditTemporarilyHidden = false
        macroRestoreExpandedPanel = false
        nexusEditTemporarilyHidden = false
        nexusRestoreExpandedPanel = false
        collapseInProgress = false
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false, restoreUi = false)
        expanded = false
        setPanelMonitoringActive(false)
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
        unregisterConfigurationReceiver()
        releaseCodexSfx()
        try { ioExecutor.shutdownNow() } catch (_: Exception) { }
    }

}

/**
 * Lightweight, self-contained signal visual for Network Intelligence.
 * The animation is cancelled as soon as the page leaves the overlay hierarchy.
 */
private class NetworkPulseView(
    context: Context,
    private val accentColor: Int
) : View(context) {
    private var phase = 0f
    private var pulseAnimator: ValueAnimator? = null
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * resources.displayMetrics.density
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accentColor
    }
    private val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        color = accentColor
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (pulseAnimator != null) return
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val outer = min(width, height) * 0.43f
        for (index in 0..2) {
            val progress = (phase + index / 3f) % 1f
            ringPaint.color = accentColor
            ringPaint.alpha = (78f * (1f - progress)).toInt().coerceIn(0, 78)
            canvas.drawCircle(cx, cy, outer * (0.22f + 0.76f * progress), ringPaint)
        }
        ringPaint.alpha = 54
        canvas.drawCircle(cx, cy, outer * 0.48f, ringPaint)
        corePaint.alpha = 34
        canvas.drawCircle(cx, cy, outer * 0.34f, corePaint)
        corePaint.alpha = 235
        canvas.drawCircle(cx, cy, outer * 0.16f, corePaint)

        tracePaint.alpha = 170
        val orbitRadius = outer * 0.68f
        val angle = phase * (Math.PI.toFloat() * 2f)
        val pointX = cx + kotlin.math.cos(angle) * orbitRadius
        val pointY = cy + kotlin.math.sin(angle) * orbitRadius
        canvas.drawLine(cx, cy, pointX, pointY, tracePaint)
        tracePaint.alpha = 95
        canvas.drawArc(
            cx - orbitRadius, cy - orbitRadius,
            cx + orbitRadius, cy + orbitRadius,
            -110f + phase * 360f, 72f, false, tracePaint
        )
    }
}

/** Static, low-cost graphite border with two short neon light strokes. */
private class NeonGlowDrawable(
    private val radiusPx: Float,
    private val strokePx: Float,
    private val fillColor: Int,
    private val glowColor: Int
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    // Match the reference: a quiet graphite chassis, not a continuous red neon tube.
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(72, 78, 90)
        alpha = 150
        strokeWidth = strokePx
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = glowColor
        alpha = 208
        strokeWidth = strokePx * 1.15f
        strokeCap = Paint.Cap.ROUND
    }
    private val accentGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = glowColor
        alpha = 35
        strokeWidth = strokePx * 2.2f
        strokeCap = Paint.Cap.ROUND
    }

    override fun draw(canvas: Canvas) {
        val rect = RectF(bounds).apply { inset(strokePx * 2.2f, strokePx * 2.2f) }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, outlinePaint)

        // Only two short sections glow red; the rest remains dark graphite.
        val outlinePath = Path().apply {
            addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
        }
        val measure = PathMeasure(outlinePath, false)
        val length = measure.length
        if (length > 0f) {
            // Two fixed accent cuts preserve the graphite-first reference.
            val accents = arrayOf(0.035f to 0.135f, 0.535f to 0.605f)
            accents.forEach { (startFraction, endFraction) ->
                val segment = Path()
                measure.getSegment(length * startFraction, length * endFraction, segment, true)
                canvas.drawPath(segment, accentGlowPaint)
                canvas.drawPath(segment, accentPaint)
            }

        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        outlinePaint.alpha = (150 * alpha / 255).coerceIn(0, 255)
        accentPaint.alpha = (208 * alpha / 255).coerceIn(0, 255)
        accentGlowPaint.alpha = (35 * alpha / 255).coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        outlinePaint.colorFilter = colorFilter
        accentPaint.colorFilter = colorFilter
        accentGlowPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    fun withGlow(color: Int): NeonGlowDrawable = NeonGlowDrawable(radiusPx, strokePx, fillColor, color)

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
