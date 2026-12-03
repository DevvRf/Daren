package com.gamespace.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.max

/**
 * The single Universal Drag trigger bubble shown over every foreground app.
 * In edit mode it can be moved; in locked mode it starts/stops the cross-app upward input stream.
 */
class UniversalDragBubbleOverlay(
    private val context: Context,
    private val onPositionChanged: (UniversalDragSettings) -> Unit,
    private val onTriggerStart: (Float, Float) -> Unit,
    private val onTriggerStop: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private val themePreferences = context.getSharedPreferences("gamesuite_floating_panel", Context.MODE_PRIVATE)
    private var themeListenerRegistered = false
    private val themePreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "theme_accent") {
            mainHandler.post { bubbleView?.setState(settings, editMode, accentColor()) }
        }
    }

    private var bubbleView: BubbleView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var attachedToWindow = false
    private var settings: UniversalDragSettings = UniversalDragSettings()
    private var editMode = false
    private var configurationReceiver: BroadcastReceiver? = null
    private var moveDownRawX = 0f
    private var moveDownRawY = 0f
    private var moveStartX = 0
    private var moveStartY = 0
    private var touchStreamActive = false
    private var inputPassThrough = false

    fun show(nextSettings: UniversalDragSettings, editing: Boolean) {
        registerThemePreferenceListener()
        settings = nextSettings
        editMode = editing
        if (editing) setInputPassThrough(false)
        val view = bubbleView
        if (view == null) {
            val created = BubbleView(context) { event -> handleTouch(event) }
            bubbleView = created
            val sizePx = dp(settings.circleSizeDp)
            val params = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                baseFlags(),
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = positionX(settings, sizePx)
                y = positionY(settings, sizePx)
            }
            layoutParams = params
            try {
                params.flags = baseFlags()
                params.alpha = 1f
                created.visibility = View.VISIBLE
                windowManager.addView(created, params)
                attachedToWindow = true
                created.setState(settings, editMode, accentColor())
                registerConfigurationReceiver()
            } catch (_: Exception) {
                attachedToWindow = false
                bubbleView = null
                layoutParams = null
                unregisterThemePreferenceListener()
            }
        } else {
            attachBubbleIfNeeded(view)
            updateLayoutForSettings(forcePosition = true)
            view.setState(settings, editMode, accentColor())
        }
    }

    fun update(nextSettings: UniversalDragSettings, editing: Boolean = editMode) {
        settings = nextSettings
        editMode = editing
        if (editing) setInputPassThrough(false)
        if (bubbleView == null) {
            show(nextSettings, editing)
            return
        }
        val view = bubbleView ?: return
        attachBubbleIfNeeded(view)
        updateLayoutForSettings(forcePosition = true)
        view.setState(settings, editMode, accentColor())
    }

    fun hide() {
        setInputPassThrough(false)
        if (touchStreamActive) {
            touchStreamActive = false
            onTriggerStop()
        }
        bubbleView?.let { view ->
            if (attachedToWindow) {
                try { windowManager.removeViewImmediate(view) } catch (_: Exception) { }
            }
        }
        attachedToWindow = false
        bubbleView = null
        layoutParams = null
        touchStreamActive = false
        inputPassThrough = false
        unregisterConfigurationReceiver()
        unregisterThemePreferenceListener()
    }

    /** True only when the overlay window is actually attached to WindowManager. */
    fun isVisible(): Boolean = attachedToWindow && bubbleView != null

    fun getScreenBounds(): Rect? {
        val view = bubbleView ?: return null
        val params = layoutParams ?: return null
        if (!attachedToWindow || view.width <= 0 || view.height <= 0) return null
        return Rect(params.x, params.y, params.x + view.width, params.y + view.height)
    }

    /** Clears a stale physical-touch flag after the shell monitor reports release. */
    fun clearTouchTracking() {
        touchStreamActive = false
    }

    /**
     * Lets synthetic shell input pass through to the app below the bubble.
     * The same Window/View remains attached: do not remove/re-add it while a
     * physical touch stream is active, or Android may cancel the stream.
     */
    fun setInputPassThrough(enabled: Boolean): Boolean {
        val view = bubbleView ?: return false
        val params = layoutParams ?: return false
        if (!attachedToWindow) return false
        if (inputPassThrough == enabled) return true

        val oldFlags = params.flags
        val oldAlpha = params.alpha
        params.flags = if (enabled) {
            baseFlags() or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            baseFlags()
        }
        // Android 12+ limits pass-through from untrusted application overlays
        // to a combined obscuring opacity of 0.8 by default.
        params.alpha = if (enabled) PASS_THROUGH_WINDOW_ALPHA else 1f
        return try {
            windowManager.updateViewLayout(view, params)
            inputPassThrough = enabled
            true
        } catch (_: Exception) {
            params.flags = oldFlags
            params.alpha = oldAlpha
            false
        }
    }

    private fun attachBubbleIfNeeded(view: BubbleView) {
        if (attachedToWindow) return
        val params = layoutParams ?: return
        params.flags = baseFlags()
        params.alpha = 1f
        inputPassThrough = false
        view.visibility = View.VISIBLE
        try {
            windowManager.addView(view, params)
            attachedToWindow = true
        } catch (_: Exception) {
            attachedToWindow = false
        }
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        val view = bubbleView ?: return false
        val params = layoutParams ?: return false
        if (editMode) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    moveDownRawX = event.rawX
                    moveDownRawY = event.rawY
                    moveStartX = params.x
                    moveStartY = params.y
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxX = (context.resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
                    val maxY = (context.resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
                    params.x = (moveStartX + (event.rawX - moveDownRawX).toInt()).coerceIn(0, maxX)
                    params.y = (moveStartY + (event.rawY - moveDownRawY).toInt()).coerceIn(0, maxY)
                    try { windowManager.updateViewLayout(view, params) } catch (_: Exception) { }
                    updatePositionFractions(params, view)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    updatePositionFractions(params, view)
                    return true
                }
            }
            return true
        }

        if (!settings.enabled) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Start the synthetic stream immediately on physical DOWN.
                // The full square view bounds are active; the circle is only a marker.
                touchStreamActive = isInsideBubbleCircle(view, event.x, event.y)
                if (touchStreamActive) onTriggerStart(event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                // The user's finger must remain inside the configured bubble region.
                // Leaving it terminates the injected stream immediately; it does not
                // restart until a fresh DOWN occurs.
                if (touchStreamActive && !isRawPointInsideBubbleCircle(view, params, event.rawX, event.rawY)) {
                    touchStreamActive = false
                    onTriggerStop()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (touchStreamActive) onTriggerStop()
                touchStreamActive = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (!inputPassThrough && touchStreamActive) onTriggerStop()
                // With pass-through enabled, ACTION_CANCEL can be generated when
                // the shell virtual input takes over; getevent sees the real finger.
                if (!inputPassThrough) touchStreamActive = false
                return true
            }
        }
        return true
    }

    private fun isInsideBubbleCircle(view: View, x: Float, y: Float): Boolean {
        val centerX = view.width / 2f
        val centerY = view.height / 2f
        val radius = (minOf(view.width, view.height) / 2f - dp(6)).coerceAtLeast(1f)
        val dx = x - centerX
        val dy = y - centerY
        return dx * dx + dy * dy <= radius * radius
    }

    private fun isRawPointInsideBubbleCircle(
        view: View,
        params: WindowManager.LayoutParams,
        rawX: Float,
        rawY: Float
    ): Boolean {
        return isInsideBubbleCircle(view, rawX - params.x, rawY - params.y)
    }

    private fun registerConfigurationReceiver() {
        if (configurationReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                mainHandler.post {
                    updateLayoutForSettings(forcePosition = true)
                    bubbleView?.invalidate()
                }
            }
        }
        configurationReceiver = receiver
        try {
            val filter = IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED)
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

    private fun updatePositionFractions(params: WindowManager.LayoutParams, view: View) {
        val metrics = context.resources.displayMetrics
        val centerX = params.x + view.width / 2f
        val centerY = params.y + view.height / 2f
        settings = settings.copy(
            centerXFraction = (centerX / metrics.widthPixels.coerceAtLeast(1)).coerceIn(0.02f, 0.98f),
            centerYFraction = (centerY / metrics.heightPixels.coerceAtLeast(1)).coerceIn(0.02f, 0.98f)
        )
        onPositionChanged(settings)
    }

    private fun updateLayoutForSettings(forcePosition: Boolean = false) {
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        val sizePx = dp(settings.circleSizeDp)
        val sizeChanged = params.width != sizePx || params.height != sizePx
        if (sizeChanged) {
            params.width = sizePx
            params.height = sizePx
        }
        if (forcePosition || sizeChanged) {
            params.x = positionX(settings, sizePx)
            params.y = positionY(settings, sizePx)
        }
        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) { }
    }

    private fun baseFlags(): Int = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    companion object {
        private const val PASS_THROUGH_WINDOW_ALPHA = 0.8f
    }

    private fun positionX(value: UniversalDragSettings, sizePx: Int): Int {
        val screenWidth = context.resources.displayMetrics.widthPixels
        return (screenWidth * value.centerXFraction - sizePx / 2f).toInt()
            .coerceIn(0, (screenWidth - sizePx).coerceAtLeast(0))
    }

    private fun positionY(value: UniversalDragSettings, sizePx: Int): Int {
        val screenHeight = context.resources.displayMetrics.heightPixels
        return (screenHeight * value.centerYFraction - sizePx / 2f).toInt()
            .coerceIn(0, (screenHeight - sizePx).coerceAtLeast(0))
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun registerThemePreferenceListener() {
        if (themeListenerRegistered) return
        themePreferences.registerOnSharedPreferenceChangeListener(themePreferenceListener)
        themeListenerRegistered = true
    }

    private fun unregisterThemePreferenceListener() {
        if (!themeListenerRegistered) return
        themePreferences.unregisterOnSharedPreferenceChangeListener(themePreferenceListener)
        themeListenerRegistered = false
    }

    /** Uses the exact accent currently selected in Advanced Tools > Theme Studio. */
    private fun accentColor(): Int = try {
        val hex = themePreferences.getString("theme_accent", "#FF1744") ?: "#FF1744"
        Color.parseColor(hex)
    } catch (_: Exception) {
        Color.rgb(255, 23, 68)
    }

    private class BubbleView(
        context: Context,
        private val touchHandler: (MotionEvent) -> Boolean
    ) : View(context) {
        private val density = resources.displayMetrics.density
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 2f * density)
        }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 1.4f * density)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private var opacityPercent = 100
        private var editMode = false
        private var accent = Color.rgb(255, 23, 68)

        init {
            isClickable = true
            isFocusable = false
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT) }
        }

        fun setState(value: UniversalDragSettings, editing: Boolean, accentColor: Int) {
            opacityPercent = value.opacityPercent.coerceIn(0, 100)
            editMode = editing
            accent = accentColor
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = (minOf(width, height) / 2f - 4f * density).coerceAtLeast(2f)
            val alpha = (opacityPercent * 255 / 100).coerceIn(0, 255)

            fillPaint.color = accent
            fillPaint.alpha = (alpha * if (editMode) 0.15f else 0.10f).toInt()
            ringPaint.color = accent
            ringPaint.alpha = alpha
            innerPaint.color = accent
            innerPaint.alpha = alpha

            canvas.drawCircle(cx, cy, radius, fillPaint)
            canvas.drawCircle(cx, cy, radius, ringPaint)

            val arrow = Path().apply {
                moveTo(cx, cy + radius * 0.34f)
                lineTo(cx, cy - radius * 0.30f)
                moveTo(cx - radius * 0.22f, cy - radius * 0.08f)
                lineTo(cx, cy - radius * 0.31f)
                lineTo(cx + radius * 0.22f, cy - radius * 0.08f)
            }
            canvas.drawPath(arrow, innerPaint)

            if (editMode) {
                fillPaint.color = Color.WHITE
                fillPaint.alpha = alpha
                canvas.drawCircle(cx, cy, max(2f, 2.2f * density), fillPaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean = touchHandler(event)
    }
}
