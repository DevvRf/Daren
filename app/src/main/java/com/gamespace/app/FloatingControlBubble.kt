package com.gamespace.app

import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Game Suite Floating HUD.
 *
 * - Default: handle kecil di tepi layar (ketuk / usap ke dalam untuk membuka, bisa digeser, posisi disimpan).
 * - Terbuka: bar monitoring di atas, panel kiri (brightness + toggle), panel kanan (volume + tools).
 * - Semua angka berasal dari [HudMonitor] (data nyata) atau "N/A" kalau tidak tersedia.
 *
 * Konstruktor dan fungsi publik (show, hide, refreshAll, onBatteryTempUpdate) sama seperti versi lama
 * supaya OverlayService tidak perlu diubah.
 */
class FloatingControlBubble(
    private val context: Context,
    private val isCrosshairOn: () -> Boolean,
    private val isStatsOn: () -> Boolean,
    private val onToggleCrosshair: () -> Unit,
    private val onToggleStats: () -> Unit,
    private val networkMonitor: NetworkMonitor,
    private val statsReaderProvider: () -> StatsOverlayView,
    private val gameTimer: GameTimerManager,
    private val stopwatch: StopwatchManager,
    private val notesStore: NotesStore
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val kit = HudKit(context)
    private val prefs = context.getSharedPreferences("hud_prefs", Context.MODE_PRIVATE)
    private val monitor = HudMonitor(context) { applyStats(it) }
    private val density = context.resources.displayMetrics.density

    private var shown = false
    private var expanded = false

    private var handleView: View? = null
    private var topView: View? = null
    private var leftView: View? = null
    private var rightView: View? = null
    private var notesView: View? = null

    // widget bar atas
    private lateinit var tvFps: TextView
    private lateinit var tvTemp: TextView
    private lateinit var tvCpu: TextView
    private lateinit var tvRam: TextView
    private lateinit var tvHz: TextView
    private lateinit var tvNet: TextView

    // panel kiri
    private lateinit var tvBrightVal: TextView
    private lateinit var brightSeek: SeekBar
    private lateinit var rowAutoBright: ToggleRow
    private lateinit var rowCross: ToggleRow
    private lateinit var rowStats: ToggleRow
    private lateinit var rowDnd: ToggleRow
    private lateinit var rowAwake: ToggleRow
    private lateinit var rowRotate: ToggleRow

    // panel kanan
    private lateinit var tvVolVal: TextView
    private lateinit var volSeek: SeekBar
    private lateinit var btnStopwatch: ToolButton
    private lateinit var btnGameTimer: ToolButton

    private val configCallback = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            handler.post {
                if (!shown) return@post
                if (expanded) rebuildExpanded() else buildHandle()
            }
        }
        override fun onLowMemory() {}
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!expanded) return
            updateLive()
            handler.postDelayed(this, 1000)
        }
    }

    // ============================================================ siklus hidup

    fun show() {
        if (shown) return
        shown = true
        context.registerComponentCallbacks(configCallback)
        buildHandle()
    }

    fun hide() {
        shown = false
        expanded = false
        monitor.stop()
        handler.removeCallbacksAndMessages(null)
        removeWindow(notesView); notesView = null
        removeWindow(topView); topView = null
        removeWindow(leftView); leftView = null
        removeWindow(rightView); rightView = null
        removeWindow(handleView); handleView = null
        try { context.unregisterComponentCallbacks(configCallback) } catch (e: Exception) { /* sudah dilepas */ }
    }

    /** Dipertahankan agar kompatibel; HUD membaca suhu baterai sendiri lewat HudMonitor. */
    fun onBatteryTempUpdate(tenthsOfDegreeC: Int) {}

    fun refreshAll() {
        if (!expanded) return
        rowCross.toggle.checked = isCrosshairOn()
        rowStats.toggle.checked = isStatsOn()
        rowDnd.toggle.checked = DndController.isDndOn(context)
        rowAutoBright.toggle.checked = AutoBrightnessController.isAutoOn(context)
        rowAwake.toggle.checked = KeepAwakeController.isHeld()
        rowRotate.toggle.checked = RotationController.isAutoRotateOn(context)
    }

    // ============================================================ expand / collapse

    private fun expand() {
        if (expanded || !shown) return
        expanded = true
        removeWindow(handleView); handleView = null
        buildExpanded(animate = true)
        monitor.start()
        handler.post(ticker)
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        monitor.stop()
        handler.removeCallbacks(ticker)
        removeWindow(notesView); notesView = null
        fadeOutAndRemove(topView); topView = null
        fadeOutAndRemove(leftView); leftView = null
        fadeOutAndRemove(rightView); rightView = null
        buildHandle()
    }

    private fun rebuildExpanded() {
        removeWindow(notesView); notesView = null
        removeWindow(topView); topView = null
        removeWindow(leftView); leftView = null
        removeWindow(rightView); rightView = null
        buildExpanded(animate = false)
    }

    // ============================================================ handle

    private fun side(): Int = prefs.getInt("side", 1) // 0 = kiri, 1 = kanan

    private fun buildHandle() {
        removeWindow(handleView)
        val s = side()
        val w = kit.dp(30f)
        val h = kit.dp(64f)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = kit.frame(8f)
            alpha = 0.88f
        }
        root.addView(kit.text(11f, HudTheme.ACCENT, true).apply {
            text = "GS"
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        })
        root.addView(kit.icon(if (s == 0) HudIcon.DCHEV_RIGHT else HudIcon.DCHEV_LEFT, 14f))

        val (sw, sh) = screenPx()
        val y = (prefs.getFloat("handle_y_dp", 160f) * density).toInt().coerceIn(0, max(0, sh - h))
        val lp = overlayParams(w, h, Gravity.TOP or Gravity.START, if (s == 0) 0 else sw - w, y)
        attachHandleTouch(root, lp, w, h)
        addWindow(root, lp)
        handleView = root
    }

    private fun attachHandleTouch(v: View, lp: WindowManager.LayoutParams, w: Int, h: Int) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var downTime = 0L
        var moved = false
        val slop = kit.dp(8f)
        val swipeMin = kit.dp(36f)

        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x; startY = lp.y
                    touchX = e.rawX; touchY = e.rawY
                    downTime = e.eventTime
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX
                    val dy = e.rawY - touchY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        try { windowManager.updateViewLayout(v, lp) } catch (ex: Exception) { /* view sudah dilepas */ }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = e.rawX - touchX
                    val dy = e.rawY - touchY
                    val inward = if (side() == 0) dx else -dx
                    val quick = e.eventTime - downTime < 300
                    when {
                        !moved -> expand()
                        quick && inward > swipeMin && abs(dx) > abs(dy) -> { snapHandle(lp, w, h); expand() }
                        else -> snapHandle(lp, w, h)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> { snapHandle(lp, w, h); true }
                else -> false
            }
        }
    }

    private fun snapHandle(lp: WindowManager.LayoutParams, w: Int, h: Int) {
        val (sw, sh) = screenPx()
        val s = if (lp.x + w / 2 < sw / 2) 0 else 1
        val y = lp.y.coerceIn(0, max(0, sh - h))
        prefs.edit().putInt("side", s).putFloat("handle_y_dp", y / density).apply()
        if (!expanded) buildHandle()
    }

    // ============================================================ HUD terbuka

    private fun buildExpanded(animate: Boolean) {
        val (sw, sh) = screenPx()
        val wDp = sw / density
        val topY = if (isLandscape()) kit.dp(4f) else statusBarPx() + kit.dp(4f)

        // --- bar atas
        val barWidth = kit.dp(min(wDp - 16f, 540f))
        val top = buildTopBar()
        top.measure(View.MeasureSpec.makeMeasureSpec(barWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val barH = top.measuredHeight
        addWindow(top, overlayParams(barWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, topY))
        topView = top

        // --- panel kiri & kanan
        val panelW = kit.dp(min(210f, (wDp - 24f) / 2f))
        val panelY = topY + barH + kit.dp(8f)
        val availH = sh - panelY - kit.dp(8f)
        val left = addPanel(buildLeftPanel(), panelW, availH, Gravity.TOP or Gravity.START, kit.dp(8f), panelY)
        val right = addPanel(buildRightPanel(), panelW, availH, Gravity.TOP or Gravity.END, kit.dp(8f), panelY)
        leftView = left
        rightView = right

        refreshAll()
        updateLive()

        if (animate) {
            slideIn(top, 0f)
            slideIn(left, -kit.dp(24f).toFloat())
            slideIn(right, kit.dp(24f).toFloat())
        }
    }

    private fun addPanel(content: View, widthPx: Int, availH: Int, gravity: Int, x: Int, y: Int): View {
        content.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val height = if (content.measuredHeight > availH) availH else WindowManager.LayoutParams.WRAP_CONTENT
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            background = kit.frame()
            addView(content)
        }
        addWindow(scroll, overlayParams(widthPx, height, gravity, x, y))
        return scroll
    }

    private fun buildTopBar(): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = kit.frame(8f)
            setPadding(kit.dp(12f), kit.dp(8f), kit.dp(12f), kit.dp(8f))
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(kit.text(15f, HudTheme.ACCENT, true).apply {
            text = "GS"
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = kit.dp(6f)
        })

        fun item(icon: HudIcon): TextView {
            val group = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            group.addView(kit.icon(icon, 14f).also { (it.layoutParams as LinearLayout.LayoutParams).rightMargin = kit.dp(3f) })
            val t = kit.text(11f, HudTheme.TEXT_DIM, true).apply { text = "--" }
            group.addView(t)
            row.addView(group, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            return t
        }
        tvFps = item(HudIcon.FPS)
        tvTemp = item(HudIcon.THERMO)
        tvCpu = item(HudIcon.CPU)
        tvRam = item(HudIcon.RAM)
        tvHz = item(HudIcon.SCREEN)

        val close = kit.icon(HudIcon.CHEV_DOWN, 20f, HudTheme.TEXT).apply {
            setPadding(kit.dp(2f), kit.dp(2f), kit.dp(2f), kit.dp(2f))
            setOnClickListener { collapse() }
        }
        row.addView(close)
        col.addView(row)

        tvNet = kit.text(9f, HudTheme.TEXT_DIM).apply { text = "Ping internet: --" }
        col.addView(tvNet, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = kit.dp(4f)
        })
        return col
    }

    private fun buildLeftPanel(): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(kit.dp(12f), kit.dp(12f), kit.dp(12f), kit.dp(6f))
        }

        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(kit.icon(HudIcon.SUN, 16f).also { (it.layoutParams as LinearLayout.LayoutParams).rightMargin = kit.dp(8f) })
        head.addView(kit.text(12f).apply { text = "Kecerahan" }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        tvBrightVal = kit.text(12f, HudTheme.TEXT, true)
        head.addView(tvBrightVal)
        col.addView(head)

        val bright = BrightnessController.getCurrent(context) ?: 128
        brightSeek = kit.slider(255, bright) { p ->
            if (!BrightnessController.setCurrent(context, p)) toast("Izinkan WRITE_SETTINGS dulu")
            tvBrightVal.text = "${p * 100 / 255}%"
        }
        tvBrightVal.text = "${bright * 100 / 255}%"
        col.addView(brightSeek, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        rowAutoBright = kit.toggleRow(null, "Auto Brightness", {
            if (!AutoBrightnessController.setAutoOn(context, !AutoBrightnessController.isAutoOn(context))) {
                toast("Izinkan WRITE_SETTINGS dulu")
            }
            refreshAll()
        })
        col.addView(rowAutoBright.root)
        col.addView(kit.divider())

        rowCross = kit.toggleRow(HudIcon.CROSSHAIR, "Crosshair", { onToggleCrosshair(); refreshAll() }, { openCrosshairEditor() })
        rowStats = kit.toggleRow(HudIcon.BARS, "Stats", { onToggleStats(); refreshAll() })
        rowDnd = kit.toggleRow(HudIcon.DND, "DND", {
            if (!DndController.isGranted(context)) {
                toast("Izinkan Notification Policy Access dulu")
            } else {
                DndController.setDndOn(context, !DndController.isDndOn(context))
            }
            refreshAll()
        })
        rowAwake = kit.toggleRow(HudIcon.AWAKE, "Keep Awake", {
            KeepAwakeController.setKeepAwake(context, !KeepAwakeController.isHeld())
            refreshAll()
        })
        rowRotate = kit.toggleRow(HudIcon.ROTATE, "Rotasi Layar", {
            if (!RotationController.setAutoRotate(context, !RotationController.isAutoRotateOn(context))) {
                toast("Izinkan WRITE_SETTINGS dulu")
            }
            refreshAll()
        })
        col.addView(rowCross.root)
        col.addView(rowStats.root)
        col.addView(rowDnd.root)
        col.addView(rowAwake.root)
        col.addView(rowRotate.root)
        col.addView(collapseChevron())
        return col
    }

    private fun buildRightPanel(): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(kit.dp(12f), kit.dp(12f), kit.dp(12f), kit.dp(6f))
        }

        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(kit.icon(HudIcon.SPEAKER, 16f).also { (it.layoutParams as LinearLayout.LayoutParams).rightMargin = kit.dp(8f) })
        head.addView(kit.text(12f).apply { text = "Volume" }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        tvVolVal = kit.text(12f, HudTheme.TEXT, true)
        head.addView(tvVolVal)
        col.addView(head)

        val volMax = max(1, VolumeController.getMax(context, VolumeController.Stream.MEDIA))
        val volCur = VolumeController.getCurrent(context, VolumeController.Stream.MEDIA)
        volSeek = kit.slider(volMax, volCur) { p ->
            VolumeController.setVolume(context, VolumeController.Stream.MEDIA, p)
            tvVolVal.text = "${p * 100 / volMax}%"
        }
        tvVolVal.text = "${volCur * 100 / volMax}%"
        col.addView(volSeek, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        col.addView(kit.divider())

        val shot = kit.toolButton(HudIcon.CAMERA, "Screenshot", { collapse(); launch(ScreenshotActivity::class.java) })
        val rec = kit.toolButton(HudIcon.RECORD, "Record", { toast("Perekam layar belum tersedia di versi ini") }, dim = true)
        rec.value.text = "Segera"
        rec.value.setTextColor(HudTheme.TEXT_DIM)
        rec.value.visibility = View.VISIBLE
        val voice = kit.toolButton(HudIcon.MIC, "Voice Changer", { collapse(); launch(VoiceChangerActivity::class.java) })
        btnStopwatch = kit.toolButton(HudIcon.STOPWATCH, "Stopwatch", {
            if (stopwatch.isRunning()) stopwatch.pause() else stopwatch.start()
            updateLive()
        }, { stopwatch.reset(); updateLive() })
        btnStopwatch.value.visibility = View.VISIBLE
        btnGameTimer = kit.toolButton(HudIcon.GAMEPAD, "Game Timer", {
            toast("Waktu bermain sesi ini. Tahan untuk reset.")
        }, { gameTimer.resetSession(); updateLive() })
        btnGameTimer.value.visibility = View.VISIBLE
        val note = kit.toolButton(HudIcon.NOTE, "Catatan", { openNotes() })

        col.addView(toolRow(shot, rec))
        col.addView(toolRow(voice, btnStopwatch))
        col.addView(toolRow(btnGameTimer, note))
        col.addView(collapseChevron())
        return col
    }

    private fun toolRow(a: ToolButton, b: ToolButton): LinearLayout {
        val m = kit.dp(3f)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(a.root, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(m, m, m, m) })
            addView(b.root, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(m, m, m, m) })
        }
    }

    private fun collapseChevron(): View = kit.icon(HudIcon.CHEV_UP, 20f, HudTheme.TEXT).apply {
        layoutParams = LinearLayout.LayoutParams(kit.dp(28f), kit.dp(22f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = kit.dp(4f)
        }
        setPadding(kit.dp(2f), kit.dp(2f), kit.dp(2f), kit.dp(2f))
        setOnClickListener { collapse() }
    }

    // ============================================================ data

    private fun applyStats(s: HudStats) {
        if (!expanded) return
        setVal(tvFps, s.fps?.let { "FPS $it" } ?: "FPS N/A", s.fps != null)
        val tempText = s.tempC?.let { (if (s.tempIsCpu) "" else "BAT ") + "${Math.round(it)}°C" } ?: "N/A"
        setVal(tvTemp, tempText, s.tempC != null)
        if (s.thermalStatus != null && s.thermalStatus >= 2) tvTemp.setTextColor(HudTheme.ACCENT)
        setVal(tvCpu, s.cpuPercent?.let { "${Math.round(it)}%" } ?: "N/A", s.cpuPercent != null)
        setVal(tvRam, "${gb(s.ramUsedMb)}/${gb(s.ramTotalMb)}GB", s.ramTotalMb > 0)
        setVal(tvHz, "${Math.round(s.refreshHz)}Hz", s.refreshHz > 0f)
    }

    private fun gb(mb: Long): String = (Math.round(mb / 1024f * 10f) / 10f).toString()

    private fun setVal(tv: TextView, text: String, ok: Boolean) {
        tv.text = text
        tv.setTextColor(if (ok) HudTheme.TEXT else HudTheme.TEXT_DIM)
    }

    private fun updateLive() {
        if (!expanded) return
        btnStopwatch.value.text = stopwatch.formatted()
        btnGameTimer.value.text = gameTimer.formatted()

        val n = networkMonitor.latest()
        tvNet.text = "Ping internet ~${n.pingMs ?: "?"}ms  Jitter ~${n.jitterMs ?: "?"}ms  Loss ${n.packetLossPercent}%"
        tvNet.setTextColor(when (n.quality) {
            PingMonitor.PingQuality.GOOD -> Color.parseColor("#5CF25C")
            PingMonitor.PingQuality.OK -> Color.parseColor("#F2C85C")
            PingMonitor.PingQuality.BAD -> HudTheme.ACCENT
            PingMonitor.PingQuality.UNKNOWN -> HudTheme.TEXT_DIM
        })

        if (!brightSeek.isPressed) {
            BrightnessController.getCurrent(context)?.let {
                brightSeek.progress = it
                tvBrightVal.text = "${it * 100 / 255}%"
            }
        }
        if (!volSeek.isPressed) {
            val vm = max(1, volSeek.max)
            val v = VolumeController.getCurrent(context, VolumeController.Stream.MEDIA)
            volSeek.progress = v
            tvVolVal.text = "${v * 100 / vm}%"
        }
        refreshAll()
    }

    // ============================================================ catatan

    private fun openNotes() {
        val gameId = GameSessionManager.currentProfileId
        if (gameId == null) { toast("Tidak ada game aktif"); return }
        if (notesView != null) return

        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = kit.frame()
            setPadding(kit.dp(14f), kit.dp(12f), kit.dp(14f), kit.dp(12f))
        }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(kit.icon(HudIcon.NOTE, 16f).also { (it.layoutParams as LinearLayout.LayoutParams).rightMargin = kit.dp(8f) })
        head.addView(kit.text(12f, HudTheme.TEXT, true).apply { text = "Catatan" }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(kit.icon(HudIcon.CHEV_DOWN, 20f, HudTheme.TEXT).apply {
            setPadding(kit.dp(2f), kit.dp(2f), kit.dp(2f), kit.dp(2f))
            setOnClickListener { closeNotes() }
        })
        box.addView(head)

        val et = EditText(context).apply {
            setTextColor(HudTheme.TEXT)
            setHintTextColor(HudTheme.TEXT_DIM)
            hint = "Catatan untuk game ini..."
            textSize = 12f
            minLines = 4
            gravity = Gravity.TOP
            background = GradientDrawable().apply {
                cornerRadius = kit.dp(8f).toFloat()
                setColor(HudTheme.TILE)
                setStroke(maxOf(1, kit.dp(1f)), HudTheme.ACCENT_DIM)
            }
            setPadding(kit.dp(8f), kit.dp(8f), kit.dp(8f), kit.dp(8f))
            setText(notesStore.getNote(gameId))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { notesStore.saveNote(gameId, s?.toString() ?: "") }
            })
        }
        box.addView(et, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = kit.dp(8f)
        })

        // Berbeda dengan panel lain: window ini HARUS bisa fokus agar keyboard muncul.
        val lp = WindowManager.LayoutParams(
            kit.dp(270f),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = kit.dp(70f)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        addWindow(box, lp)
        notesView = box
        et.requestFocus()
    }

    private fun closeNotes() {
        removeWindow(notesView)
        notesView = null
    }

    private fun openCrosshairEditor() {
        val gameId = GameSessionManager.currentProfileId
        if (gameId == null) { toast("Tidak ada game aktif"); return }
        val profile = GameProfileStore(context).loadAll().firstOrNull { it.id == gameId }
        collapse()
        context.startActivity(Intent(context, CrosshairEditorActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(CrosshairEditorActivity.EXTRA_GAME_ID, gameId)
            putExtra(CrosshairEditorActivity.EXTRA_STYLE_JSON_IN, (profile?.crosshairStyle ?: CrosshairStyle()).toJson().toString())
        })
    }

    // ============================================================ util window

    private fun overlayParams(w: Int, h: Int, gravity: Int, x: Int, y: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        this.gravity = gravity
        this.x = x
        this.y = y
    }

    private fun addWindow(v: View, lp: WindowManager.LayoutParams) {
        try { windowManager.addView(v, lp) } catch (e: Exception) { /* izin overlay dicabut / window sudah ada */ }
    }

    private fun removeWindow(v: View?) {
        if (v == null) return
        try { windowManager.removeView(v) } catch (e: Exception) { /* sudah dilepas */ }
    }

    private fun fadeOutAndRemove(v: View?) {
        if (v == null) return
        v.animate().alpha(0f).setDuration(120).withEndAction { removeWindow(v) }.start()
    }

    private fun slideIn(v: View, fromX: Float) {
        v.alpha = 0f
        v.translationX = fromX
        v.animate().alpha(1f).translationX(0f).setDuration(160).start()
    }

    @Suppress("DEPRECATION")
    private fun screenPx(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    private fun isLandscape() = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun statusBarPx(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else kit.dp(24f)
    }

    private fun launch(cls: Class<*>) {
        context.startActivity(Intent(context, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}
