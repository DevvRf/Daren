package com.gamespace.app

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
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.graphics.ColorFilter
import android.graphics.drawable.GradientDrawable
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
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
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
import kotlin.math.max
import kotlin.math.min
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Game Suite dual-sidebar in-game HUD. All Floating Panel destinations are
 * rendered as overlay subpanels; no panel action starts a Game Suite Activity.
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
    private val isSensitivityOn: () -> Boolean = { SensitivitySettingsStore.load(context).enabled },
    private val onToggleSensitivity: () -> Unit = {},
    private val onSensitivityChanged: (SensitivitySettings) -> Unit = {},
    private val isDragOn: () -> Boolean = { DragSettingsStore.load(context, GameSessionManager.currentProfileId).enabled },
    private val onToggleDrag: () -> Unit = {},
    private val onDragSettingsChanged: (DragSettings) -> Unit = {},
    private val onEditDrag: () -> Unit = {},
    private val onRecoveryEligibilityChanged: (Boolean) -> Unit = {},
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val statsReader = SystemStatsReader(context)
    private val macroStore = MacroStore(context)
    private val prefs = context.getSharedPreferences("gamesuite_floating_panel", Context.MODE_PRIVATE)
    private val windows = linkedMapOf<String, Pair<View, WindowManager.LayoutParams>>()

    private var expanded = false
    private var updateRunnable: Runnable? = null
    private var metricsText: TextView? = null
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
    private var quickTogglesContent: LinearLayout? = null
    private var crosshairEditorActive = false
    private var editingCrosshairStyle = CrosshairStyle()
    private var editorPositionLabel: TextView? = null
    private var shortcutContainer: LinearLayout? = null
    private var shortcutDeleteMode = false
    private var wifiStatusText: TextView? = null
    private var bluetoothStatusText: TextView? = null
    private var refreshRateStatusText: TextView? = null
    private var quickSystemBusy = false
    private var macroEditTemporarilyHidden = false
    private var macroRestoreExpandedPanel = false
    private var voiceStatusText: TextView? = null
    private var voiceRecordedPcm: ShortArray? = null
    private var sensitivityDraft: SensitivitySettings? = null
    private var sensitivityOverlayActive = false
    private var sensitivityRestoreExpandedPanel = false
    private var dragEditTemporarilyHidden = false
    private var dragEditRestoreExpandedPanel = false
    private var sensitivityAdvancedView: SensitivityAdvancedOverlay? = null
    private var leftFooterControl: View? = null
    private var voiceEffect: String = "NORMAL"
    private val ioExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "gamesuite-floating-tools").apply { isDaemon = true }
    }
    private val NEON: Int
        get() = try {
            Color.parseColor(prefs.getString("theme_accent", "#FF1744") ?: "#FF1744")
        } catch (_: Exception) {
            Color.rgb(255, 23, 68)
        }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()
    private fun isLandscape(): Boolean = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** True while another full-screen editor intentionally owns the game screen. */
    private fun isIntentionalOverlayHide(): Boolean =
        macroEditTemporarilyHidden || screenshotInProgress || sensitivityOverlayActive || dragEditTemporarilyHidden

    /** Publish a thread-safe recovery hint; actual WindowManager work stays on the main thread. */
    private fun notifyRecoveryEligibility() {
        val eligible = !disposed && !isIntentionalOverlayHide() &&
            windows.values.none { it.first.isAttachedToWindow }
        runCatching { onRecoveryEligibilityChanged(eligible) }
    }

    fun show() {
        disposed = false
        if (sensitivityOverlayActive) return
        if (windows.values.any { it.first.isAttachedToWindow }) return
        // A WindowManager detach can leave stale View references in the local map.
        if (windows.isNotEmpty()) {
            removeAllWindows()
            clearPanelReferences()
            expanded = false
            collapseInProgress = false
            stopPeriodicUpdates()
        }
        registerConfigurationReceiver()
        showEdgeIndicator()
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
                    if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false)
                    val wasExpanded = expanded
                    collapseInProgress = false
                    stopPeriodicUpdates()
                    removeAllWindows()
                    expanded = false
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
        metricsText = null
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
        editorPositionLabel = null
        shortcutContainer = null
        wifiStatusText = null
        bluetoothStatusText = null
        refreshRateStatusText = null
        quickSystemBusy = false
        voiceStatusText = null
        voiceRecordedPcm = null
        sensitivityDraft = null
        leftFooterControl = null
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
            wm.addView(view, lp)
            windows[key] = view to lp
            notifyRecoveryEligibility()
            if (key != "indicator") {
                view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                view.alpha = 0f
                view.scaleX = 0.975f
                view.scaleY = 0.975f
                view.translationY = if (key == "header") -dp(10).toFloat() else dp(14).toFloat()
                // Header starts immediately; side panels stagger so the complete open sequence is 1.5s.
                val delay = when (key) { "left" -> 100L; "right" -> 200L; else -> 0L }
                view.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setStartDelay(delay).setDuration(1300L)
                    .setInterpolator(DecelerateInterpolator(1.65f)).start()
            }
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

    /** Closed state is only a 2dp crimson edge line; the surrounding frame is touch-only. */
    private fun showEdgeIndicator() {
        val side = prefs.getString("edge_side", "right") ?: "right"
        val dm = context.resources.displayMetrics
        val screenHeightDp = (dm.heightPixels / dm.density).toInt()
        val savedYDp = prefs.getInt("edge_y_dp", screenHeightDp / 2)
        val y = dp(savedYDp.coerceIn(72, (screenHeightDp - 72).coerceAtLeast(72)))

        val touchFrame = FrameLayout(context).apply { setBackgroundColor(Color.TRANSPARENT) }
        val line = View(context).apply {
            background = rounded(NEON, dp(2).toFloat())
            elevation = dp(8).toFloat()
        }
        touchFrame.addView(line, FrameLayout.LayoutParams(dp(2), dp(54), Gravity.CENTER))

        val gravity = Gravity.TOP or (if (side == "left") Gravity.START else Gravity.END)
        val lp = overlayParams(dp(18), dp(72), gravity, y = y)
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
                        lp.y = (y + dy.toInt()).coerceIn(dp(72), (dm.heightPixels - dp(72)).coerceAtLeast(dp(72)))
                        try { wm.updateViewLayout(touchFrame, lp) } catch (_: Exception) { }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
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
        val dm = context.resources.displayMetrics
        val widthDp = (dm.widthPixels / dm.density).toInt()
        val heightDp = (dm.heightPixels / dm.density).toInt()
        val panelWidthDp = if (isLandscape()) 190 else min(160, max(128, (widthDp * 0.42f).toInt()))
        val panelWidth = dp(panelWidthDp)
        val panelHeight = dp((heightDp - 150).coerceAtLeast(160))
        val panelY = dp(100)

        val header = buildHeader()
        val headerLp = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(92),
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            y = dp(4)
        )
        if (!addWindow("header", header, headerLp)) {
            expanded = false
            showEdgeIndicator()
            return
        }

        val left = buildSidePanel(left = true)
        val leftLp = overlayParams(panelWidth, panelHeight, Gravity.TOP or Gravity.START, x = dp(7), y = panelY)
        val right = buildSidePanel(left = false)
        val rightLp = overlayParams(panelWidth, panelHeight, Gravity.TOP or Gravity.END, x = dp(7), y = panelY)

        val leftOk = addWindow("left", left, leftLp)
        val rightOk = addWindow("right", right, rightLp)
        if (!leftOk || !rightOk) {
            removeAllWindows()
            expanded = false
            showEdgeIndicator()
            return
        }
        refreshAll()
        startPeriodicUpdates()
    }

    private fun collapsePanel() {
        if (!expanded || collapseInProgress) return
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false)
        finishNotesEditing()
        expanded = false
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
            entry.first.animate()
                .alpha(0f).scaleX(0.975f).scaleY(0.975f)
                .translationY(dp(10).toFloat())
                .setDuration(360L)
                .setInterpolator(DecelerateInterpolator(1.4f))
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
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(4), dp(6), dp(4))
            background = panelBackground(18)
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = TextView(context).apply {
            text = "G"
            textSize = 25f
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
            setTextColor(NEON)
            setShadowLayer(dp(10).toFloat(), 0f, 0f, NEON)
            gravity = Gravity.CENTER
            tag = "gs-accent"
        }
        top.addView(logo, LinearLayout.LayoutParams(dp(30), dp(42)))
        val brand = TextView(context).apply {
            text = "GAME SUITE"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            maxLines = 1
        }
        top.addView(brand, LinearLayout.LayoutParams(dp(102), dp(42)))
        metricsText = TextView(context).apply {
            text = "CPU n/a  •  RAM n/a  •  TEMP n/a  •  PING n/a"
            setTextColor(Color.LTGRAY)
            textSize = 9f
            maxLines = 1
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(metricsText, LinearLayout.LayoutParams(0, dp(42), 1f))
        top.addView(headerButton("⌄") { collapsePanel() }, LinearLayout.LayoutParams(dp(34), dp(38)))
        top.addView(headerButton("×") { OverlayRecoveryStore.dismissForCurrentGame(context); context.stopService(Intent(context, OverlayService::class.java)) }, LinearLayout.LayoutParams(dp(32), dp(38)))
        root.addView(top, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(42)))

        val shortcutBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        shortcutContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scroll.addView(shortcutContainer, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        shortcutBar.addView(scroll, LinearLayout.LayoutParams(0, dp(38), 1f))
        shortcutBar.addView(headerButton("+") { openShortcutPicker() }, LinearLayout.LayoutParams(dp(34), dp(34)))
        shortcutBar.addView(headerButton("−") {
            shortcutDeleteMode = !shortcutDeleteMode
            showMessage(if (shortcutDeleteMode) "Pilih shortcut yang ingin dihapus" else "Mode hapus shortcut dimatikan")
            refreshShortcutBar()
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        root.addView(shortcutBar, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(40)))
        refreshShortcutBar()
        return root
    }

    private fun headerButton(label: String, action: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 19f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        isClickable = true
        isFocusable = true
        setOnClickListener { animateTapFeedback(this); action() }
    }

    private fun loadShortcutPackages(): MutableList<String> {
        val saved = prefs.getStringSet("app_shortcuts", null)
        val defaults = listOf("com.whatsapp", "com.instagram.android", "com.zhiliaoapp.musically", "com.openai.chatgpt")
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
                setPadding(dp(3), dp(1), dp(3), dp(1))
                background = if (shortcutDeleteMode) rounded(Color.parseColor("#88401828"), dp(7).toFloat()) else cardBackground()
                isClickable = true
                isFocusable = true
                minimumHeight = dp(44)
                setOnClickListener {
                    animateTapFeedback(this)
                    if (shortcutDeleteMode) {
                        val updated = loadShortcutPackages().filterNot { it == packageName }
                        saveShortcutPackages(updated)
                        refreshShortcutBar()
                        showMessage("Shortcut dihapus")
                    } else launchShortcutPopup(packageName)
                }
            }
            val icon = ImageView(context).apply {
                try { setImageDrawable(context.packageManager.getApplicationIcon(packageName)) }
                catch (_: Exception) { setImageResource(android.R.drawable.sym_def_app_icon) }
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            icon.isClickable = false
            icon.isFocusable = false
            tile.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
            val label = try {
                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(packageName, 0)).toString()
            } catch (_: Exception) { packageName.substringAfterLast('.') }
            tile.addView(TextView(context).apply {
                text = if (shortcutDeleteMode) "− $label" else label
                textSize = 8f
                setTextColor(if (shortcutDeleteMode) Color.rgb(255, 110, 130) else Color.WHITE)
                maxLines = 1
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(54), dp(13)))
            row.addView(tile, LinearLayout.LayoutParams(dp(64), dp(42)))
        }
        if (packages.isEmpty()) {
            row.addView(TextView(context).apply {
                text = "Tambah shortcut aplikasi  +"
                textSize = 9f
                setTextColor(Color.LTGRAY)
                gravity = Gravity.CENTER_VERTICAL
            })
        }
    }

    private fun openShortcutPicker() {
        if (!expanded) return
        removeWindow("shortcut_picker")
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = panelBackground(18)
        }
        val titleRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(TextView(context).apply {
            text = "ADD APP SHORTCUT"
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON)
            tag = "gs-accent"
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        titleRow.addView(smallActionButton("CLOSE") { removeWindow("shortcut_picker") }, LinearLayout.LayoutParams(dp(62), dp(34)))
        panel.addView(titleRow)
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = true }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val installed = try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(intent, 0)
                .distinctBy { it.activityInfo.packageName }
                .filter { it.activityInfo.packageName != context.packageName }
                .sortedBy { it.loadLabel(context.packageManager).toString().lowercase(Locale.getDefault()) }
        } catch (_: Exception) { emptyList() }
        installed.forEach { info ->
            val pkg = info.activityInfo.packageName
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(7), dp(8), dp(7))
                background = cardBackground()
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    animateTapFeedback(this)
                    val current = loadShortcutPackages()
                    when {
                        pkg in current -> showMessage("Aplikasi sudah ada di shortcut")
                        current.size >= 8 -> showMessage("Slot penuh. Tekan − lalu hapus shortcut terlebih dahulu")
                        else -> {
                            saveShortcutPackages(current + pkg)
                            refreshShortcutBar()
                            removeWindow("shortcut_picker")
                            showMessage("Shortcut ditambahkan")
                        }
                    }
                }
            }
            val appIcon = ImageView(context).apply { setImageDrawable(info.loadIcon(context.packageManager)) }
            row.addView(appIcon, LinearLayout.LayoutParams(dp(30), dp(30)))
            row.addView(TextView(context).apply {
                text = info.loadLabel(context.packageManager).toString()
                textSize = 11f
                setTextColor(Color.WHITE)
                setPadding(dp(10), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
            row.addView(TextView(context).apply { text = if (pkg in loadShortcutPackages()) "ADDED" else "+"; textSize = 10f; setTextColor(NEON) })
            list.addView(row, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
        scroll.addView(list)
        panel.addView(scroll, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, 0, 1f))
        val dm = context.resources.displayMetrics
        addWindow("shortcut_picker", panel, overlayParams(
            (dm.widthPixels - dp(44)).coerceAtLeast(dp(250)),
            (dm.heightPixels - dp(150)).coerceAtLeast(dp(250)),
            Gravity.CENTER
        ))
    }

    private fun launchShortcutPopup(packageName: String) {
        if (!packageInstalled(packageName)) {
            showMessage("Aplikasi tidak ditemukan")
            return
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        val component = launchIntent?.component
        if (component == null) {
            showMessage("Aplikasi tidak punya launcher activity")
            return
        }
        val flat = component.flattenToShortString()
        if (!Regex("[A-Za-z0-9_.$/]+$").matches(flat)) {
            showMessage("Komponen aplikasi tidak valid")
            return
        }
        showMessage("Membuka aplikasi…")
        ioExecutor.execute {
            val output = runPrivilegedCommand("am start --windowingMode 5 --activity-multiple-task -n '$flat'")
            val failed = output.isNullOrBlank() || listOf("Error:", "Exception", "Unknown option", "Permission Denial", "not found")
                .any { output.contains(it, ignoreCase = true) }
            handler.post {
                if (!failed) {
                    showMessage("Perintah pop-up dikirim ke sistem")
                } else {
                    try {
                        context.startActivity(launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        showMessage("Mode pop-up ditolak sistem; aplikasi dibuka biasa")
                    } catch (error: Exception) {
                        showMessage("Aplikasi gagal dibuka: ${error.message ?: "periksa izin MIUI"}")
                    }
                }
            }
        }
    }

    private fun runPrivilegedCommand(command: String): String? {
        return try {
            when {
                ShizukuManager.hasPermission() -> ShizukuManager.execWhenReady(context.applicationContext, command, 6500L)
                RootUtils.isRootAvailable() -> RootUtils.runAsRoot(command)
                else -> null
            }
        } catch (_: Exception) { null }
    }

    private fun buildSidePanel(left: Boolean): LinearLayout {
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(7))
            background = panelBackground(18)
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            elevation = dp(14).toFloat()
        }
        val title = TextView(context).apply {
            text = if (left) "‹  ADVANCED TOOLS  ›" else "‹  QUICK TOOLS  ›"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON)
            tag = "gs-accent"
            setShadowLayer(dp(9).toFloat(), 0f, 0f, NEON)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), 0, dp(3), dp(7))
        }
        if (left) advancedTitle = title
        shell.addView(title, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(34)))

        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarFadeDuration = 0
            scrollBarSize = dp(3)
            scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
            setPadding(0, 0, dp(3), 0)
            layoutParams = LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, 0, 1f)
            if (Build.VERSION.SDK_INT >= 29) {
                setVerticalScrollbarThumbDrawable(rounded(NEON, dp(3).toFloat()))
                setVerticalScrollbarTrackDrawable(rounded(Color.TRANSPARENT, dp(3).toFloat()))
            }
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(5))
        }
        scroll.addView(content)
        if (left) {
            buildAdvancedTools(content)
        } else {
            quickTogglesContent = content
            buildQuickToggles(content)
        }
        shell.addView(scroll)
        val footer = if (left) buildVolumeControl() else buildBrightnessControl()
        if (left) leftFooterControl = footer
        shell.addView(footer)
        return shell
    }

    private fun buildAdvancedTools(content: LinearLayout) {
        advancedContent = content
        advancedTitle?.text = "‹  ADVANCED TOOLS  ›"
        content.addView(toolRow("⌘", "Quick System", "Wi-Fi · Bluetooth · Screenshot") { renderQuickSystemPanel() })
        content.addView(toolRow("▤", "Monitor Settings", "Tambah metrik ke Quick Toggles") { renderMonitorPanel() })
        content.addView(toolRow("◈", "Thermal Filter", "False-color vision · Shizuku protected") { renderThermalFilterPanel() })
        content.addView(toolRow("◷", "Refresh Rate", "Refresh rate layar system-wide") { renderRefreshRatePanel() })
        content.addView(toolRow("◎", "Crosshair Live Editor", "Adjust langsung di atas game") { openCrosshairEditor() })
        content.addView(toolRow("⌁", "Macro Trigger", "Touch mapping · Trigger → Target") { renderMacroPanel() })
        content.addView(toolRow("◌", "Sensitivity", "Touch X/Y · Acceleration · Area control") { renderSensitivityPanel() })
        content.addView(toolRow("◎", "Drag Zone", "Circular touch zone · Strength · Size · Opacity") { renderDragPanel() })
        content.addView(toolRow("◉", "Device Info", "Informasi perangkat aktual") { renderDeviceInfoPanel() })
        content.addView(toolRow("♫", "Voice Preview", "Rekam sampel mic dan dengarkan efek") { renderVoicePreviewPanel() })
        content.addView(toolRow("✦", "Theme Studio", "Crimson · Ice · Toxic · Violet") { renderThemePanel() })

        val sessionTitle = TextView(context).apply {
            text = "SESSION TOOLS"
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON)
            tag = "gs-accent"
            setPadding(dp(4), dp(12), 0, dp(5))
        }
        content.addView(sessionTitle)
        stopwatchText = smallLabel("Stopwatch ${stopwatch.formatted()}")
        content.addView(stopwatchText)
        val timerButtons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        timerButtons.addView(smallActionButton(if (stopwatch.isRunning()) "Pause" else "Start") {
            if (stopwatch.isRunning()) stopwatch.pause() else stopwatch.start()
            refreshAll()
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        timerButtons.addView(smallActionButton("Reset") {
            stopwatch.reset()
            refreshAll()
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        content.addView(timerButtons)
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

    private fun prepareAdvancedSubpanel(title: String, builder: (LinearLayout) -> Unit) {
        val content = advancedContent ?: return
        finishNotesEditing()
        content.removeAllViews()
        advancedTitle?.text = "‹  $title  ›"
        content.addView(smallActionButton("← BACK TO ADVANCED TOOLS") { showAdvancedHome() },
            LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(7) })
        builder(content)
        content.alpha = 0f
        content.translationY = dp(8).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(420L)
            .setInterpolator(DecelerateInterpolator(1.45f)).start()
    }

    private fun showAdvancedHome() {
        val content = advancedContent ?: return
        content.removeAllViews()
        buildAdvancedTools(content)
        content.alpha = 0f
        content.translationY = dp(7).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(360L).start()
    }

    private fun renderDragPanel() {
        val profileId = GameSessionManager.currentProfileId
        prepareAdvancedSubpanel("DRAG ENGINE") { content ->
            if (profileId.isNullOrBlank()) {
                content.addView(sectionLabel("NO ACTIVE GAME"))
                content.addView(smallLabel("Mulai sesi game dari Library sebelum mengatur Drag untuk profil ini."))
                return@prepareAdvancedSubpanel
            }
            val current = DragSettingsStore.load(context, profileId)
            content.addView(sectionLabel("HOLD-TO-DRAG ENGINE"))
            content.addView(smallLabel("Atur posisi bubble langsung di atas layar game. Saat runtime, bubble hanya indikator visual yang touch-through; engine membuat kontak swipe vertikal tambahan."))
            content.addView(smallLabel(if (current.enabled) "RUNTIME STATUS · DRAG ON" else "RUNTIME STATUS · DRAG OFF"))
            content.addView(smallLabel("Strength ${current.strength}  ·  Size ${current.sizeDp} dp  ·  Opacity ${current.opacityPercent}%"))
            content.addView(smallActionButton("OPEN DARK SPACE EDITOR") {
                onEditDrag()
            }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(10) })
            content.addView(smallLabel("ON/OFF tetap di QUICK TOOLS. Editor hanya mengubah posisi, kecepatan, ukuran, dan tampilan zona."))
        }
    }

    private fun renderSensitivityPanel() {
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
        return addWindow(key, view, params)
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
        clearPanelReferences()
        if (restore) restorePanelAfterSensitivityEditor() else showEdgeIndicator()
        notifyRecoveryEligibility()
    }

    private fun restorePanelAfterSensitivityEditor() {
        expanded = false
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

    /** Hide all Floating Panel windows while the Drag Edit overlay owns the game screen. */
    fun hideForDragEdit() {
        if (disposed || dragEditTemporarilyHidden) return
        dragEditTemporarilyHidden = true
        dragEditRestoreExpandedPanel = expanded
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false)
        expanded = false
        collapseInProgress = false
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
        notifyRecoveryEligibility()
    }

    /** Restore the previous Floating Panel state after Drag SAVE/CANCEL or an editor error. */
    fun restoreAfterDragEdit() {
        if (disposed) return
        val reopenExpanded = dragEditRestoreExpandedPanel
        dragEditTemporarilyHidden = false
        dragEditRestoreExpandedPanel = false
        try {
            if (reopenExpanded) {
                expandPanel()
                handler.postDelayed({
                    if (!disposed && expanded) renderDragPanel()
                }, 180L)
            } else if (windows.isEmpty()) {
                showEdgeIndicator()
            }
        } catch (_: Throwable) {
            expanded = false
            collapseInProgress = false
            stopPeriodicUpdates()
            removeAllWindows()
            clearPanelReferences()
        }
        handler.postDelayed({
            if (!disposed && !isIntentionalOverlayHide() && windows.isEmpty()) {
                runCatching { showEdgeIndicator() }
            }
        }, 450L)
        notifyRecoveryEligibility()
    }

    /** Hide every Floating Panel window while the Trigger/Target editor owns the game screen. */
    fun hideForMacroEdit() {
        if (disposed || macroEditTemporarilyHidden) return
        macroEditTemporarilyHidden = true
        macroRestoreExpandedPanel = expanded
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false)
        expanded = false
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
            collapseInProgress = false
            stopPeriodicUpdates()
            removeAllWindows()
            clearPanelReferences()
        }
        // WindowManager can briefly reject an addView while the game changes orientation/activity.
        // Retry the compact edge handle so the user never has to reopen Game Suite manually.
        handler.postDelayed({
            if (!disposed && !isIntentionalOverlayHide() && windows.isEmpty()) {
                try {
                    expanded = false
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
        wifiStatusText = smallLabel("WI-FI · MEMERIKSA…")
        bluetoothStatusText = smallLabel("BLUETOOTH · MEMERIKSA…")
        content.addView(sectionLabel("WIRELESS CONTROL"))
        content.addView(buildSystemSwitchCard("Wi-Fi", wifiStatusText!!, { setQuickSystem("wifi", true) }, { setQuickSystem("wifi", false) }))
        content.addView(buildSystemSwitchCard("Bluetooth", bluetoothStatusText!!, { setQuickSystem("bluetooth", true) }, { setQuickSystem("bluetooth", false) }))
        content.addView(sectionLabel("CAPTURE"))
        content.addView(toolRow("▧", "Screenshot sekarang", "Tangkap layar game langsung via Shizuku") { takeScreenshot() })
        content.addView(smallLabel("Status dibaca ulang dari service sistem; perubahan dikonfirmasi setelah perintah selesai."))
        refreshQuickSystemStatus()
    }

    private fun buildSystemSwitchCard(title: String, status: TextView, enable: () -> Unit, disable: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(9), dp(8), dp(9))
            background = cardBackground()
        }
        val textBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(context).apply { text = title; textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE) })
        textBox.addView(status)
        row.addView(textBox, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f))
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(smallActionButton("ON") { enable() }, LinearLayout.LayoutParams(dp(38), dp(32)))
        actions.addView(smallActionButton("OFF") { disable() }, LinearLayout.LayoutParams(dp(38), dp(32)).apply { leftMargin = dp(3) })
        row.addView(actions)
        return row.apply { layoutParams = LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) } }
    }

    private fun refreshQuickSystemStatus() {
        if (quickSystemBusy) return
        ioExecutor.execute {
            val wifi = QuickSystemController.readWifiEnabled(context)
            val bluetooth = QuickSystemController.readBluetoothEnabled(context)
            handler.post {
                wifiStatusText?.text = "WI-FI · ${wifi?.let { if (it) "ON" else "OFF" } ?: "STATUS TIDAK TERBACA"}"
                bluetoothStatusText?.text = "BLUETOOTH · ${bluetooth?.let { if (it) "ON" else "OFF" } ?: "STATUS TIDAK TERBACA"}"
            }
        }
    }

    private fun setQuickSystem(which: String, enabled: Boolean) {
        if (quickSystemBusy) return
        quickSystemBusy = true
        showMessage("${if (enabled) "Mengaktifkan" else "Menonaktifkan"} $which…")
        ioExecutor.execute {
            val success = QuickSystemController.setEnabled(context, which, enabled)
            val wifi = QuickSystemController.readWifiEnabled(context)
            val bluetooth = QuickSystemController.readBluetoothEnabled(context)
            handler.post {
                quickSystemBusy = false
                wifiStatusText?.text = "WI-FI · ${wifi?.let { if (it) "ON" else "OFF" } ?: "STATUS TIDAK TERBACA"}"
                bluetoothStatusText?.text = "BLUETOOTH · ${bluetooth?.let { if (it) "ON" else "OFF" } ?: "STATUS TIDAK TERBACA"}"
                showMessage(if (success) "$which ${if (enabled) "aktif" else "nonaktif"}" else "$which gagal diubah; status sistem tidak terkonfirmasi")
            }
        }
    }

    private fun renderMonitorPanel() = prepareAdvancedSubpanel("MONITOR SETTINGS") { content ->
        content.addView(sectionLabel("ADD METRICS TO QUICK TOGGLES"))
        content.addView(smallLabel("Pilih metrik yang ingin tersedia sebagai tombol ON/OFF di Quick Toggles."))

        val options = listOf(
            "cpu" to "CPU",
            "gpu" to "GPU CLOCK",
            "ram" to "RAM",
            "battery" to "BATTERY",
            "temperature" to "TEMPERATURE",
            "fps" to "FPS",
            "clock" to "CLOCK"
        )

        options.forEach { (key, title) ->
            val added = MonitorMetricAvailabilityStore.isAdded(context, key)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(7), dp(8), dp(7))
                background = cardBackground()
            }
            row.addView(TextView(context).apply {
                text = title
                textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(0, dp(36), 1f))

            val addButton = TextView(context).apply {
                text = if (added) "ADDED" else "+ ADD"
                gravity = Gravity.CENTER
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(if (added) Color.LTGRAY else Color.WHITE)
                setPadding(dp(5), dp(6), dp(5), dp(6))
                background = cardBackground()
                isEnabled = !added
                alpha = if (added) 0.60f else 1f
                setOnClickListener {
                    animateTapFeedback(this)
                    if (MonitorMetricAvailabilityStore.add(context, key)) {
                        text = "ADDED"
                        isEnabled = false
                        alpha = 0.60f
                        rebuildQuickTogglesContent()
                        showMessage("$title ditambahkan ke Quick Toggles")
                    } else {
                        showMessage("$title sudah tersedia di Quick Toggles")
                    }
                }
            }
            row.addView(addButton, LinearLayout.LayoutParams(dp(76), dp(34)))
            content.addView(row, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(7)
            })
        }
        content.addView(smallLabel("Pengaturan ON/OFF hanya ada di Quick Toggles. Halaman ini hanya untuk menambahkan metrik."))
    }

    private fun rebuildQuickTogglesContent() {
        val content = quickTogglesContent ?: return
        toggleLabels.clear()
        content.removeAllViews()
        buildQuickToggles(content)
    }

    private fun renderRefreshRatePanel() = prepareAdvancedSubpanel("REFRESH RATE") { content ->
        val current = smallLabel("Refresh rate saat ini: ${DisplayController.currentRefreshRate(context)} Hz")
        refreshRateStatusText = current
        content.addView(current)
        content.addView(sectionLabel("DISPLAY MODES YANG DIDUKUNG"))
        val rates = DisplayController.supportedRefreshRates(context)
        if (rates.isEmpty()) {
            content.addView(smallLabel("Sistem tidak melaporkan mode refresh rate yang dapat dipilih."))
        } else {
            rates.forEach { hz ->
                content.addView(smallActionButton("APPLY  ${hz} Hz") {
                    if (!ShizukuManager.hasPermission() && !RootUtils.isRootAvailable()) {
                        showMessage("Shizuku belum siap untuk mengubah refresh rate")
                    } else {
                        showMessage("Menerapkan ${hz} Hz…")
                        ioExecutor.execute {
                            val ok = DisplayController.setSystemWideRefreshRate(context, hz)
                            val now = DisplayController.currentRefreshRate(context)
                            handler.post {
                                refreshRateStatusText?.text = "Refresh rate saat ini: $now Hz"
                                showMessage(if (ok) "Refresh rate ${hz} Hz berhasil diterapkan" else "Gagal menerapkan refresh rate")
                            }
                        }
                    }
                }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(6) })
            }
        }
        content.addView(smallActionButton("RESET KE DEFAULT SISTEM") {
            ioExecutor.execute {
                val ok = DisplayController.resetSystemWideRefreshRate(context)
                val now = DisplayController.currentRefreshRate(context)
                handler.post {
                    refreshRateStatusText?.text = "Refresh rate saat ini: $now Hz"
                    showMessage(if (ok) "Pengaturan refresh rate direset" else "Reset refresh rate gagal")
                }
            }
        }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(8) })
        content.addView(smallLabel("Pengaturan ini bersifat system-wide. Refresh rate bukan FPS game."))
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

    private fun renderVoicePreviewPanel(): Unit = prepareAdvancedSubpanel("VOICE PREVIEW") { content ->
        content.addView(sectionLabel("MIC SAMPLE · 3 SECONDS"))
        voiceStatusText = smallLabel(if (voiceRecordedPcm == null) "Belum ada rekaman" else "Rekaman siap diputar")
        content.addView(voiceStatusText)
        content.addView(smallActionButton("●  RECORD 3 SEC") {
            if (Build.VERSION.SDK_INT >= 23 && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                showMessage("Izin mikrofon belum diberikan. Aktifkan sebelum bermain.")
            } else {
                voiceStatusText?.text = "Merekam mikrofon…"
                ioExecutor.execute {
                    val result = try { VoicePreviewEngine.record(3000) } catch (e: Exception) { null }
                    handler.post {
                        voiceRecordedPcm = result
                        voiceStatusText?.text = if (result != null) "Rekaman selesai · ${result.size / 16} ms" else "Rekaman gagal · cek izin atau mikrofon sedang dipakai"
                        showMessage(if (result != null) "Rekaman mic selesai" else "Tidak bisa merekam mic")
                    }
                }
            }
        }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(40)).apply { bottomMargin = dp(8) })
        content.addView(sectionLabel("EFFECT"))
        listOf("NORMAL", "PITCH UP", "PITCH DOWN", "ROBOT", "DEEP").forEach { effect ->
            content.addView(smallActionButton(if (voiceEffect == effect) "✓  $effect" else effect) {
                voiceEffect = effect
                renderVoicePreviewPanel()
            }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(34)).apply { bottomMargin = dp(5) })
        }
        content.addView(smallActionButton("▶  PLAY PREVIEW") {
            val sample = voiceRecordedPcm
            if (sample == null) showMessage("Rekam suara terlebih dahulu")
            else {
                voiceStatusText?.text = "Memutar $voiceEffect…"
                ioExecutor.execute {
                    val ok = try { VoicePreviewEngine.play(sample, voiceEffect); true } catch (_: Exception) { false }
                    handler.post {
                        voiceStatusText?.text = if (ok) "Preview selesai" else "Playback gagal"
                        showMessage(if (ok) "Preview selesai" else "Gagal memutar preview")
                    }
                }
            }
        }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(8) })
        content.addView(smallLabel("Catatan: efek hanya untuk rekaman dan pemutaran preview di Game Suite. Android tidak mengizinkan aplikasi mengganti input mic game lain secara universal."))
    }

    private var thermalToggleInFlight = false

    private fun runThermalToggle(onComplete: (ThermalFilterManager.Result) -> Unit = {}) {
        if (thermalToggleInFlight) {
            showMessage("Thermal Filter sedang memeriksa keamanan…")
            return
        }
        thermalToggleInFlight = true
        val shouldEnable = !ThermalFilterManager.isEnabled(context)
        ioExecutor.execute {
            val result = try {
                if (shouldEnable) ThermalFilterManager.enable(context) else ThermalFilterManager.disable(context)
            } catch (error: Throwable) {
                ThermalFilterManager.Result(false, ThermalFilterManager.isEnabled(context),
                    "Thermal Filter gagal dengan aman: ${error.message ?: error.javaClass.simpleName}")
            }
            handler.post {
                thermalToggleInFlight = false
                refreshToggleStates()
                showMessage(result.message)
                onComplete(result)
            }
        }
    }

    private fun renderThermalFilterPanel() = prepareAdvancedSubpanel("THERMAL FILTER") { content ->
        content.addView(sectionLabel("FALSE-COLOUR DISPLAY MODE"))
        content.addView(smallLabel("Memetakan tingkat terang layar menjadi biru → violet → oranye → kuning. Efek berlaku pada tampilan layar secara global melalui display colour matrix Android."))
        content.addView(smallLabel("Catatan penting: ini bukan sensor panas, tidak mengenali musuh, dan tidak menampilkan pemain di balik tembok. Hasil bergantung pada kontras warna setiap game."))

        val status = smallLabel(if (ThermalFilterManager.isEnabled(context)) {
            "STATUS · ON — pemeriksaan kepemilikan matrix dilakukan saat dimatikan"
        } else {
            "STATUS · OFF — belum ada perubahan pada layar"
        })
        content.addView(status)

        lateinit var action: TextView
        action = smallActionButton(if (ThermalFilterManager.isEnabled(context)) {
            "DISABLE · RESTORE ORIGINAL COLOURS"
        } else {
            "ENABLE THERMAL FILTER"
        }) { runThermalToggle { result ->
            status.text = "STATUS · ${if (result.enabled) "ACTIVE" else if (result.success) "OFF" else "BLOCKED"} — ${result.message}"
            // This label may belong to a panel that was closed while the check ran.
            action.text = if (result.enabled) "DISABLE · RESTORE ORIGINAL COLOURS" else "ENABLE THERMAL FILTER"
        } }
        content.addView(action, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(42)).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })

        content.addView(sectionLabel("MULTI-STAGE SAFETY GATES"))
        content.addView(smallLabel("01 · Shizuku Binder + izin Game Suite wajib READY; tidak memakai root fallback."))
        content.addView(smallLabel("02 · Wajib ada profil game aktif dengan package name valid."))
        content.addView(smallLabel("03 · Foreground package harus sama persis dengan profil game."))
        content.addView(smallLabel("04 · Matrix warna sebelumnya dibaca dan dicadangkan sebelum perubahan."))
        content.addView(smallLabel("05 · Matrix baru wajib lolos read-back verification; bila gagal, sistem melakukan rollback."))
        content.addView(smallLabel("06 · Saat OFF, matrix lama dipulihkan hanya bila matrix Thermal masih dimiliki fitur ini. Perubahan eksternal tidak ditimpa."))
    }

    private fun renderThemePanel() = prepareAdvancedSubpanel("THEME STUDIO") { content ->
        content.addView(smallLabel("Pilih accent HUD. Tema diterapkan ke Floating Panel secara langsung."))
        val themes = listOf(
            "CRIMSON" to "#FF1744",
            "ICE BLUE" to "#31C8FF",
            "TOXIC" to "#39FF6A",
            "VIOLET" to "#B56CFF",
            "GOLD" to "#F2C85C"
        )
        themes.forEach { (name, hex) ->
            content.addView(smallActionButton("●  $name") {
                prefs.edit().putString("theme_accent", hex).apply()
                windows.values.forEach { (view, _) -> applyThemeToTree(view) }
                refreshToggleStates()
                showMessage("Tema $name diterapkan")
            }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(6) })
        }
    }

    private fun applyThemeToTree(view: View) {
        val existing = view.background as? NeonGlowDrawable
        if (existing != null) view.background = existing.withGlow(NEON)
        if (view is TextView && view.tag == "gs-accent") {
            view.setTextColor(NEON)
            view.setShadowLayer(dp(8).toFloat(), 0f, 0f, NEON)
        }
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
        if (crosshairEditorActive) finishCrosshairEditor(save = false)
        if (screenshotInProgress) {
            showMessage("Screenshot sedang diproses…")
            return
        }
        screenshotInProgress = true
        finishNotesEditing()
        expanded = false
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
        addToggle(content, "Sensitivity", { isSensitivityOn() }) { onToggleSensitivity() }
        addToggle(content, "Drag", { isDragOn() }) { onToggleDrag() }
        addToggle(content, "Macro", { macroStore.isEnabled(GameSessionManager.currentProfileId) }) {
            val profileId = GameSessionManager.currentProfileId
            val next = !macroStore.isEnabled(profileId)
            macroStore.setEnabled(profileId, next)
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_MACRO_REFRESH_TRIGGERS
            })
            showMessage(if (next) "Macro ON · Trigger aktif" else "Macro OFF · semua Trigger dihentikan")
        }
        // Quick Tools are deliberately limited to simple ON/OFF actions. Advanced
        // configuration lives in Advanced Tools → Crosshair Live Editor / Monitor Settings.
        addToggle(content, "Crosshair", { isCrosshairOn() }) { onToggleCrosshair() }
        addToggle(content, "Thermal Filter", { ThermalFilterManager.isEnabled(context) }) { runThermalToggle() }
        addToggle(content, "Monitor HUD", { isStatsOn() }) { onToggleStats() }

        content.addView(sectionLabel("LIVE METRICS"))
        val available = MonitorMetricAvailabilityStore.load(context)
        if (available.isEmpty()) {
            content.addView(smallLabel("Belum ada metrik. Tambahkan dari Advanced Tools → Monitor Settings."))
        } else {
            if ("cpu" in available) addMetricToggle(content, "CPU", { monitorMetricsProvider().cpu }) { m -> onMonitorMetricsChanged(m.copy(cpu = !m.cpu)) }
            if ("gpu" in available) addMetricToggle(content, "GPU CLOCK", { monitorMetricsProvider().gpu }) { m -> onMonitorMetricsChanged(m.copy(gpu = !m.gpu)) }
            if ("ram" in available) addMetricToggle(content, "RAM", { monitorMetricsProvider().ram }) { m -> onMonitorMetricsChanged(m.copy(ram = !m.ram)) }
            if ("battery" in available) addMetricToggle(content, "BATTERY", { monitorMetricsProvider().battery }) { m -> onMonitorMetricsChanged(m.copy(battery = !m.battery)) }
            if ("temperature" in available) addMetricToggle(content, "TEMPERATURE", { monitorMetricsProvider().temperature }) { m -> onMonitorMetricsChanged(m.copy(temperature = !m.temperature)) }
            if ("fps" in available) addMetricToggle(content, "FPS", { monitorMetricsProvider().fps }) { m -> onMonitorMetricsChanged(m.copy(fps = !m.fps)) }
            if ("clock" in available) addMetricToggle(content, "CLOCK", { monitorMetricsProvider().clock }) { m -> onMonitorMetricsChanged(m.copy(clock = !m.clock)) }
        }

        addToggle(content, "Do Not Disturb", { DndController.isDndOn(context) }) {
            if (!DndController.isGranted(context)) showMessage("Izin DND perlu diaktifkan lewat Setelan Android sebelum bermain")
            else if (!DndController.setDndOn(context, !DndController.isDndOn(context))) showMessage("DND gagal diubah")
        }
        addToggle(content, "Auto Brightness", { AutoBrightnessController.isAutoOn(context) }) {
            val next = !AutoBrightnessController.isAutoOn(context)
            if (!AutoBrightnessController.setAutoOn(context, next)) showMessage("Game Suite belum memiliki izin WRITE_SETTINGS")
        }
        addToggle(content, "Keep Screen On", { KeepAwakeController.isHeld() }) {
            KeepAwakeController.setKeepAwake(context, !KeepAwakeController.isHeld())
        }
        addToggle(content, "Auto Rotate", { RotationController.isAutoRotateOn(context) }) {
            val next = !RotationController.isAutoRotateOn(context)
            if (!RotationController.setAutoRotate(context, next)) showMessage("Game Suite belum memiliki izin WRITE_SETTINGS")
        }
    }

    private fun addToggle(
        content: LinearLayout,
        title: String,
        state: () -> Boolean,
        trackState: Boolean = true,
        action: () -> Unit
    ) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(10), dp(8), dp(10))
            background = cardBackground()
            isClickable = true
            isFocusable = true
        }
        val label = TextView(context).apply {
            text = title
            textSize = 11f
            setTextColor(Color.WHITE)
            maxLines = 2
        }
        val status = TextView(context).apply {
            textSize = 9f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(4), dp(7), dp(4))
            minWidth = dp(38)
            background = rounded(Color.parseColor("#333333"), dp(16).toFloat())
        }
        row.addView(label, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(status)
        row.setOnClickListener {
            animateTapFeedback(row)
            action()
            setToggleStatus(status, state())
        }
        setToggleStatus(status, state())
        if (trackState) toggleLabels[title] = status
        content.addView(row, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(7)
        })
    }

    private fun sectionLabel(value: String) = TextView(context).apply {
        text = value
        textSize = 9f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(NEON)
        tag = "gs-accent"
        setShadowLayer(dp(7).toFloat(), 0f, 0f, NEON)
        setPadding(dp(4), dp(8), dp(4), dp(4))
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
        view.setTextColor(if (enabled) Color.WHITE else Color.LTGRAY)
        view.background = rounded(if (enabled) NEON else Color.parseColor("#44444A"), dp(16).toFloat())
    }

    private fun buildVolumeControl(): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(6), dp(3), dp(1)) }
        box.addView(smallLabel("◖  VOLUME"))
        volumeSeek = SeekBar(context).apply {
            max = VolumeController.getMax(context, VolumeController.Stream.MEDIA).coerceAtLeast(1)
            progress = VolumeController.getCurrent(context, VolumeController.Stream.MEDIA).coerceIn(0, max)
            tintSeekBar(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && !VolumeController.setVolume(context, VolumeController.Stream.MEDIA, progress)) showMessage("Volume gagal diubah")
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        box.addView(volumeSeek)
        return box
    }

    private fun buildBrightnessControl(): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(6), dp(3), dp(1)) }
        brightnessLabel = smallLabel(if (BrightnessController.isGranted(context)) "☼  BRIGHTNESS" else "☼  BRIGHTNESS · IZINKAN")
        brightnessLabel?.setOnClickListener { if (!BrightnessController.isGranted(context)) openWriteSettings() }
        box.addView(brightnessLabel)
        brightnessSeek = SeekBar(context).apply {
            max = 255
            progress = (BrightnessController.getCurrent(context) ?: 0).coerceIn(0, 255)
            isEnabled = BrightnessController.isGranted(context)
            tintSeekBar(this)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && !BrightnessController.setCurrent(context, progress)) {
                        showMessage("Izinkan WRITE_SETTINGS untuk mengubah brightness")
                        openWriteSettings()
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        box.addView(brightnessSeek)
        return box
    }

    private fun tintSeekBar(seek: SeekBar) {
        val tint = android.content.res.ColorStateList.valueOf(NEON)
        seek.progressTintList = tint
        seek.thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        seek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.DKGRAY)
    }

    private fun toolRow(icon: String, title: String, subtitle: String, action: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(9), dp(6), dp(9))
            background = cardBackground()
            isClickable = true
            isFocusable = true
            setOnClickListener { animateTapFeedback(this); action() }
        }
        row.addView(TextView(context).apply {
            text = icon
            textSize = 20f
            setTextColor(NEON)
            tag = "gs-accent"
            setShadowLayer(dp(8).toFloat(), 0f, 0f, NEON)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(34), dp(42)))
        val textBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(context).apply {
            text = title; textSize = 11f; setTextColor(Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD; maxLines = 1
        })
        textBox.addView(TextView(context).apply {
            text = subtitle; textSize = 9f; setTextColor(Color.LTGRAY); maxLines = 2
        })
        row.addView(textBox, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(context).apply { text = "›"; textSize = 22f; setTextColor(Color.LTGRAY) })
        return row.apply {
            layoutParams = LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(7)
            }
        }
    }

    private fun smallLabel(value: String) = TextView(context).apply {
        text = value; textSize = 10f; setTextColor(Color.LTGRAY); setPadding(dp(4), dp(5), dp(4), dp(5))
    }

    private fun smallActionButton(label: String, action: () -> Unit) = TextView(context).apply {
        text = label; gravity = Gravity.CENTER; textSize = 10f; setTextColor(Color.WHITE)
        setPadding(dp(5), dp(6), dp(5), dp(6)); background = cardBackground()
        isClickable = true
        isFocusable = true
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
        val content = advancedContent ?: run {
            showMessage("Buka Floating Panel terlebih dahulu")
            return
        }
        finishNotesEditing()
        val candidate = currentCrosshairStyle()
        if (!onBeginCrosshairEdit(candidate)) {
            showMessage("Crosshair tidak bisa ditampilkan. Periksa izin overlay Game Suite.")
            return
        }
        editingCrosshairStyle = candidate
        crosshairEditorActive = true
        renderLiveCrosshairEditor(content)
    }

    private fun renderLiveCrosshairEditor(content: LinearLayout) {
        content.removeAllViews()
        content.alpha = 0f
        advancedTitle?.text = "‹ LIVE CROSSHAIR EDITOR ›"
        editorPositionLabel = smallLabel("Drag crosshair di layar game · X ${editingCrosshairStyle.offsetXDp} / Y ${editingCrosshairStyle.offsetYDp}")
        content.addView(editorPositionLabel)

        content.addView(sectionLabel("SHAPE"))
        val shapeRows = listOf(
            listOf("DOT" to CrosshairShape.DOT, "CROSS" to CrosshairShape.CROSS, "CIRCLE" to CrosshairShape.CIRCLE),
            listOf("MINIMAL DOT" to CrosshairShape.MINIMAL_DOT, "FOUR-LINE" to CrosshairShape.FOUR_LINE)
        )
        shapeRows.forEach { rowItems ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { (label, shape) ->
                row.addView(smallActionButton(label) {
                    updateEditingStyle(editingCrosshairStyle.copy(shape = shape))
                }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(4) })
            }
            if (rowItems.size < 3) row.addView(View(context), LinearLayout.LayoutParams(0, dp(36), (3 - rowItems.size).toFloat()))
            content.addView(row)
        }

        content.addView(sectionLabel("NEON COLOR · RGB 0–255"))
        val initialRgb = try { Color.parseColor(editingCrosshairStyle.colorHex) } catch (_: Exception) { Color.rgb(255, 27, 61) }
        var red = Color.red(initialRgb)
        var green = Color.green(initialRgb)
        var blue = Color.blue(initialRgb)
        var syncRgbControls: ((Int) -> Unit)? = null
        val palette = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("#FF1744", "#39FF6A", "#3AA7FF", "#F2C85C", "#FFFFFF", "#FF00FF").forEach { hex ->
            val swatch = TextView(context).apply {
                text = "●"
                textSize = 23f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(hex))
                setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.parseColor(hex))
                setOnClickListener {
                    val color = Color.parseColor(hex)
                    red = Color.red(color)
                    green = Color.green(color)
                    blue = Color.blue(color)
                    updateEditingStyle(editingCrosshairStyle.copy(colorHex = hex))
                    syncRgbControls?.invoke(color)
                }
            }
            palette.addView(swatch, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        content.addView(palette)
        fun applyRgb() {
            val hex = String.format(Locale.US, "#%02X%02X%02X", red, green, blue)
            updateEditingStyle(editingCrosshairStyle.copy(colorHex = hex))
        }
        val redSeek = addEditorSlider(content, "RED", 0, 255, red) { value -> red = value; applyRgb() }
        val greenSeek = addEditorSlider(content, "GREEN", 0, 255, green) { value -> green = value; applyRgb() }
        val blueSeek = addEditorSlider(content, "BLUE", 0, 255, blue) { value -> blue = value; applyRgb() }
        syncRgbControls = { color ->
            redSeek.progress = Color.red(color)
            greenSeek.progress = Color.green(color)
            blueSeek.progress = Color.blue(color)
            (redSeek.tag as? TextView)?.text = "RED · ${redSeek.progress}"
            (greenSeek.tag as? TextView)?.text = "GREEN · ${greenSeek.progress}"
            (blueSeek.tag as? TextView)?.text = "BLUE · ${blueSeek.progress}"
        }

        addEditorSlider(content, "SIZE", 6, 72, editingCrosshairStyle.sizeDp) { value -> updateEditingStyle(editingCrosshairStyle.copy(sizeDp = value)) }
        addEditorSlider(content, "THICKNESS", 1, 10, editingCrosshairStyle.thicknessDp) { value -> updateEditingStyle(editingCrosshairStyle.copy(thicknessDp = value)) }
        addEditorSlider(content, "ALPHA", 0, 100, editingCrosshairStyle.opacityPercent) { value -> updateEditingStyle(editingCrosshairStyle.copy(opacityPercent = value)) }
        addEditorSlider(content, "ROTATION", 0, 360, editingCrosshairStyle.rotationDeg.toInt()) { value -> updateEditingStyle(editingCrosshairStyle.copy(rotationDeg = value.toFloat())) }

        content.addView(smallActionButton("SAVE & LOCK CROSSHAIR") {
            finishCrosshairEditor(save = true)
        }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(8) })
        content.addView(smallActionButton("CANCEL EDIT") {
            finishCrosshairEditor(save = false)
        }, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(6) })
        content.translationY = dp(8).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(480L)
            .setInterpolator(DecelerateInterpolator(1.4f)).start()
    }

    private fun addEditorSlider(content: LinearLayout, label: String, minValue: Int, maxValue: Int, initialValue: Int, onChanged: (Int) -> Unit): SeekBar {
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
        editorPositionLabel?.text = "Drag crosshair di layar game · X ${style.offsetXDp} / Y ${style.offsetYDp}"
    }

    fun onCrosshairDragPosition(style: CrosshairStyle) {
        if (!crosshairEditorActive) return
        editingCrosshairStyle = style
        editorPositionLabel?.text = "Drag crosshair di layar game · X ${style.offsetXDp} / Y ${style.offsetYDp}"
    }

    /** Exit the editor when the game session is switched/ended externally by OverlayService. */
    fun exitCrosshairEditorExternally() {
        if (!crosshairEditorActive) return
        crosshairEditorActive = false
        editorPositionLabel = null
        advancedTitle?.text = "‹  ADVANCED TOOLS  ›"
        advancedContent?.let { content ->
            content.removeAllViews()
            content.alpha = 0f
            buildAdvancedTools(content)
            content.translationY = dp(8).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(420L)
                .setInterpolator(DecelerateInterpolator(1.4f)).start()
        }
    }

    private fun finishCrosshairEditor(save: Boolean, rebuild: Boolean = true) {
        if (!crosshairEditorActive) return
        if (save) {
            val overlayVisible = onSaveCrosshairEdit(editingCrosshairStyle)
            showMessage(if (overlayVisible) "Crosshair disimpan dan dikunci" else "Profil tersimpan, tetapi overlay tidak dapat ditampilkan")
        } else {
            onCancelCrosshairEdit()
            showMessage("Perubahan crosshair dibatalkan")
        }
        crosshairEditorActive = false
        editorPositionLabel = null
        advancedTitle?.text = "‹  ADVANCED TOOLS  ›"
        if (rebuild) advancedContent?.let { content ->
            content.removeAllViews()
            content.alpha = 0f
            buildAdvancedTools(content)
            content.translationY = dp(8).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(460L)
                .setInterpolator(DecelerateInterpolator(1.4f)).start()
        }
    }

    private fun openWriteSettings() {
        if (!Settings.System.canWrite(context)) {
            showMessage("Izin WRITE_SETTINGS perlu diaktifkan lewat Setelan Android sebelum bermain")
        }
    }

    private fun showMessage(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    private fun startPeriodicUpdates() {
        stopPeriodicUpdates()
        val runnable = object : Runnable {
            override fun run() {
                if (!expanded) return
                updateMetrics()
                stopwatchText?.text = "Stopwatch ${stopwatch.formatted()}"
                gameTimerText?.text = "Play time ${gameTimer.formatted()}"
                if (!stopwatch.isRunning()) { /* state text remains truthful; user can start it */ }
                brightnessSeek?.let { seek ->
                    seek.isEnabled = BrightnessController.isGranted(context)
                    if (!seek.isPressed) BrightnessController.getCurrent(context)?.let { seek.progress = it.coerceIn(0, 255) }
                }
                brightnessLabel?.text = if (BrightnessController.isGranted(context)) "☼  BRIGHTNESS" else "☼  BRIGHTNESS · IZINKAN"
                volumeSeek?.let { seek ->
                    if (!seek.isPressed) seek.progress = VolumeController.getCurrent(context, VolumeController.Stream.MEDIA).coerceIn(0, seek.max)
                }
                refreshToggleStates()
                handler.postDelayed(this, 1000L)
            }
        }
        updateRunnable = runnable
        handler.post(runnable)
    }

    private fun stopPeriodicUpdates() {
        updateRunnable?.let { handler.removeCallbacks(it) }
        updateRunnable = null
    }

    private fun updateMetrics() {
        val snap = statsReader.snapshot(null)
        val cpu = snap.cpuUsagePercent?.let { String.format(Locale.US, "%.0f%%", it) } ?: "n/a"
        val ram = if (snap.ramTotalMb > 0) "${snap.ramUsedMb}/${snap.ramTotalMb}MB" else "n/a"
        val temp = (snap.cpuTempC ?: snap.batteryTempC)?.let { String.format(Locale.US, "%.0f°C", it) } ?: "n/a"
        val ping = networkMonitor.latest().pingMs?.let { "~${it}ms" } ?: "n/a"
        metricsText?.text = "CPU $cpu  •  RAM $ram  •  TEMP $temp  •  PING $ping"
    }

    fun refreshAll() {
        if (!expanded) return
        refreshToggleStates()
        updateMetrics()
    }

    private fun refreshToggleStates() {
        toggleLabels["Sensitivity"]?.let { setToggleStatus(it, isSensitivityOn()) }
        toggleLabels["Drag"]?.let { setToggleStatus(it, isDragOn()) }
        toggleLabels["Macro"]?.let { setToggleStatus(it, macroStore.isEnabled(GameSessionManager.currentProfileId)) }
        toggleLabels["Crosshair"]?.let { setToggleStatus(it, isCrosshairOn()) }
        toggleLabels["Thermal Filter"]?.let { setToggleStatus(it, ThermalFilterManager.isEnabled(context)) }
        toggleLabels["Monitor HUD"]?.let { setToggleStatus(it, isStatsOn()) }
        toggleLabels["CPU"]?.let { setToggleStatus(it, monitorMetricsProvider().cpu) }
        toggleLabels["GPU CLOCK"]?.let { setToggleStatus(it, monitorMetricsProvider().gpu) }
        toggleLabels["RAM"]?.let { setToggleStatus(it, monitorMetricsProvider().ram) }
        toggleLabels["BATTERY"]?.let { setToggleStatus(it, monitorMetricsProvider().battery) }
        toggleLabels["TEMPERATURE"]?.let { setToggleStatus(it, monitorMetricsProvider().temperature) }
        toggleLabels["FPS"]?.let { setToggleStatus(it, monitorMetricsProvider().fps) }
        toggleLabels["CLOCK"]?.let { setToggleStatus(it, monitorMetricsProvider().clock) }
        toggleLabels["Do Not Disturb"]?.let { setToggleStatus(it, DndController.isDndOn(context)) }
        toggleLabels["Auto Brightness"]?.let { setToggleStatus(it, AutoBrightnessController.isAutoOn(context)) }
        toggleLabels["Keep Screen On"]?.let { setToggleStatus(it, KeepAwakeController.isHeld()) }
        toggleLabels["Auto Rotate"]?.let { setToggleStatus(it, RotationController.isAutoRotateOn(context)) }
    }

    private fun panelBackground(radius: Int = 16): Drawable = NeonGlowDrawable(
        radiusPx = dp(radius).toFloat(),
        strokePx = dp(2).toFloat(),
        fillColor = Color.parseColor("#F008111D"),
        glowColor = NEON
    )

    private fun cardBackground(): Drawable = NeonGlowDrawable(
        radiusPx = dp(11).toFloat(),
        strokePx = dp(1).toFloat(),
        fillColor = Color.parseColor("#E51A171D"),
        glowColor = NEON
    )

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(color)
    }

    fun hide() {
        disposed = true
        sensitivityOverlayActive = false
        sensitivityRestoreExpandedPanel = false
        sensitivityAdvancedView = null
        macroEditTemporarilyHidden = false
        macroRestoreExpandedPanel = false
        collapseInProgress = false
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false)
        expanded = false
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
        unregisterConfigurationReceiver()
        try { ioExecutor.shutdownNow() } catch (_: Exception) { }
    }

}

/** Software-rendered glow border; only a few HUD windows use this drawable. */
private class NeonGlowDrawable(
    private val radiusPx: Float,
    private val strokePx: Float,
    private val fillColor: Int,
    private val glowColor: Int
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = glowColor
        strokeWidth = strokePx
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = glowColor
        strokeWidth = strokePx
    }

    override fun draw(canvas: Canvas) {
        val rect = RectF(bounds).apply { inset(strokePx * 1.5f, strokePx * 1.5f) }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
        glowPaint.setShadowLayer(strokePx * 11f, 0f, 0f, glowColor)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, glowPaint)
        glowPaint.clearShadowLayer()
        canvas.drawRoundRect(rect, radiusPx, radiusPx, borderPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        glowPaint.alpha = alpha
        borderPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        glowPaint.colorFilter = colorFilter
        borderPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    fun withGlow(color: Int): NeonGlowDrawable = NeonGlowDrawable(radiusPx, strokePx, fillColor, color)

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
