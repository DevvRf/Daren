package com.gamespace.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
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

/**
 * Game Suite dual-sidebar in-game HUD.
 * Every visible action is connected to an existing activity/controller in this source tree.
 * Advanced configuration lives on the left; the right side keeps quick ON/OFF controls.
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
    private val onCancelCrosshairEdit: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val statsReader = SystemStatsReader(context)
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
    private var crosshairEditorActive = false
    private var editingCrosshairStyle = CrosshairStyle()
    private var editorPositionLabel: TextView? = null
    private var openingEdgeSide: String = "right"
    private var imeWasVisibleForNotes = false

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()
    private fun isLandscape(): Boolean = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun show() {
        disposed = false
        if (windows.isNotEmpty()) return
        registerConfigurationReceiver()
        showEdgeIndicator()
    }

    private fun registerConfigurationReceiver() {
        if (configurationReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                handler.post {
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
        editorPositionLabel = null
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
            if (key != "indicator") {
                view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                view.alpha = 0f
                view.scaleX = 0.985f
                view.scaleY = 0.985f
                val horizontalOffset = when (key) {
                    "left" -> if (openingEdgeSide == "left") -dp(30).toFloat() else -dp(18).toFloat()
                    "right" -> if (openingEdgeSide == "right") dp(30).toFloat() else dp(18).toFloat()
                    else -> 0f
                }
                view.translationX = horizontalOffset
                view.translationY = if (key == "header") -dp(12).toFloat() else dp(7).toFloat()
                val delay = when (key) { "left" -> 80L; "right" -> 160L; else -> 0L }
                view.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                    .setStartDelay(delay).setDuration(1000L - delay)
                    .setInterpolator(DecelerateInterpolator(1.6f)).start()
            }
            true
        } catch (e: Exception) {
            Toast.makeText(context, "Floating Panel gagal dibuka: ${e.message ?: "overlay tidak tersedia"}", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun removeWindow(key: String) {
        val entry = windows.remove(key) ?: return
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
            background = rounded(Color.parseColor("#FFFF1744"), dp(2).toFloat())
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
                        expandPanel(fromEdgeSide = side)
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

    private fun expandPanel(fromEdgeSide: String? = null) {
        if (expanded) return
        if (fromEdgeSide != null) openingEdgeSide = fromEdgeSide
        removeWindow("indicator")
        expanded = true
        val dm = context.resources.displayMetrics
        val widthDp = (dm.widthPixels / dm.density).toInt()
        val heightDp = (dm.heightPixels / dm.density).toInt()
        val panelWidthDp = if (isLandscape()) 190 else min(160, max(128, (widthDp * 0.42f).toInt()))
        val panelWidth = dp(panelWidthDp)
        val panelHeight = dp((heightDp - 112).coerceAtLeast(180))
        val panelY = dp(66)

        val header = buildHeader()
        val headerLp = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(54),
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
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(5), 0)
            background = panelBackground(18)
        }
        val brand = TextView(context).apply {
            text = "◆ GAME SUITE"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.rgb(255, 23, 68))
            maxLines = 1
        }
        row.addView(brand, LinearLayout.LayoutParams(dp(112), WindowManager.LayoutParams.MATCH_PARENT))
        metricsText = TextView(context).apply {
            text = "CPU n/a  •  RAM n/a  •  TEMP n/a  •  PING n/a"
            setTextColor(Color.LTGRAY)
            textSize = 10f
            maxLines = 1
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(metricsText, LinearLayout.LayoutParams(0, WindowManager.LayoutParams.MATCH_PARENT, 1f))
        row.addView(headerButton("⌄") { collapsePanel() }, LinearLayout.LayoutParams(dp(36), dp(42)))
        row.addView(headerButton("⚙") { openPage(MainActivity::class.java) }, LinearLayout.LayoutParams(dp(36), dp(42)))
        row.addView(headerButton("×") { context.stopService(Intent(context, OverlayService::class.java)) }, LinearLayout.LayoutParams(dp(36), dp(42)))
        return row
    }

    private fun headerButton(label: String, action: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setOnClickListener { action() }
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
            text = if (left) "‹  ADVANCED TOOLS  ›" else "‹  QUICK TOGGLES  ›"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON)
            setShadowLayer(dp(9).toFloat(), 0f, 0f, Color.rgb(255, 23, 68))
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
        if (left) buildAdvancedTools(content) else buildQuickToggles(content)
        shell.addView(scroll)
        shell.addView(if (left) buildVolumeControl() else buildBrightnessControl())
        return shell
    }

    private fun buildAdvancedTools(content: LinearLayout) {
        advancedContent = content
        content.addView(toolRow("◎", "Crosshair Live Editor", "Adjust directly over the running game") { openCrosshairEditor() })
        content.addView(toolRow("▧", "Screenshot", "Instant capture · Shizuku") { takeScreenshot() })
        content.addView(toolRow("◉", "Monitor Settings", "Choose which live metrics are shown") { openPage(MonitorSettingsActivity::class.java) })
        content.addView(toolRow("↻", "Refresh Rate Settings", "Use only display-supported modes") { openPage(DisplayControllerActivity::class.java) })
        content.addView(toolRow("▤", "Clear RAM", "Review and clean safe background apps") { openPage(RamCleanerActivity::class.java) })

        val sessionTitle = TextView(context).apply {
            text = "SESSION TOOLS"
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NEON)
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
                    // Quick Toggles is a separate overlay window; hide it while the IME is visible
                    // so it cannot sit on top of the keyboard like in the supplied screenshot.
                    setQuickTogglesHiddenForIme(true)
                    imeWasVisibleForNotes = false
                    val notesWindow = windows["left"]?.first ?: edit
                    ViewCompat.setOnApplyWindowInsetsListener(notesWindow) { _, insets ->
                        val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
                        if (imeVisible) {
                            imeWasVisibleForNotes = true
                            setQuickTogglesHiddenForIme(true)
                        } else if (imeWasVisibleForNotes) {
                            imeWasVisibleForNotes = false
                            setQuickTogglesHiddenForIme(false)
                        }
                        insets
                    }
                    ViewCompat.requestApplyInsets(notesWindow)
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
    }

    private fun setQuickTogglesHiddenForIme(hidden: Boolean) {
        val entry = windows["right"] ?: return
        entry.first.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        val notTouchable = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        entry.second.flags = if (hidden) {
            entry.second.flags or notTouchable
        } else {
            entry.second.flags and notTouchable.inv()
        }
        try { wm.updateViewLayout(entry.first, entry.second) } catch (_: Exception) { }
    }

    private fun finishNotesEditing() {
        val edit = notesEdit
        val wasEditing = edit?.hasFocus() == true
        if (edit != null) {
            try {
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(edit.windowToken, 0)
            } catch (_: Exception) { }
            edit.clearFocus()
        }
        imeWasVisibleForNotes = false
        setLeftPanelFocusable(false)
        if (wasEditing) {
            // Let the IME finish its close animation before restoring the right overlay.
            handler.postDelayed({ setQuickTogglesHiddenForIme(false) }, 240L)
        } else {
            setQuickTogglesHiddenForIme(false)
        }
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
        // The right column is intentionally quick ON/OFF only. Editing remains in Advanced Tools.
        addToggle(content, "Crosshair", { isCrosshairOn() }) { onToggleCrosshair() }
        addToggle(content, "Monitor HUD", { isStatsOn() }) { onToggleStats() }
        addToggle(content, "Do Not Disturb", { DndController.isDndOn(context) }) {
            if (!DndController.isGranted(context)) openIntent(DndController.requestAccessIntent())
            else if (!DndController.setDndOn(context, !DndController.isDndOn(context))) showMessage("DND gagal diubah")
        }
        addToggle(content, "Auto Brightness", { AutoBrightnessController.isAutoOn(context) }) {
            val next = !AutoBrightnessController.isAutoOn(context)
            if (!AutoBrightnessController.setAutoOn(context, next)) {
                showMessage("Izinkan WRITE_SETTINGS untuk mengubah auto brightness")
                openWriteSettings()
            }
        }
        addToggle(content, "Keep Screen On", { KeepAwakeController.isHeld() }) {
            KeepAwakeController.setKeepAwake(context, !KeepAwakeController.isHeld())
        }
        addToggle(content, "Auto Rotate", { RotationController.isAutoRotateOn(context) }) {
            val next = !RotationController.isAutoRotateOn(context)
            if (!RotationController.setAutoRotate(context, next)) {
                showMessage("Izinkan WRITE_SETTINGS untuk mengubah rotasi")
                openWriteSettings()
            }
        }
    }

    private fun addToggle(content: LinearLayout, title: String, state: () -> Boolean, action: () -> Unit) {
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
            action()
            setToggleStatus(status, state())
        }
        setToggleStatus(status, state())
        toggleLabels[title] = status
        content.addView(row, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(7)
        })
    }

    private fun sectionLabel(value: String) = TextView(context).apply {
        text = value
        textSize = 9f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(NEON)
        setShadowLayer(dp(7).toFloat(), 0f, 0f, Color.rgb(255, 23, 68))
        setPadding(dp(4), dp(8), dp(4), dp(4))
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
        brightnessLabel?.setOnClickListener { openWriteSettings() }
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
            setOnClickListener { action() }
        }
        row.addView(TextView(context).apply {
            text = icon
            textSize = 20f
            setTextColor(NEON)
            setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.rgb(255, 23, 68))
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
        setPadding(dp(5), dp(6), dp(5), dp(6)); background = cardBackground(); setOnClickListener { action() }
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
        val shapes = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("DOT" to CrosshairShape.DOT, "CROSS" to CrosshairShape.CROSS, "CIRCLE" to CrosshairShape.CIRCLE).forEach { (label, shape) ->
            shapes.addView(smallActionButton(label) {
                updateEditingStyle(editingCrosshairStyle.copy(shape = shape))
            }, LinearLayout.LayoutParams(0, dp(36), 1f))
        }
        content.addView(shapes)

        content.addView(sectionLabel("NEON COLOR"))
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
                setOnClickListener { updateEditingStyle(editingCrosshairStyle.copy(colorHex = hex)) }
            }
            palette.addView(swatch, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        content.addView(palette)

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

    private fun addEditorSlider(content: LinearLayout, label: String, minValue: Int, maxValue: Int, initialValue: Int, onChanged: (Int) -> Unit) {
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

    private fun openPage(target: Class<*>, extraKey: String? = null, extraValue: String? = null) {
        val intent = Intent(context, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (extraKey != null && extraValue != null) intent.putExtra(extraKey, extraValue)
        openIntent(intent)
    }

    private fun openIntent(intent: Intent) {
        try { context.startActivity(intent) }
        catch (e: Exception) { showMessage("Tidak bisa membuka layar: ${e.message ?: "gagal"}") }
    }

    private fun openWriteSettings() {
        if (Settings.System.canWrite(context)) return
        openIntent(BrightnessController.requestAccessIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
        toggleLabels["Crosshair"]?.let { setToggleStatus(it, isCrosshairOn()) }
        toggleLabels["Monitor HUD"]?.let { setToggleStatus(it, isStatsOn()) }
        toggleLabels["Do Not Disturb"]?.let { setToggleStatus(it, DndController.isDndOn(context)) }
        toggleLabels["Auto Brightness"]?.let { setToggleStatus(it, AutoBrightnessController.isAutoOn(context)) }
        toggleLabels["Keep Screen On"]?.let { setToggleStatus(it, KeepAwakeController.isHeld()) }
        toggleLabels["Auto Rotate"]?.let { setToggleStatus(it, RotationController.isAutoRotateOn(context)) }
    }

    private fun panelBackground(radius: Int = 16): Drawable = NeonGlowDrawable(
        radiusPx = dp(radius).toFloat(),
        strokePx = dp(2).toFloat(),
        fillColor = Color.parseColor("#F008111D"),
        glowColor = Color.rgb(255, 18, 63)
    )

    private fun cardBackground(): Drawable = NeonGlowDrawable(
        radiusPx = dp(11).toFloat(),
        strokePx = dp(1).toFloat(),
        fillColor = Color.parseColor("#E51A171D"),
        glowColor = Color.argb(245, 255, 35, 88)
    )

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(color)
    }

    fun hide() {
        disposed = true
        collapseInProgress = false
        finishNotesEditing()
        if (crosshairEditorActive) finishCrosshairEditor(save = false, rebuild = false)
        expanded = false
        stopPeriodicUpdates()
        removeAllWindows()
        clearPanelReferences()
        unregisterConfigurationReceiver()
    }

    companion object {
        private val NEON = Color.rgb(255, 28, 76)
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

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
