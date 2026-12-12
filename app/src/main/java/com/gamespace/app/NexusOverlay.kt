package com.gamespace.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Nexus-owned overlay layer. It has its own editor, target bubbles, trigger bubble,
 * template draft, and sequential execution callback. It does not instantiate Macro UI.
 */
class NexusOverlay(
    private val context: Context,
    private val store: NexusStore,
    private val gamePackage: String,
    initialTemplate: NexusTemplate,
    private val onEditorClosed: (Boolean) -> Unit = {},
    private val onSequenceRequested: (NexusTemplate, (String?) -> Unit) -> Unit = { _, done -> done("Nexus runtime tidak tersedia.") }
) {
    private data class AppChoice(val packageName: String, val label: String) {
        override fun toString(): String = label
    }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val themePrefs = context.getSharedPreferences("gamesuite_floating_panel", Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density
    private val screen = NexusShizukuClient.screenSize(context)
    private val main = Handler(Looper.getMainLooper())
    private var draft = initialTemplate.sanitized()
    private val bubbleWindows = linkedMapOf<String, Pair<TextView, WindowManager.LayoutParams>>()
    private var editorView: View? = null
    private var editorParams: WindowManager.LayoutParams? = null
    private var targetRows: LinearLayout? = null
    private var templateNameInput: EditText? = null
    private var triggerAppSpinner: Spinner? = null
    private var targetAppSpinner: Spinner? = null
    private var bubbleSettingsView: View? = null
    private var bubbleSettingsParams: WindowManager.LayoutParams? = null
    private var appChoicesCache: List<AppChoice>? = null
    private var editing = false
    private var settingsExpanded = false
    private var compactSettings = false
    private var dismissed = false
    private var closeCallbackSent = false
    private var selectedTargetId: String? = draft.targets.firstOrNull()?.id
    private val sequenceBusy = AtomicBoolean(false)
    private var accent = runCatching { Color.parseColor(themePrefs.getString("theme_accent", "#FF1744") ?: "#FF1744") }.getOrDefault(Color.rgb(255, 23, 68))
    private var panelStartRawX = 0f
    private var panelStartRawY = 0f
    private var panelStartX = 0
    private var panelStartY = 0

    private fun dp(value: Int) = (value * density + 0.5f).toInt()

    fun showEditor() {
        if (dismissed) return
        editing = true
        buildEditor()
        renderEditBubbles()
    }

    fun showActive() {
        if (dismissed || draft.targets.isEmpty()) return
        editing = false
        renderActiveBubbles()
    }

    fun dismiss() {
        if (dismissed) return
        dismissed = true
        removeBubbleSettings()
        removeEditor()
        clearBubbles()
    }

    private fun buildEditor() {
        removeEditor()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = panelDrawable()
            elevation = dp(18).toFloat()
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dragHandle = TextView(context).apply {
            text = "⠿  NEXUS  /  SEQUENCE LAB"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.075f
            setTextColor(Color.WHITE)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        header.addView(dragHandle, LinearLayout.LayoutParams(0, dp(42), 1f))
        header.addView(editorButton(if (settingsExpanded) "HIDE" else "SET", Color.rgb(26, 70, 91)) {
            settingsExpanded = !settingsExpanded
            buildEditor()
            renderEditBubbles()
        }, LinearLayout.LayoutParams(dp(48), dp(38)).apply { rightMargin = dp(4) })
        header.addView(editorButton(if (compactSettings) "FULL" else "SMALL", Color.rgb(37, 49, 68)) {
            compactSettings = !compactSettings
            buildEditor()
            renderEditBubbles()
        }, LinearLayout.LayoutParams(dp(54), dp(38)).apply { rightMargin = dp(4) })
        header.addView(editorButton("+", Color.rgb(26, 70, 91)) { addTarget() }, LinearLayout.LayoutParams(dp(38), dp(38)).apply {
            rightMargin = dp(4)
        })
        header.addView(editorButton("SAVE", accent, true) { saveDraft() }, LinearLayout.LayoutParams(dp(58), dp(38)))
        header.addView(editorButton("✕", Color.rgb(48, 53, 66)) { closeEditor(false) }, LinearLayout.LayoutParams(dp(38), dp(38)).apply {
            leftMargin = dp(4)
        })
        dragHandle.setOnTouchListener { _, event ->
            val params = editorParams
            if (params == null) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    panelStartRawX = event.rawX
                    panelStartRawY = event.rawY
                    panelStartX = params.x
                    panelStartY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = panelStartX + (event.rawX - panelStartRawX).roundToInt()
                    params.y = (panelStartY + (event.rawY - panelStartRawY).roundToInt()).coerceIn(0, screen.y - dp(100))
                    runCatching { wm.updateViewLayout(editorView, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
        root.addView(header)

        val hint = TextView(context).apply {
            text = "TRIGGER CORE → TARGET SEQUENCE     TAP = POINT  /  SLIDE = DIRECTIONAL TRACK"
            textSize = 10f
            setTextColor(Color.rgb(163, 185, 205))
            setPadding(dp(3), dp(2), dp(3), dp(8))
        }
        root.addView(hint)

        val scroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(body)
        scroll.visibility = if (settingsExpanded) View.VISIBLE else View.GONE

        body.addView(section("TEMPLATE"))
        val name = EditText(context).apply {
            setSingleLine(true)
            textSize = 13f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            this.hint = "Nama template Nexus"
            setText(draft.name)
            background = inputDrawable()
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        templateNameInput = name
        body.addView(name, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply {
            bottomMargin = dp(8)
        })

        val apps = appChoicesCache ?: listOf(
            AppChoice(draft.triggerPackage, "${draft.triggerAppName}  ·  ${draft.triggerPackage}"),
            AppChoice(draft.targetPackage, "${draft.targetAppName}  ·  ${draft.targetPackage}")
        ).filter { it.packageName.isNotBlank() }.distinctBy { it.packageName }
        body.addView(section("TRIGGER SOFTWARE"))
        triggerAppSpinner = appSpinner(apps, draft.triggerPackage)
        body.addView(triggerAppSpinner, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply {
            bottomMargin = dp(8)
        })
        body.addView(TextView(context).apply {
            text = "Trigger Software harus sama dengan game aktif di Library. Target Software boleh berbeda."
            textSize = 8f
            setTextColor(Color.rgb(145, 164, 183))
            setPadding(dp(2), 0, dp(2), dp(7))
        })
        body.addView(section("TARGET SOFTWARE"))
        targetAppSpinner = appSpinner(apps, draft.targetPackage)
        body.addView(targetAppSpinner, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply {
            bottomMargin = dp(6)
        })
        body.addView(TextView(context).apply {
            text = "Sentuhan hanya dapat diterima aplikasi yang sedang berada di layar depan. Untuk hasil langsung, jalankan Nexus saat Target Software sedang terbuka."
            textSize = 9f
            setTextColor(Color.rgb(150, 170, 190))
            setPadding(dp(2), 0, dp(2), dp(8))
        })

        val targetHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(5))
        }
        targetHeader.addView(section("TARGET SEQUENCE"), LinearLayout.LayoutParams(0, dp(30), 1f))
        targetHeader.addView(editorButton("+ ADD", Color.rgb(26, 70, 91)) { addTarget() }, LinearLayout.LayoutParams(dp(88), dp(34)))
        body.addView(targetHeader)

        targetRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(targetRows)
        renderTargetRows()

        val settingsHeight = (screen.y - dp(112)).coerceAtLeast(dp(150))
            .coerceAtMost(dp(if (compactSettings) 230 else 410))
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, if (settingsExpanded) settingsHeight else 0))
        root.addView(TextView(context).apply {
            text = if (settingsExpanded) "TUTUP SETTING UNTUK MELIHAT AREA GAME" else "GESER BUBBLE · SET UNTUK PENGATURAN"
            textSize = 8f
            letterSpacing = 0.08f
            setTextColor(accent)
            setPadding(dp(2), dp(7), dp(2), 0)
        })

        val width = minOf(dp(430), (screen.x - dp(20)).coerceAtLeast(dp(280)))
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(17)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            setTitle("Nexus Editor")
        }
        try {
            wm.addView(root, params)
            editorView = root
            editorParams = params
            loadAppChoicesAsync()
        } catch (error: Throwable) {
            Toast.makeText(context, "Nexus Editor gagal dibuka: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            closeEditor(false)
        }
    }

    private fun renderTargetRows() {
        val container = targetRows ?: return
        container.removeAllViews()
        draft.targets.forEachIndexed { index, target ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), dp(7), dp(9), dp(8))
                background = rounded(Color.rgb(19, 20, 27), Color.argb(125, Color.red(accent), Color.green(accent), Color.blue(accent)), dp(11))
            }
            val top = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(TextView(context).apply {
                text = "TARGET ${index + 1}  /  ${if (target.actionType == NexusTarget.ACTION_SLIDE) "SLIDE TRACK" else "TAP POINT"}"
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(accent)
            }, LinearLayout.LayoutParams(0, dp(30), 1f))
            top.addView(editorButton("REMOVE", Color.rgb(67, 38, 48)) { removeTarget(target.id) }, LinearLayout.LayoutParams(dp(70), dp(30)))
            card.addView(top)

            val labelInput = EditText(context).apply {
                setSingleLine(true)
                textSize = 11f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.GRAY)
                hint = "Nama aksi, contoh: Skill 1"
                setText(target.label)
                background = inputDrawable()
                setPadding(dp(8), dp(5), dp(8), dp(5))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        updateTarget(target.id) { it.copy(label = s?.toString().orEmpty()) }
                    }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }
            card.addView(labelInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)).apply {
                topMargin = dp(4)
            })

            card.addView(TextView(context).apply {
                text = "SETTINGS LINKED TO THIS BUBBLE  ·  tap its marker on the game screen to edit opacity, size, timing and slide path."
                textSize = 8f
                setTextColor(Color.rgb(145, 164, 183))
                setPadding(dp(2), dp(7), dp(2), dp(4))
            })
            container.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(7)
            })
        }
        if (draft.targets.isEmpty()) {
            container.addView(TextView(context).apply {
                text = "Belum ada Target. Tekan ADD TARGET untuk menambahkan titik sentuh."
                textSize = 10f
                setTextColor(Color.rgb(170, 188, 205))
                setPadding(dp(4), dp(8), dp(4), dp(12))
            })
        }
    }

    private fun seekDisplay(title: String, value: Int, suffix: String): String =
        if (suffix == " ms") "$title · $value ms / ${String.format(java.util.Locale.US, "%.2f s", value / 1000f)}"
        else "$title · $value$suffix"

    private fun seekLine(
        title: String,
        value: Int,
        max: Int,
        suffix: String,
        onChanged: (Int) -> Unit
    ): Pair<TextView, SeekBar> {
        val label = TextView(context).apply {
            text = seekDisplay(title, value, suffix)
            textSize = 9f
            setTextColor(Color.rgb(211, 225, 238))
            setPadding(dp(1), dp(5), dp(1), 0)
        }
        val seek = SeekBar(context).apply {
            this.max = max
            progress = value.coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                label.text = seekDisplay(title, progress, suffix)
                if (fromUser) onChanged(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        return label to seek
    }

    private fun appSpinner(options: List<AppChoice>, selectedPackage: String): Spinner {
        val spinner = Spinner(context)
        val adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, options)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        val index = options.indexOfFirst { it.packageName == selectedPackage }
        spinner.setSelection(index.coerceAtLeast(0))
        return spinner
    }

    private fun loadAppChoicesAsync() {
        if (appChoicesCache != null) return
        Thread({
            val choices = loadAppChoices()
            main.post {
                if (dismissed || !editing || editorView == null) return@post
                appChoicesCache = choices
                triggerAppSpinner?.let { setSpinnerChoices(it, choices, draft.triggerPackage) }
                targetAppSpinner?.let { setSpinnerChoices(it, choices, draft.targetPackage) }
            }
        }, "Nexus-AppChoices").start()
    }

    private fun setSpinnerChoices(spinner: Spinner, choices: List<AppChoice>, selectedPackage: String) {
        val adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, choices)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        val index = choices.indexOfFirst { it.packageName == selectedPackage }
        spinner.setSelection(index.coerceAtLeast(0))
    }

    private fun loadAppChoices(): List<AppChoice> {
        appChoicesCache?.let { return it }
        val pm = context.packageManager
        val choices = runCatching {
            pm.getInstalledApplications(0)
                .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                .map { info -> AppChoice(info.packageName, pm.getApplicationLabel(info).toString() + "  ·  " + info.packageName) }
                .sortedBy { it.label.lowercase() }
                .toMutableList()
        }.getOrElse { mutableListOf() }
        fun ensure(packageName: String, label: String) {
            if (packageName.isNotBlank() && choices.none { it.packageName == packageName }) {
                choices.add(0, AppChoice(packageName, "$label  ·  $packageName"))
            }
        }
        ensure(gamePackage, gamePackage)
        ensure(draft.triggerPackage, draft.triggerAppName)
        ensure(draft.targetPackage, draft.targetAppName)
        return choices
    }

    private fun saveDraft() {
        val name = templateNameInput?.text?.toString()?.trim().orEmpty().ifBlank { "Nexus Template" }
        val triggerApp = triggerAppSpinner?.selectedItem as? AppChoice
        val targetApp = targetAppSpinner?.selectedItem as? AppChoice
        val selectedTriggerPackage = triggerApp?.packageName ?: draft.triggerPackage
        if (selectedTriggerPackage != gamePackage) {
            Toast.makeText(
                context,
                "Trigger Software harus sama dengan game yang sedang aktif di Library. Beralih ke sesi game tersebut untuk membuat template Nexus.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val updated = draft.copy(
            name = name,
            triggerPackage = selectedTriggerPackage,
            triggerAppName = triggerApp?.label?.substringBefore("  ·  ") ?: draft.triggerAppName,
            targetPackage = targetApp?.packageName ?: draft.targetPackage,
            targetAppName = targetApp?.label?.substringBefore("  ·  ") ?: draft.targetAppName
        ).sanitized()
        if (updated.targets.isEmpty()) {
            Toast.makeText(context, "Tambahkan minimal satu Target sebelum menyimpan template.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!store.saveTemplate(updated)) {
            Toast.makeText(context, "Template Nexus gagal disimpan. Periksa Trigger Software dan Target Software.", Toast.LENGTH_LONG).show()
            return
        }
        draft = updated
        closeEditor(true)
    }

    private fun addTarget() {
        if (draft.targets.size >= NexusLimits.MAX_TARGETS) {
            Toast.makeText(context, "Maksimal ${NexusLimits.MAX_TARGETS} Target per template.", Toast.LENGTH_SHORT).show()
            return
        }
        val index = draft.targets.size
        val newTarget = NexusTarget(
            label = "Target ${index + 1}",
            x = (0.72f + (index % 3) * 0.05f).coerceAtMost(0.94f),
            y = (0.48f + (index % 4) * 0.07f).coerceAtMost(0.90f),
            delayBeforeMs = 0
        )
        draft = draft.copy(targets = draft.targets + newTarget)
        selectedTargetId = newTarget.id
        settingsExpanded = true
        buildEditor()
        renderEditBubbles()
    }

    private fun removeTarget(id: String) {
        draft = draft.copy(targets = draft.targets.filterNot { it.id == id })
        selectedTargetId = draft.targets.firstOrNull()?.id
        buildEditor()
        renderEditBubbles()
    }

    private fun updateTarget(id: String, transform: (NexusTarget) -> NexusTarget) {
        draft = draft.copy(targets = draft.targets.map { if (it.id == id) transform(it).sanitized() else it })
    }

    private fun renderEditBubbles() {
        clearBubbles()
        addBubble(
            key = TRIGGER_KEY,
            label = "N",
            x = draft.triggerX,
            y = draft.triggerY,
            sizeDp = draft.triggerSizeDp,
            opacity = draft.triggerOpacityPercent,
            edit = true,
            targetIndex = null
        )
        draft.targets.forEachIndexed { index, target ->
            addBubble(
                key = target.id,
                label = if (target.actionType == NexusTarget.ACTION_SLIDE) "${index + 1}↕" else (index + 1).toString(),
                x = target.x,
                y = target.y,
                sizeDp = target.sizeDp,
                opacity = target.opacityPercent,
                edit = true,
                targetIndex = index,
                targetAction = target.actionType,
                slideDirection = target.slideDirection
            )
        }
    }

    private fun renderActiveBubbles() {
        clearBubbles()
        addBubble(
            key = TRIGGER_KEY,
            label = "N",
            x = draft.triggerX,
            y = draft.triggerY,
            sizeDp = draft.triggerSizeDp,
            opacity = draft.triggerOpacityPercent,
            edit = false,
            targetIndex = null
        )
        draft.targets.forEachIndexed { index, target ->
            addBubble(
                key = target.id,
                label = if (target.actionType == NexusTarget.ACTION_SLIDE) "${index + 1}↕" else (index + 1).toString(),
                x = target.x,
                y = target.y,
                sizeDp = target.sizeDp,
                opacity = target.opacityPercent,
                edit = false,
                targetIndex = index,
                targetAction = target.actionType,
                slideDirection = target.slideDirection
            )
        }
    }

    private fun addBubble(
        key: String,
        label: String,
        x: Float,
        y: Float,
        sizeDp: Int,
        opacity: Int,
        edit: Boolean,
        targetIndex: Int?,
        targetAction: String = NexusTarget.ACTION_TAP,
        slideDirection: String = NexusTarget.DIRECTION_UP
    ) {
        val baseSize = dp(sizeDp)
        val isTrigger = key == TRIGGER_KEY
        val isSlide = !isTrigger && targetAction == NexusTarget.ACTION_SLIDE
        val horizontalSlide = isSlide &&
            (slideDirection == NexusTarget.DIRECTION_LEFT || slideDirection == NexusTarget.DIRECTION_RIGHT)
        val markerWidth = if (horizontalSlide) maxOf(dp(68), baseSize * 2) else baseSize
        val markerHeight = if (isSlide && !horizontalSlide) maxOf(dp(68), baseSize * 2) else baseSize
        val indexLabel = ((targetIndex ?: 0) + 1).toString().padStart(2, '0')
        val slideGlyph = when (slideDirection) {
            NexusTarget.DIRECTION_DOWN -> "↓"
            NexusTarget.DIRECTION_LEFT -> "←"
            NexusTarget.DIRECTION_RIGHT -> "→"
            else -> "↑"
        }
        val bubble = TextView(context).apply {
            text = when {
                isTrigger -> "NX"
                isSlide -> if (horizontalSlide) "$slideGlyph  $indexLabel" else "$slideGlyph\n$indexLabel"
                else -> "◎\n$indexLabel"
            }
            textSize = if (isTrigger) 15f else if (isSlide) 12f else 10f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            letterSpacing = if (isTrigger) 0.08f else 0.015f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Color.WHITE)
            contentDescription = when {
                isTrigger -> "Nexus trigger"
                isSlide -> "Nexus Slide Track $indexLabel, arah $slideDirection"
                else -> "Nexus Tap Point $indexLabel"
            }
            background = when {
                isTrigger -> {
                    val halo = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(32, Color.red(accent), Color.green(accent), Color.blue(accent)))
                        setStroke(dp(1), Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    }
                    val core = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(accent, Color.rgb(55, 19, 35), Color.rgb(15, 16, 22))
                    ).apply {
                        shape = GradientDrawable.OVAL
                        setStroke(dp(2), Color.WHITE)
                    }
                    android.graphics.drawable.LayerDrawable(arrayOf(halo, core)).apply {
                        setLayerInset(1, dp(4), dp(4), dp(4), dp(4))
                    }
                }
                isSlide -> GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.rgb(45, 21, 35), Color.rgb(13, 17, 25))
                ).apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(11).toFloat()
                    setStroke(dp(if (edit) 2 else 1), accent)
                }
                else -> {
                    val outer = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.rgb(23, 23, 31))
                        setStroke(dp(if (edit) 2 else 1), accent)
                    }
                    val inner = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(22, Color.red(accent), Color.green(accent), Color.blue(accent)))
                        setStroke(dp(1), Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    }
                    android.graphics.drawable.LayerDrawable(arrayOf(outer, inner)).apply {
                        setLayerInset(1, dp(6), dp(6), dp(6), dp(6))
                    }
                }
            }
            setShadowLayer(dp(if (isTrigger) 7 else 4).toFloat(), 0f, dp(2).toFloat(),
                Color.argb(if (isTrigger) 185 else 125, Color.red(accent), Color.green(accent), Color.blue(accent)))
            alpha = opacity.coerceIn(0, 100) / 100f
            elevation = dp(if (isTrigger) 18 else 10).toFloat()
            if (isTrigger) {
                isFocusable = true
                isClickable = true
                backgroundTintList = null
            }
        }
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (!edit && key != TRIGGER_KEY) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)
        val params = WindowManager.LayoutParams(
            markerWidth, markerHeight, overlayWindowType(), flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = (x * (screen.x - markerWidth).coerceAtLeast(0)).roundToInt()
            this.y = (y * (screen.y - markerHeight).coerceAtLeast(0)).roundToInt()
            setTitle(when {
                isTrigger -> "Nexus Trigger Core"
                isSlide -> "Nexus Slide Track"
                else -> "Nexus Tap Point"
            })
        }
        if (edit) {
            var startRawX = 0f
            var startRawY = 0f
            var startX = params.x
            var startY = params.y
            var moved = false
            bubble.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startRawX = event.rawX
                        startRawY = event.rawY
                        startX = params.x
                        startY = params.y
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - startRawX
                        val dy = event.rawY - startRawY
                        if (abs(dx) + abs(dy) > dp(4)) moved = true
                        params.x = (startX + dx.roundToInt()).coerceIn(0, (screen.x - markerWidth).coerceAtLeast(0))
                        params.y = (startY + dy.roundToInt()).coerceIn(0, (screen.y - markerHeight).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(bubble, params) }
                        updateDraftPosition(key, params.x, params.y, markerWidth, markerHeight)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (event.actionMasked == MotionEvent.ACTION_UP && !moved) {
                            if (targetIndex != null) selectedTargetId = key
                            showBubbleSettings(key)
                        }
                        true
                    }
                    else -> true
                }
            }
        } else if (key == TRIGGER_KEY) {
            bubble.setOnClickListener { fireSequence() }
        }
        try {
            wm.addView(bubble, params)
            bubbleWindows[key] = bubble to params
        } catch (_: Throwable) { }
    }

    private fun showBubbleSettings(key: String) {
        if (dismissed || !editing) return
        val isTrigger = key == TRIGGER_KEY
        val selectedTarget = if (isTrigger) null else draft.targets.firstOrNull { it.id == key } ?: return
        removeBubbleSettings()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = panelDrawable()
            elevation = dp(24).toFloat()
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = if (isTrigger) "NX CORE  /  TRIGGER SETTINGS"
                else "TARGET  /  ${selectedTarget?.label?.uppercase().orEmpty()}"
            textSize = 10f
            letterSpacing = 0.055f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(accent)
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        header.addView(editorButton("✕", Color.rgb(48, 53, 66)) {
            removeBubbleSettings()
        }, LinearLayout.LayoutParams(dp(36), dp(34)))
        root.addView(header)

        val scroll = ScrollView(context).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = true
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(3), 0, dp(4))
        }
        scroll.addView(body)

        fun addSeek(pair: Pair<TextView, SeekBar>) {
            body.addView(pair.first)
            body.addView(pair.second)
        }

        if (isTrigger) {
            body.addView(section("PRIMARY TRIGGER"))
            addSeek(seekLine("Opacity Trigger", draft.triggerOpacityPercent, 100, "%") { value ->
                draft = draft.copy(triggerOpacityPercent = value)
                refreshBubbleAppearance(key)
            })
            addSeek(seekRangeLine("Ukuran Bubble", draft.triggerSizeDp, 32, 76, " dp") { value ->
                draft = draft.copy(triggerSizeDp = value)
                refreshBubbleAppearance(key)
            })
            body.addView(TextView(context).apply {
                text = "NX adalah pemicu sequence. Bubble bernomor menunjukkan titik Target yang akan dijalankan berurutan."
                textSize = 8f
                setTextColor(Color.rgb(153, 171, 190))
                setPadding(dp(2), dp(6), dp(2), dp(8))
            })
        } else {
            var target = selectedTarget!!
            body.addView(section("TARGET ACTION"))
            val actionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            actionRow.addView(editorButton("TAP",
                if (target.actionType == NexusTarget.ACTION_TAP) accent else Color.rgb(34, 43, 57),
                target.actionType == NexusTarget.ACTION_TAP) {
                updateTarget(key) { it.copy(actionType = NexusTarget.ACTION_TAP) }
                renderEditBubbles()
                showBubbleSettings(key)
            }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) })
            actionRow.addView(editorButton("SLIDE",
                if (target.actionType == NexusTarget.ACTION_SLIDE) accent else Color.rgb(34, 43, 57),
                target.actionType == NexusTarget.ACTION_SLIDE) {
                updateTarget(key) { it.copy(actionType = NexusTarget.ACTION_SLIDE) }
                renderEditBubbles()
                showBubbleSettings(key)
            }, LinearLayout.LayoutParams(0, dp(36), 1f))
            body.addView(actionRow)

            target = draft.targets.first { it.id == key }
            if (target.actionType == NexusTarget.ACTION_SLIDE) {
                body.addView(section("SLIDE VECTOR"))
                val directionRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                listOf(
                    NexusTarget.DIRECTION_UP to "↑ UP",
                    NexusTarget.DIRECTION_DOWN to "↓ DOWN",
                    NexusTarget.DIRECTION_LEFT to "← LEFT",
                    NexusTarget.DIRECTION_RIGHT to "→ RIGHT"
                ).forEach { (direction, title) ->
                    val active = target.slideDirection == direction
                    directionRow.addView(editorButton(title,
                        if (active) accent else Color.rgb(34, 43, 57), active) {
                        updateTarget(key) { it.copy(slideDirection = direction) }
                        renderEditBubbles()
                        showBubbleSettings(key)
                    }, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                        rightMargin = dp(3)
                    })
                }
                body.addView(directionRow)
            }

            target = draft.targets.first { it.id == key }
            addSeek(seekLine("Opacity Bubble", target.opacityPercent, 100, "%") { value ->
                updateTarget(key) { it.copy(opacityPercent = value) }
                refreshBubbleAppearance(key)
            })
            addSeek(seekRangeLine("Ukuran Bubble", target.sizeDp, 32, 72, " dp") { value ->
                updateTarget(key) { it.copy(sizeDp = value) }
                refreshBubbleAppearance(key)
            })
            addSeek(seekLine("Delay Sebelum Aksi", target.delayBeforeMs, NexusLimits.MAX_DELAY_MS, " ms") { value ->
                updateTarget(key) { it.copy(delayBeforeMs = value) }
            })
            target = draft.targets.first { it.id == key }
            if (target.actionType == NexusTarget.ACTION_SLIDE) {
                body.addView(section("SLIDE TRACK"))
                addSeek(seekRangeLine("Jarak Slide", target.slideDistanceDp, 10, 1200, " dp") { value ->
                    updateTarget(key) { it.copy(slideDistanceDp = value) }
                })
                addSeek(seekRangeLine("Durasi Slide", target.slideDurationMs, 60, 2000, " ms") { value ->
                    updateTarget(key) { it.copy(slideDurationMs = value) }
                })
            } else {
                body.addView(TextView(context).apply {
                    text = "Tap target menghasilkan satu sentuhan singkat. Jarak dan durasi hanya tersedia untuk Slide."
                    textSize = 8f
                    setTextColor(Color.rgb(153, 171, 190))
                    setPadding(dp(2), dp(5), dp(2), dp(4))
                })
            }
        }

        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(editorButton("DONE  ·  BACK TO BUBBLES", accent, true) {
            removeBubbleSettings()
        }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) })

        val popupWidth = minOf(dp(320), screen.x - dp(24)).coerceAtLeast(dp(260))
        val popupHeight = minOf(dp(430), screen.y - dp(32)).coerceAtLeast(dp(250))
        val params = WindowManager.LayoutParams(
            popupWidth, popupHeight, overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            setTitle(if (isTrigger) "Nexus Trigger Settings" else "Nexus Target Settings")
        }
        try {
            wm.addView(root, params)
            bubbleSettingsView = root
            bubbleSettingsParams = params
        } catch (error: Throwable) {
            Toast.makeText(context, "Bubble settings gagal dibuka: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun seekRangeLine(
        title: String,
        value: Int,
        minimum: Int,
        maximum: Int,
        suffix: String,
        onChanged: (Int) -> Unit
    ): Pair<TextView, SeekBar> {
        val cleanValue = value.coerceIn(minimum, maximum)
        val label = TextView(context).apply {
            text = "$title · $cleanValue$suffix"
            textSize = 9f
            setTextColor(Color.rgb(211, 225, 238))
            setPadding(dp(1), dp(6), dp(1), 0)
        }
        val seek = SeekBar(context).apply {
            max = maximum - minimum
            progress = cleanValue - minimum
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val actual = (progress + minimum).coerceIn(minimum, maximum)
                label.text = "$title · $actual$suffix"
                if (fromUser) onChanged(actual)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        return label to seek
    }

    private fun refreshBubbleAppearance(key: String) {
        val (bubble, params) = bubbleWindows[key] ?: return
        val isTrigger = key == TRIGGER_KEY
        val target = if (isTrigger) null else draft.targets.firstOrNull { it.id == key } ?: return
        val sizeDp = if (isTrigger) draft.triggerSizeDp else target!!.sizeDp
        val opacity = if (isTrigger) draft.triggerOpacityPercent else target!!.opacityPercent
        val isSlide = !isTrigger && target!!.actionType == NexusTarget.ACTION_SLIDE
        val horizontalSlide = isSlide &&
            (target!!.slideDirection == NexusTarget.DIRECTION_LEFT || target!!.slideDirection == NexusTarget.DIRECTION_RIGHT)
        val baseSize = dp(sizeDp)
        params.width = if (horizontalSlide) maxOf(dp(68), baseSize * 2) else baseSize
        params.height = if (isSlide && !horizontalSlide) maxOf(dp(68), baseSize * 2) else baseSize
        bubble.alpha = opacity.coerceIn(0, 100) / 100f
        runCatching { wm.updateViewLayout(bubble, params) }
    }

    private fun removeBubbleSettings() {
        bubbleSettingsView?.let { view -> runCatching { wm.removeView(view) } }
        bubbleSettingsView = null
        bubbleSettingsParams = null
    }

    private fun updateDraftPosition(key: String, x: Int, y: Int, width: Int, height: Int) {
        val nx = (x.toFloat() / (screen.x - width).coerceAtLeast(1)).coerceIn(0f, 1f)
        val ny = (y.toFloat() / (screen.y - height).coerceAtLeast(1)).coerceIn(0f, 1f)
        if (key == TRIGGER_KEY) {
            draft = draft.copy(triggerX = nx, triggerY = ny)
        } else {
            updateTarget(key) { it.copy(x = nx, y = ny) }
        }
    }

    private fun fireSequence() {
        if (editing || dismissed || !sequenceBusy.compareAndSet(false, true)) return
        onSequenceRequested(draft) { error ->
            main.post {
                sequenceBusy.set(false)
                if (error != null && !dismissed) {
                    Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun closeEditor(saved: Boolean) {
        if (closeCallbackSent) return
        closeCallbackSent = true
        dismiss()
        onEditorClosed(saved)
    }

    private fun removeEditor() {
        removeBubbleSettings()
        editorView?.let { view -> runCatching { wm.removeView(view) } }
        editorView = null
        editorParams = null
        targetRows = null
    }

    private fun clearBubbles() {
        bubbleWindows.values.forEach { (view, _) -> runCatching { wm.removeView(view) } }
        bubbleWindows.clear()
    }

    private fun panelDrawable() = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.rgb(22, 18, 26), Color.rgb(8, 11, 17))
    ).apply {
        cornerRadius = dp(17).toFloat()
        setStroke(dp(1), Color.argb(175, Color.red(accent), Color.green(accent), Color.blue(accent)))
    }

    private fun inputDrawable() = rounded(Color.rgb(17, 20, 28),
        Color.argb(145, Color.red(accent), Color.green(accent), Color.blue(accent)), dp(8))

    private fun rounded(fill: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        cornerRadius = radius.toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun section(value: String) = TextView(context).apply {
        text = value
        textSize = 8f
        letterSpacing = 0.15f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        setTextColor(accent)
        setPadding(dp(8), dp(7), dp(8), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setColor(Color.argb(18, Color.red(accent), Color.green(accent), Color.blue(accent)))
            setStroke(dp(1), Color.argb(42, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
    }

    private fun editorButton(
        title: String,
        fill: Int,
        darkText: Boolean = false,
        action: () -> Unit
    ) = TextView(context).apply {
        text = title
        textSize = 9f
        letterSpacing = 0.065f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        setTextColor(if (darkText) Color.rgb(7, 12, 18) else Color.WHITE)
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(fill, Color.rgb(
                (Color.red(fill) * .58f).toInt(),
                (Color.green(fill) * .58f).toInt(),
                (Color.blue(fill) * .58f).toInt()
            ))
        ).apply {
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), if (darkText) Color.argb(180, 238, 243, 250)
                else Color.argb(165, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    @Suppress("DEPRECATION")
    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    companion object {
        private const val TRIGGER_KEY = "__nexus_trigger__"
    }
}
