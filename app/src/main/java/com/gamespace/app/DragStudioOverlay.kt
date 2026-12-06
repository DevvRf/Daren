package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/** Compact editor for selecting a mapping and positioning its Trigger and Target markers. */
class DragStudioOverlay(
    private val context: Context,
    initialConfig: DragMappingConfig,
    private val onConfigChanged: (DragMappingConfig) -> Unit,
    private val onSelectionChanged: (String, DragEditPoint) -> Unit,
    private val onSave: (DragMappingConfig) -> Unit,
    private val onCancel: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private var config = initialConfig.sanitized()
    private var selectedMappingId = config.mappings.firstOrNull()?.id
    private var selectedPoint = DragEditPoint.TRIGGER
    private var root: LinearLayout? = null
    private var attached = false

    fun show(): Boolean {
        if (attached) return true
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            background = panelBackground()
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(12))
        }
        scroll.addView(panel)
        render(panel)
        val params = WindowManager.LayoutParams(
            dp(340),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(10)
        }
        return try {
            windowManager.addView(scroll, params)
            root = panel
            attached = true
            true
        } catch (_: Exception) {
            root = null
            attached = false
            false
        }
    }

    fun updateConfig(value: DragMappingConfig) {
        config = value.sanitized()
        if (selectedMappingId == null || config.mappings.none { it.id == selectedMappingId }) {
            selectedMappingId = config.mappings.firstOrNull()?.id
        }
    }

    fun dismiss() {
        val view = root?.parent as? View ?: return
        try { if (attached) windowManager.removeViewImmediate(view) } catch (_: Exception) { }
        root = null
        attached = false
    }

    private fun render(panel: LinearLayout) {
        panel.removeAllViews()
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("DRAG STUDIO", 14, Color.rgb(112, 222, 255), true),
            LinearLayout.LayoutParams(0, dp(32), 1f))
        header.addView(label("MAPPING EDITOR", 8, Color.LTGRAY, true))
        panel.addView(header)
        panel.addView(label("Atur titik masuk sentuhan dan titik target di atas layar game.", 9, Color.rgb(190, 207, 220)))

        val mapRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        config.mappings.forEach { mapping ->
            mapRow.addView(action(
                mapping.name,
                selectedMappingId == mapping.id,
                dp(6)
            ) {
                selectedMappingId = mapping.id
                onSelectionChanged(mapping.id, selectedPoint)
                render(panel)
            }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(4) })
        }
        mapRow.addView(action("+", false, dp(6), enabled = config.mappings.size < DragMappingConfig.MAX_MAPPINGS) { addMapping(panel) },
            LinearLayout.LayoutParams(dp(36), dp(34)))
        panel.addView(mapRow)

        val pointRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(7))
        }
        pointRow.addView(action("EDIT TRIGGER", selectedPoint == DragEditPoint.TRIGGER, dp(7)) {
            selectedPoint = DragEditPoint.TRIGGER
            selectedMappingId?.let { onSelectionChanged(it, selectedPoint) }
            render(panel)
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        pointRow.addView(action("EDIT TARGET", selectedPoint == DragEditPoint.TARGET, dp(7)) {
            selectedPoint = DragEditPoint.TARGET
            selectedMappingId?.let { onSelectionChanged(it, selectedPoint) }
            render(panel)
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        panel.addView(pointRow)

        val selected = selectedMapping() ?: return
        val enableRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        enableRow.addView(label("${selected.name} · ${if (selected.enabled) "ACTIVE" else "DISABLED"}", 10, Color.WHITE, true),
            LinearLayout.LayoutParams(0, dp(30), 1f))
        enableRow.addView(action(if (selected.enabled) "DISABLE" else "ENABLE", selected.enabled, dp(6)) {
            changeSelected(panel, rerender = true) { it.copy(enabled = !it.enabled) }
        }, LinearLayout.LayoutParams(dp(84), dp(30)))
        panel.addView(enableRow)

        addSlider(panel, "TRIGGER RADIUS", 24, 96, selected.radiusDp, " dp") { value ->
            changeSelected(panel) { it.copy(radiusDp = value) }
        }
        addSlider(panel, "MOVEMENT SENSITIVITY", 50, 200, selected.sensitivityPercent, "%") { value ->
            changeSelected(panel) { it.copy(sensitivityPercent = value) }
        }

        panel.addView(label(
            if (selectedPoint == DragEditPoint.TRIGGER)
                "DRAG lingkaran biru IN untuk memindahkan Trigger."
            else "DRAG crosshair kuning OUT untuk memindahkan Target.",
            9, Color.rgb(178, 199, 214)
        ))
        panel.addView(label("Saat aktif: tahan Trigger, gerakkan jari, lalu lepas. Satu mapping aktif pada satu waktu.",
            8, Color.rgb(145, 170, 190)))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(9), 0, 0)
        }
        actions.addView(action("REMOVE", false, dp(7), enabled = config.mappings.size > 1) {
            removeSelected(panel)
        }, LinearLayout.LayoutParams(dp(82), dp(38)).apply { marginEnd = dp(5) })
        actions.addView(action("CANCEL", false, dp(7)) { onCancel() },
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        actions.addView(action("SAVE & EXIT", true, dp(7)) { onSave(config) },
            LinearLayout.LayoutParams(0, dp(38), 1.2f))
        panel.addView(actions)
    }

    private fun addMapping(panel: LinearLayout) {
        if (config.mappings.size >= DragMappingConfig.MAX_MAPPINGS) return
        val mapping = DragMappingStore.nextMapping(config)
        config = config.copy(mappings = config.mappings + mapping).sanitized()
        selectedMappingId = mapping.id
        onConfigChanged(config)
        onSelectionChanged(mapping.id, selectedPoint)
        render(panel)
    }

    private fun removeSelected(panel: LinearLayout) {
        if (config.mappings.size <= 1) return
        val id = selectedMappingId ?: return
        config = config.copy(mappings = config.mappings.filterNot { it.id == id }).sanitized()
        selectedMappingId = config.mappings.firstOrNull()?.id
        onConfigChanged(config)
        selectedMappingId?.let { onSelectionChanged(it, selectedPoint) }
        render(panel)
    }

    private fun changeSelected(
        panel: LinearLayout,
        rerender: Boolean = false,
        transform: (DragMapping) -> DragMapping
    ) {
        val id = selectedMappingId ?: return
        config = DragMappingStore.updateMapping(config, id, transform)
        onConfigChanged(config)
        if (rerender) render(panel)
    }

    private fun selectedMapping(): DragMapping? = config.mappings.firstOrNull { it.id == selectedMappingId }

    private fun addSlider(
        parent: LinearLayout,
        title: String,
        minimum: Int,
        maximum: Int,
        initial: Int,
        suffix: String,
        onChanged: (Int) -> Unit
    ) {
        val titleView = label("$title · $initial$suffix", 9, Color.WHITE, true)
        parent.addView(titleView)
        val seek = SeekBar(context).apply {
            max = maximum - minimum
            progress = (initial - minimum).coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(87, 202, 244))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(52, 75, 92))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val value = minimum + progress
                        titleView.text = "$title · $value$suffix"
                        onChanged(value)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        parent.addView(seek, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(31)))
    }

    private fun action(
        text: String,
        selected: Boolean,
        radius: Int,
        enabled: Boolean = true,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        this.text = text
        textSize = 9f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(if (!enabled) Color.GRAY else if (selected) Color.rgb(5, 25, 37) else Color.WHITE)
        background = GradientDrawable().apply {
            setColor(if (!enabled) Color.rgb(33, 43, 52) else if (selected) Color.rgb(112, 220, 249) else Color.rgb(31, 55, 73))
            cornerRadius = radius.toFloat()
            if (selected && enabled) setStroke(dp(1), Color.WHITE)
        }
        isEnabled = enabled
        isClickable = enabled
        setOnClickListener { if (enabled) onClick() }
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean = false): TextView = TextView(context).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(3), dp(4), dp(3), dp(4))
    }

    private fun panelBackground() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.rgb(8, 20, 32), Color.rgb(17, 43, 61), Color.rgb(7, 18, 29))
    ).apply {
        cornerRadius = dp(16).toFloat()
        setStroke(dp(1), Color.rgb(50, 172, 212))
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt().coerceAtLeast(1)
}
