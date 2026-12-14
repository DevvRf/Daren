package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.roundToInt

/** In-game editor and active Trigger bubbles. It owns only Macro windows, never the Floating Panel. */
class MacroTriggerOverlay(
    private val context: Context,
    private val profileId: String,
    private val store: MacroStore,
    private val onEditorClosed: (saved: Boolean) -> Unit,
    private val onTriggerEvent: (MacroTrigger, down: Boolean) -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val themePrefs = context.getSharedPreferences("gamesuite_floating_panel", Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density
    private val size = MacroShizukuClient.screenSize(context)
    private val triggers = store.loadTriggers(profileId).toMutableList()
    private val bubbleWindows = linkedMapOf<String, Pair<TextView, WindowManager.LayoutParams>>()
    private val targetWindows = linkedMapOf<String, Pair<TextView, WindowManager.LayoutParams>>()
    private val heldRepeatTriggers = linkedMapOf<String, MacroTrigger>()

    private var editorPanel: View? = null
    private var editorParams: WindowManager.LayoutParams? = null
    private var captureWindow: View? = null
    private var captureParams: WindowManager.LayoutParams? = null
    private var selectedId: String? = triggers.firstOrNull()?.id
    private var settingsDraft: MacroTrigger? = null
    private var editing = false
    private var editorMinimized = false
    private var capturingTarget = false
    private var closed = false
    private val themeChangeListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "theme_accent" && !closed) {
            Handler(Looper.getMainLooper()).post {
                if (!closed && !capturingTarget) renderBubbles(editMode = editing)
            }
        }
    }

    init {
        themePrefs.registerOnSharedPreferenceChangeListener(themeChangeListener)
    }

    private fun unregisterThemeListener() {
        try { themePrefs.unregisterOnSharedPreferenceChangeListener(themeChangeListener) } catch (_: Exception) { }
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()
    private fun selected(): MacroTrigger? = triggers.firstOrNull { it.id == selectedId }
    private fun themeAccent(): Int = try {
        Color.parseColor(themePrefs.getString("theme_accent", "#FF1744") ?: "#FF1744")
    } catch (_: Exception) {
        Color.rgb(255, 23, 68)
    }
    private fun accentWithAlpha(alpha: Int): Int = Color.argb(
        alpha.coerceIn(0, 255), Color.red(themeAccent()), Color.green(themeAccent()), Color.blue(themeAccent())
    )

    fun showEditor() {
        if (closed || editing) return
        editing = true
        try {
            renderEditor()
        } catch (error: Throwable) {
            failEditorOpen(error)
        }
    }

    /** Never let a failed WindowManager/layout operation leave the parent Floating Panel hidden. */
    private fun failEditorOpen(error: Throwable) {
        if (closed) return
        closed = true
        unregisterThemeListener()
        editing = false
        editorMinimized = false
        capturingTarget = false
        settingsDraft = null
        removeEditorPanel()
        removeCaptureWindow()
        clearBubbles()
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, "Macro Editor gagal dibuka: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            onEditorClosed(false)
        }
    }

    fun showActive() {
        if (closed || editing) return
        renderBubbles(editMode = false)
    }

    fun dismiss() {
        if (closed) return
        closed = true
        unregisterThemeListener()
        editorMinimized = false
        settingsDraft = null
        removeEditorPanel()
        removeCaptureWindow()
        clearBubbles()
    }

    private fun renderEditor() {
        if (closed || !editing || capturingTarget) return
        editorMinimized = false
        removeEditorPanel()
        clearBubbles()
        renderBubbles(editMode = true)

        val root = editorRoot()
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        val heading = moveHeading("MACRO  ·  ${triggers.size}/${MacroStore.MAX_TRIGGERS}")
        header.addView(heading, LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(actionButton("−", Color.parseColor("#18232E")) { minimizeEditor() },
            LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(5) })
        header.addView(actionButton("×", Color.parseColor("#18232E")) { cancelEditor() },
            LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(5) })
        header.addView(actionButton("SAVE", themeAccent(), darkText = true) { saveEditor() },
            LinearLayout.LayoutParams(dp(58), dp(36)))
        installPanelMove(heading)
        root.addView(header)

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(actionButton("+  ADD", Color.parseColor("#172B3A")) { addTrigger() },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6) })
        actions.addView(actionButton("SET TARGET", Color.parseColor("#172B3A")) { beginTargetPlacement() },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(actions)
        root.addView(label("Pilih trigger untuk mengatur mode dan posisi tombol."))

        if (triggers.isEmpty()) {
            val empty = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(16), dp(10), dp(16))
                background = panelSurface(selected = false)
            }
            empty.addView(TextView(context).apply {
                text = "NO TRIGGERS"
                textSize = 11f
                letterSpacing = 0.14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#D8E7F1"))
                gravity = Gravity.CENTER
            })
            empty.addView(label("Tambahkan trigger, lalu pasang target di layar game."))
            root.addView(empty, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(82))
                .apply { topMargin = dp(7) })
        } else {
            triggers.forEachIndexed { index, trigger ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(5), dp(7), dp(5))
                    background = panelSurface(selected = selectedId == trigger.id)
                }
                val target = if (trigger.hasTarget) {
                    "TARGET SET  ·  ${(trigger.targetX!! * (size.x - 1)).roundToInt()}, ${(trigger.targetY!! * (size.y - 1)).roundToInt()}"
                } else "TARGET NOT SET"
                val info = TextView(context).apply {
                    text = "TRIGGER 0${index + 1}  ·  ${modeSummary(trigger)}\n$target"
                    textSize = 9f
                    letterSpacing = 0.025f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (selectedId == trigger.id) Color.parseColor("#E7F5FC") else Color.parseColor("#B9CAD7"))
                    setPadding(dp(4), dp(5), dp(3), dp(5))
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    setOnClickListener { selectedId = trigger.id; renderEditor() }
                }
                row.addView(info, LinearLayout.LayoutParams(0, dp(48), 1f))
                row.addView(actionButton("EDIT", Color.parseColor("#1A3548")) {
                    openTriggerSettings(trigger.id)
                }, LinearLayout.LayoutParams(dp(46), dp(34)).apply { rightMargin = dp(5) })
                row.addView(actionButton("×", Color.parseColor("#30242A")) {
                    deleteTrigger(trigger.id)
                }, LinearLayout.LayoutParams(dp(34), dp(34)))
                root.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(60))
                    .apply { topMargin = dp(7) })
            }
        }

        selected()?.let { active ->
            root.addView(sectionLabel("BUTTON"))
            root.addView(seekRow("Ukuran tombol", active.sizeDp, 88, "${active.sizeDp} dp", min = 32) { value ->
                updateSelected { it.copy(sizeDp = value.coerceIn(32, 88)) }
            })
            root.addView(seekRow("Opacity", active.visibilityPercent, 100, "${active.visibilityPercent}%", min = 10) { value ->
                updateSelected { it.copy(visibilityPercent = value.coerceIn(10, 100)) }
            })
        }
        root.addView(label("Drag bubble untuk memindahkan posisi trigger."))
        installEditorWindow(root, maxWidthDp = 344, maxHeightDp = 450)
    }

    private fun renderTriggerSettings() {
        val draft = settingsDraft ?: run { renderEditor(); return }
        if (closed || !editing || capturingTarget) return
        editorMinimized = false
        removeEditorPanel()
        clearBubbles()
        renderBubbles(editMode = true)

        val root = editorRoot()
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        val heading = moveHeading("TRIGGER 0${triggerNumber(draft)}")
        header.addView(heading, LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(actionButton("−", Color.parseColor("#18232E")) { minimizeEditor() },
            LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(5) })
        header.addView(actionButton("×", Color.parseColor("#18232E")) { cancelTriggerSettings() },
            LinearLayout.LayoutParams(dp(36), dp(36)))
        installPanelMove(heading)
        root.addView(header)

        val target = if (draft.hasTarget) {
            "TARGET  ·  ${(draft.targetX!! * (size.x - 1)).roundToInt()}, ${(draft.targetY!! * (size.y - 1)).roundToInt()}"
        } else "TARGET BELUM DIPASANG"
        root.addView(label(target))
        root.addView(sectionLabel("BEHAVIOR"))

        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            Triple(MacroTriggerMode.TAP, "TAP", "Sekali"),
            Triple(MacroTriggerMode.REPEAT, "REPEAT", "Ditahan"),
            Triple(MacroTriggerMode.DOUBLE, "DOUBLE", "Dua tap")
        ).forEach { (mode, title, subtitle) ->
            modeRow.addView(modeChoice(title, subtitle, draft.mode == mode) {
                updateSettingsDraft { it.copy(mode = mode) }
                renderTriggerSettings()
            }, LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                if (mode != MacroTriggerMode.DOUBLE) rightMargin = dp(5)
            })
        }
        root.addView(modeRow)

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(7), 0, dp(2))
        }
        when (draft.mode) {
            MacroTriggerMode.TAP -> controls.addView(seekRow("Durasi tekan", draft.tapPressDurationMs, 500,
                "${draft.tapPressDurationMs} ms", min = 1,
                onStopTracking = { renderTriggerSettings() }) { value ->
                updateSettingsDraft { it.copy(tapPressDurationMs = value.coerceIn(1, 500)) }
            })
            MacroTriggerMode.REPEAT -> {
                controls.addView(seekRow("Interval", draft.repeatIntervalMs, 1000,
                    "${draft.repeatIntervalMs} ms", min = 80,
                    onStopTracking = { renderTriggerSettings() }) { value ->
                    updateSettingsDraft {
                        val interval = value.coerceIn(80, 1000)
                        val press = (interval * 0.36f).toInt()
                            .coerceIn(30, minOf(65, interval - 12).coerceAtLeast(30))
                        it.copy(repeatIntervalMs = interval, repeatPressDurationMs = press)
                    }
                })
                controls.addView(label("Berulang selama tombol ditahan. Lepaskan untuk berhenti."))
            }
            MacroTriggerMode.DOUBLE -> controls.addView(seekRow("Jeda antar tap", draft.doubleDelayMs, 500,
                "${draft.doubleDelayMs} ms", min = 30,
                onStopTracking = { renderTriggerSettings() }) { value ->
                updateSettingsDraft {
                    val delay = value.coerceIn(30, 500)
                    it.copy(doubleDelayMs = delay,
                        doublePressDurationMs = minOf(30, (delay - 5).coerceAtLeast(1)))
                }
            })
        }
        controls.addView(label(previewText(draft)))
        controls.addView(previewTimeline(draft),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(20)))
        root.addView(controls)

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        footer.addView(actionButton("RESET", Color.parseColor("#182B39")) { resetTriggerSettings() },
            LinearLayout.LayoutParams(0, dp(38), 0.9f).apply { rightMargin = dp(5) })
        footer.addView(actionButton("CANCEL", Color.parseColor("#182B39")) { cancelTriggerSettings() },
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(5) })
        footer.addView(actionButton("SAVE", themeAccent(), darkText = true) { saveTriggerSettings() },
            LinearLayout.LayoutParams(0, dp(38), 0.9f))
        root.addView(footer)
        installEditorWindow(root, maxWidthDp = 344, maxHeightDp = 420)
    }

    private fun panelSurface(selected: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(9).toFloat()
        setColor(if (selected) accentWithAlpha(38) else Color.parseColor("#121C26"))
        setStroke(dp(1), if (selected) themeAccent() else Color.parseColor("#293B49"))
    }

    private fun editorRoot() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(15).toFloat()
            setColor(Color.parseColor("#F20A1018"))
            setStroke(dp(1), Color.parseColor("#334758"))
        }
        elevation = dp(12).toFloat()
    }

    private fun moveHeading(value: String) = TextView(context).apply {
        text = value
        textSize = 13f
        letterSpacing = 0.12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.parseColor("#C7D9E8"))
        setPadding(dp(3), dp(8), dp(8), dp(8))
        isClickable = true
    }

    private fun installEditorWindow(root: View, maxWidthDp: Int, maxHeightDp: Int) {
        val scroll = android.widget.ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            addView(root)
        }
        val width = minOf(dp(maxWidthDp), (size.x - dp(24)).coerceAtLeast(dp(280)))
        val params = WindowManager.LayoutParams(
            width, minOf(dp(maxHeightDp), (size.y - dp(48)).coerceAtLeast(dp(280))),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = panelX.coerceIn(dp(4), (size.x - width - dp(4)).coerceAtLeast(dp(4)))
            y = panelY.coerceIn(dp(4), (size.y - dp(80)).coerceAtLeast(dp(4)))
        }
        addViewSafe("editor", scroll, params)
    }

    private fun modeChoice(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(if (selected) accentWithAlpha(42) else Color.parseColor("#141F2A"))
                setStroke(dp(1), if (selected) themeAccent() else Color.parseColor("#2A3B4A"))
            }
            addView(TextView(context).apply {
                text = title
                textSize = 10f
                letterSpacing = 0.06f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(if (selected) Color.WHITE else Color.parseColor("#C4D0D9"))
            })
            addView(TextView(context).apply {
                text = subtitle
                textSize = 8f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#8294A3"))
            })
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun openTriggerSettings(id: String) {
        selectedId = id
        settingsDraft = selected()?.copy()
        if (settingsDraft == null) return
        renderTriggerSettings()
    }

    private fun updateSettingsDraft(transform: (MacroTrigger) -> MacroTrigger) {
        val current = settingsDraft ?: return
        settingsDraft = transform(current).sanitized()
    }

    private fun saveTriggerSettings() {
        val draft = settingsDraft ?: return
        replaceTrigger(draft.sanitized())
        settingsDraft = null
        renderEditor()
    }

    private fun cancelTriggerSettings() {
        settingsDraft = null
        renderEditor()
    }

    private fun resetTriggerSettings() {
        val current = settingsDraft ?: return
        settingsDraft = current.copy(
            mode = MacroTriggerMode.TAP,
            tapPressDurationMs = 40,
            repeatPressDurationMs = 40,
            repeatIntervalMs = 110,
            doublePressDurationMs = 30,
            doubleDelayMs = 120
        ).sanitized()
        renderTriggerSettings()
    }

    private fun deleteTrigger(id: String) {
        triggers.removeAll { it.id == id }
        selectedId = triggers.firstOrNull()?.id
        renderEditor()
    }

    private fun modeSummary(trigger: MacroTrigger): String = when (trigger.mode) {
        MacroTriggerMode.TAP -> "TAP · ${trigger.tapPressDurationMs} ms"
        MacroTriggerMode.REPEAT -> "REPEAT · tiap ${trigger.repeatIntervalMs} ms"
        MacroTriggerMode.DOUBLE -> "DOUBLE · jeda ${trigger.doubleDelayMs} ms"
    }

    private fun previewTimeline(trigger: MacroTrigger): View = FrameLayout(context).apply {
        setBackgroundColor(Color.parseColor("#121D28"))
        post {
            if (width <= 0) return@post
            val pulseWidth = dp(8)
            val duration = 600f
            val positions = when (trigger.mode) {
                MacroTriggerMode.TAP -> listOf(0.04f)
                MacroTriggerMode.DOUBLE -> listOf(0.04f, (0.04f + trigger.doubleDelayMs / duration).coerceAtMost(0.94f))
                MacroTriggerMode.REPEAT -> {
                    val interval = trigger.repeatIntervalMs.coerceAtLeast(80)
                    val count = (600 / interval).coerceAtLeast(1).coerceAtMost(24)
                    (0 until count).map { (it * interval / duration).coerceIn(0f, 0.96f) }
                }
            }
            positions.forEach { fraction ->
                addView(View(context).apply { setBackgroundColor(themeAccent()) },
                    FrameLayout.LayoutParams(pulseWidth, dp(13), Gravity.START or Gravity.CENTER_VERTICAL).apply {
                        leftMargin = (fraction * (width - pulseWidth).coerceAtLeast(0)).toInt()
                    })
            }
        }
    }

    private fun minimizeEditor() {
        if (closed || !editing || editorMinimized || capturingTarget) return
        editorMinimized = true
        removeEditorPanel()
        clearBubbles()
        renderBubbles(editMode = true)
        val mini = actionButton("◉  MACRO · BUKA", themeAccent(), darkText = true) {
            restoreEditor()
        }
        mini.contentDescription = "Buka kembali Macro Editor"
        installEditorWindow(mini, maxWidthDp = 176, maxHeightDp = 46)
    }

    private fun restoreEditor() {
        if (closed || !editing || !editorMinimized) return
        editorMinimized = false
        if (settingsDraft != null) renderTriggerSettings() else renderEditor()
    }

    private var panelX: Int = dp(18)
    private var panelY: Int = dp(24)

    private fun installPanelMove(handle: View) {
        handle.setOnTouchListener { _, event ->
            val params = editorParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    moveStartX = params.x
                    moveStartY = params.y
                    moveRawX = event.rawX
                    moveRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (moveStartX + event.rawX - moveRawX).toInt()
                        .coerceIn(dp(4), (size.x - (editorParams?.width ?: dp(300)) - dp(4)).coerceAtLeast(dp(4)))
                    params.y = (moveStartY + event.rawY - moveRawY).toInt()
                        .coerceIn(dp(4), (size.y - dp(80)).coerceAtLeast(dp(4)))
                    panelX = params.x; panelY = params.y
                    editorPanel?.let { panel -> try { wm.updateViewLayout(panel, params) } catch (_: Exception) { } }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private var moveStartX = 0
    private var moveStartY = 0
    private var moveRawX = 0f
    private var moveRawY = 0f

    private fun addTrigger() {
        if (triggers.size >= MacroStore.MAX_TRIGGERS) {
            Toast.makeText(context, "Maksimal ${MacroStore.MAX_TRIGGERS} Trigger untuk satu game.", Toast.LENGTH_SHORT).show()
            return
        }
        val index = triggers.size
        val trigger = MacroTrigger(
            triggerX = if (index == 0) 0.76f else 0.83f,
            triggerY = if (index == 0) 0.78f else 0.64f
        )
        triggers.add(trigger)
        selectedId = trigger.id
        renderEditor()
    }

    private fun beginTargetPlacement() {
        val trigger = selected() ?: run {
            Toast.makeText(context, "Tambah Trigger terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        capturingTarget = true
        removeEditorPanel()
        clearBubbles()

        val capture = FrameLayout(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true // This full-screen overlay must receive the target-placement tap.
            val banner = TextView(context).apply {
                text = "◎  TAP LOKASI TARGET DI LAYAR GAME          BATAL ✕"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(12), 0)
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#F20B1A2D"))
                    setStroke(dp(1), Color.parseColor("#63CFFF"))
                }
            }
            val bannerWidth = minOf(dp(350), (size.x - dp(24)).coerceAtLeast(dp(220)))
            addView(banner, FrameLayout.LayoutParams(bannerWidth, dp(54), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(12)
            })
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val bannerLeft = (size.x - bannerWidth) / 2f
                    val onBanner = event.rawY <= dp(76) && event.rawX >= bannerLeft && event.rawX <= bannerLeft + bannerWidth
                    if (onBanner && event.rawX >= bannerLeft + bannerWidth - dp(86)) {
                        capturingTarget = false
                        removeCaptureWindow()
                        renderEditor()
                    } else if (!onBanner) {
                        val updated = trigger.copy(
                            targetX = (event.rawX / size.x.toFloat()).coerceIn(0f, 1f),
                            targetY = (event.rawY / size.y.toFloat()).coerceIn(0f, 1f)
                        )
                        replaceTrigger(updated)
                        capturingTarget = false
                        removeCaptureWindow()
                        renderEditor()
                    }
                }
                true
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        addViewSafe("capture", capture, params)
    }

    private fun saveEditor() {
        settingsDraft = null
        if (triggers.any { !it.hasTarget }) {
            Toast.makeText(context, "Pasang Target untuk setiap Trigger sebelum menyimpan.", Toast.LENGTH_LONG).show()
            return
        }
        if (!store.saveTriggers(profileId, triggers)) {
            Toast.makeText(context, "Gagal menyimpan konfigurasi Macro.", Toast.LENGTH_LONG).show()
            return
        }
        editing = false
        closed = true
        editorMinimized = false
        unregisterThemeListener()
        removeEditorPanel(); removeCaptureWindow(); clearBubbles()
        Toast.makeText(context, "Macro disimpan · ${triggers.size} Trigger", Toast.LENGTH_SHORT).show()
        onEditorClosed(true)
    }

    private fun cancelEditor() {
        editing = false
        settingsDraft = null
        closed = true
        editorMinimized = false
        unregisterThemeListener()
        removeEditorPanel(); removeCaptureWindow(); clearBubbles()
        onEditorClosed(false)
    }

    private fun updateSelected(transform: (MacroTrigger) -> MacroTrigger) {
        val current = selected() ?: return
        replaceTrigger(transform(current).sanitized())
    }

    private fun replaceTrigger(next: MacroTrigger) {
        val index = triggers.indexOfFirst { it.id == next.id }
        if (index >= 0) triggers[index] = next.sanitized()
        renderBubbles(editMode = editing && !capturingTarget)
    }

    private fun renderBubbles(editMode: Boolean) {
        clearBubbles()
        triggers.forEachIndexed { index, trigger ->
            trigger.targetX?.let { tx ->
                val ty = trigger.targetY ?: return@let
                val marker = targetMarker(index + 1)
                val w = dp(92); val h = dp(48)
                val params = WindowManager.LayoutParams(w, h,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = ((tx * size.x).toInt() - w / 2).coerceIn(0, (size.x - w).coerceAtLeast(0))
                    y = ((ty * size.y).toInt() - h / 2).coerceIn(0, (size.y - h).coerceAtLeast(0))
                }
                addBubbleWindow("target-${trigger.id}", marker, params, targetWindows)
            }
            val bubble = triggerBubble(index + 1, trigger)
            val diameter = dp(trigger.sizeDp)
            val params = WindowManager.LayoutParams(diameter, diameter,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT).apply {
                gravity = Gravity.TOP or Gravity.START
                x = ((trigger.triggerX * size.x).toInt() - diameter / 2).coerceIn(0, (size.x - diameter).coerceAtLeast(0))
                y = ((trigger.triggerY * size.y).toInt() - diameter / 2).coerceIn(0, (size.y - diameter).coerceAtLeast(0))
            }
            bubble.alpha = trigger.visibilityPercent / 100f
            bubble.setOnTouchListener(createBubbleTouch(trigger, params, editMode))
            addBubbleWindow("trigger-${trigger.id}", bubble, params, bubbleWindows)
        }
    }

    private fun createBubbleTouch(triggerAtCreation: MacroTrigger, params: WindowManager.LayoutParams, editMode: Boolean): View.OnTouchListener {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        return View.OnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX; downRawY = event.rawY
                    startX = params.x; startY = params.y
                    moved = false
                    if (!editMode) {
                        if (triggerAtCreation.mode == MacroTriggerMode.REPEAT) {
                            if (heldRepeatTriggers.containsKey(triggerAtCreation.id)) return@OnTouchListener true
                            heldRepeatTriggers[triggerAtCreation.id] = triggerAtCreation
                        }
                        onTriggerEvent(triggerAtCreation, true)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (editMode && (abs(dx) > dp(4) || abs(dy) > dp(4))) {
                        moved = true
                        params.x = (startX + dx).toInt().coerceIn(0, size.x - params.width)
                        params.y = (startY + dy).toInt().coerceIn(0, size.y - params.height)
                        try { wm.updateViewLayout(view, params) } catch (_: Exception) { }
                        val id = triggerAtCreation.id
                        val index = triggers.indexOfFirst { it.id == id }
                        if (index >= 0) triggers[index] = triggers[index].copy(
                            triggerX = ((params.x + params.width / 2f) / size.x).coerceIn(0f, 1f),
                            triggerY = ((params.y + params.height / 2f) / size.y).coerceIn(0f, 1f)
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (editMode) {
                        if (!moved) {
                            selectedId = triggerAtCreation.id
                            renderEditor()
                        } else {
                            val current = triggers.firstOrNull { it.id == triggerAtCreation.id }
                            if (current != null) renderBubbles(editMode = true)
                        }
                    } else {
                        val cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
                        if (triggerAtCreation.mode == MacroTriggerMode.REPEAT) {
                            heldRepeatTriggers.remove(triggerAtCreation.id)?.let { held ->
                                onTriggerEvent(held, false)
                            }
                        } else if (!cancelled) {
                            onTriggerEvent(triggerAtCreation, false)
                        }
                    }
                    true
                }
                else -> true
            }
        }
    }

    private fun triggerBubble(number: Int, trigger: MacroTrigger): TextView = TextView(context).apply {
        // A clean, circular bubble: no rectangular label or text over the game.
        text = ""
        contentDescription = "Macro Trigger $number · ${modeSummary(trigger)}"
        gravity = Gravity.CENTER
        isClickable = true
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accentWithAlpha(210))
            setStroke(dp(2), themeAccent())
        }
    }

    private fun targetMarker(number: Int): TextView = TextView(context).apply {
        text = "◎\nTARGET $number"
        textSize = 9f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#A5E7FF"))
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(accentWithAlpha(74))
            setStroke(dp(1), accentWithAlpha(220))
        }
    }

    private fun addBubbleWindow(
        key: String,
        view: TextView,
        params: WindowManager.LayoutParams,
        destination: MutableMap<String, Pair<TextView, WindowManager.LayoutParams>>
    ) {
        try {
            wm.addView(view, params)
            destination[key] = view to params
        } catch (_: Exception) { }
    }

    private fun stopHeldRepeats() {
        if (heldRepeatTriggers.isEmpty()) return
        val held = heldRepeatTriggers.values.toList()
        heldRepeatTriggers.clear()
        held.forEach { trigger -> onTriggerEvent(trigger, false) }
    }

    private fun clearBubbles() {
        // Window rebuild/removal may prevent the original bubble receiving ACTION_UP.
        stopHeldRepeats()
        bubbleWindows.values.forEach { try { wm.removeView(it.first) } catch (_: Exception) { } }
        targetWindows.values.forEach { try { wm.removeView(it.first) } catch (_: Exception) { } }
        bubbleWindows.clear(); targetWindows.clear()
    }

    private fun addViewSafe(key: String, view: View, params: WindowManager.LayoutParams) {
        try {
            wm.addView(view, params)
            when (key) {
                "editor" -> { editorPanel = view; editorParams = params }
                "capture" -> { captureWindow = view; captureParams = params }
            }
        } catch (error: Throwable) {
            when (key) {
                "editor" -> failEditorOpen(error)
                "capture" -> {
                    capturingTarget = false
                    Handler(Looper.getMainLooper()).post { if (!closed) renderEditor() }
                }
            }
        }
    }

    private fun removeEditorPanel() {
        editorPanel?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        editorPanel = null; editorParams = null
    }

    private fun removeCaptureWindow() {
        captureWindow?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        captureWindow = null; captureParams = null
    }

    private fun triggerNumber(trigger: MacroTrigger): Int = triggers.indexOfFirst { it.id == trigger.id } + 1

    private fun previewText(trigger: MacroTrigger): String = when (trigger.mode) {
        MacroTriggerMode.TAP -> "PREVIEW · 1 TAP · ${trigger.tapPressDurationMs} ms"
        MacroTriggerMode.REPEAT -> "PREVIEW · REPEAT WHILE HELD · ${trigger.repeatIntervalMs} ms"
        MacroTriggerMode.DOUBLE -> "PREVIEW · 2 TAP · ${trigger.doubleDelayMs} ms GAP"
    }

    private fun sectionLabel(value: String) = TextView(context).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.14f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.parseColor("#75CDEF"))
        setPadding(dp(3), dp(9), dp(3), dp(5))
    }

    private fun label(value: String) = TextView(context).apply {
        text = value
        textSize = 11f
        setTextColor(Color.parseColor("#D6E3EF"))
        setPadding(dp(3), dp(4), dp(3), dp(5))
    }

    private fun actionButton(title: String, fill: Int, darkText: Boolean = false, onClick: () -> Unit): TextView = TextView(context).apply {
        text = title
        textSize = 10f
        letterSpacing = 0.08f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(if (darkText) Color.parseColor("#092033") else Color.parseColor("#D9F0FA"))
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(fill)
            setStroke(dp(1), if (fill == Color.parseColor("#51BFE7")) fill else Color.parseColor("#275271"))
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun seekRow(
        title: String,
        value: Int,
        maxValue: Int,
        display: String,
        min: Int = 0,
        onStopTracking: (() -> Unit)? = null,
        onChanged: (Int) -> Unit
    ): View {
        val wrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(5), dp(3), dp(2)) }
        val labelView = TextView(context).apply {
            text = "$title · $display"
            textSize = 10f
            setTextColor(Color.parseColor("#E2EDF5"))
        }
        val seek = SeekBar(context).apply {
            max = (maxValue - min).coerceAtLeast(1)
            progress = (value - min).coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#62CFF8"))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#8BE3FF"))
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val next = progress + min
                labelView.text = "$title · ${when (title) { "Ukuran tombol" -> "$next dp"; "Opacity" -> "$next%"; else -> "$next ms" }}"
                if (fromUser) onChanged(next)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) { (onStopTracking ?: { renderEditor() }).invoke() }
        })
        wrap.addView(labelView); wrap.addView(seek)
        return wrap
    }
}
