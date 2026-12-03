package com.gamespace.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.max

/**
 * The single Drag touch-area bubble shown over a game.
 * In edit mode it can be moved; in locked mode it only triggers one upward swipe.
 */
class DragBubbleOverlay(
    private val context: Context,
    private val onPositionChanged: (DragSettings) -> Unit,
    private val onTrigger: (Float, Float) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density

    private var bubbleView: BubbleView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var attachedToWindow = false
    private var settings: DragSettings = DragSettings()
    private var editMode = false
    private var touchEnabled = true
    private val mainHandler = Handler(Looper.getMainLooper())
    private var configurationReceiver: BroadcastReceiver? = null
    private var moveDownRawX = 0f
    private var moveDownRawY = 0f
    private var moveStartX = 0
    private var moveStartY = 0
    private var touchDownInsideBubble = false
    private var touchStartRawX = 0f
    private var touchStartRawY = 0f

    fun show(nextSettings: DragSettings, editing: Boolean) {
        settings = nextSettings
        editMode = editing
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
            }
        } else {
            attachBubbleIfNeeded(view)
            updateLayoutForSettings(forcePosition = true)
            view.setState(settings, editMode, accentColor())
            touchEnabled = true
        }
    }

    fun update(nextSettings: DragSettings, editing: Boolean = editMode) {
        settings = nextSettings
        editMode = editing
        if (bubbleView == null) {
            show(nextSettings, editing)
            return
        }
        val view = bubbleView ?: return
        attachBubbleIfNeeded(view)
        updateLayoutForSettings(forcePosition = true)
        view.setState(settings, editMode, accentColor())
        touchEnabled = true
    }

    /**
     * Detach the overlay window while the Shizuku shell swipe is injected. Merely
     * setting FLAG_NOT_TOUCHABLE can leave a dead touch target on some vendor builds;
     * removing the window guarantees the foreground app is the top input target.
     * The same View/LayoutParams are retained and re-attached afterwards.
     */
    fun setTouchEnabled(enabled: Boolean): Boolean {
        val view = bubbleView ?: return false
        val params = layoutParams ?: return false

        if (!enabled) {
            if (!attachedToWindow) {
                touchEnabled = false
                return true
            }
            return try {
                windowManager.removeViewImmediate(view)
                attachedToWindow = false
                touchEnabled = false
                touchDownInsideBubble = false
                true
            } catch (_: Exception) {
                // Keep the still-attached bubble interactive when removal fails.
                touchEnabled = true
                false
            }
        }

        params.flags = baseFlags()
        params.alpha = 1f
        view.visibility = View.VISIBLE
        if (!attachedToWindow) {
            return try {
                windowManager.addView(view, params)
                attachedToWindow = true
                touchEnabled = true
                true
            } catch (_: Exception) {
                attachedToWindow = false
                touchEnabled = false
                false
            }
        }

        return try {
            windowManager.updateViewLayout(view, params)
            touchEnabled = true
            true
        } catch (_: Exception) {
            // The existing window is still attached; do not turn its input handler off.
            touchEnabled = true
            false
        }
    }

    fun hide() {
        bubbleView?.let { view ->
            if (attachedToWindow) {
                try { windowManager.removeViewImmediate(view) } catch (_: Exception) { }
            }
        }
        attachedToWindow = false
        bubbleView = null
        layoutParams = null
        touchEnabled = true
        touchDownInsideBubble = false
        unregisterConfigurationReceiver()
    }

    /** True while the bubble is configured, including its short detached input window. */
    fun isVisible(): Boolean = bubbleView != null

    private fun attachBubbleIfNeeded(view: BubbleView) {
        if (attachedToWindow) return
        val params = layoutParams ?: return
        params.flags = baseFlags()
        params.alpha = 1f
        view.visibility = View.VISIBLE
        try {
            windowManager.addView(view, params)
            attachedToWindow = true
            touchEnabled = true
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

        if (!settings.enabled || !touchEnabled) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The whole square touch target is active. The circle is only the visual
                // marker; hit-testing only the drawn circle created dead corners that
                // swallowed touches without ever firing the Drag action.
                touchDownInsideBubble = isInsideTouchTarget(view, event.x, event.y)
                touchStartRawX = event.rawX
                touchStartRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_UP -> {
                val shouldTrigger = touchDownInsideBubble && isInsideTouchTarget(view, event.x, event.y)
                touchDownInsideBubble = false
                if (shouldTrigger) {
                    // Start at the user's actual touch point, not the bubble center.
                    // This matters for analog controls and matches the reference behavior
                    // where the gesture starts from the point that was tapped.
                    onTrigger(touchStartRawX, touchStartRawY)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                touchDownInsideBubble = false
                return true
            }
            MotionEvent.ACTION_MOVE -> return true
        }
        return true
    }

    private fun isInsideTouchTarget(view: View, x: Float, y: Float): Boolean {
        return x >= 0f && y >= 0f && x < view.width.toFloat() && y < view.height.toFloat()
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

    private fun positionX(value: DragSettings, sizePx: Int): Int {
        val screenWidth = context.resources.displayMetrics.widthPixels
        return (screenWidth * value.centerXFraction - sizePx / 2f).toInt()
            .coerceIn(0, (screenWidth - sizePx).coerceAtLeast(0))
    }

    private fun positionY(value: DragSettings, sizePx: Int): Int {
        val screenHeight = context.resources.displayMetrics.heightPixels
        return (screenHeight * value.centerYFraction - sizePx / 2f).toInt()
            .coerceIn(0, (screenHeight - sizePx).coerceAtLeast(0))
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun accentColor(): Int = try {
        val hex = context.getSharedPreferences("gamesuite_floating_panel", Context.MODE_PRIVATE)
            .getString("theme_accent", "#35C9E8") ?: "#35C9E8"
        Color.parseColor(hex)
    } catch (_: Exception) {
        Color.rgb(53, 201, 232)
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
        private var accent = Color.rgb(53, 201, 232)

        init {
            isClickable = true
            isFocusable = false
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT) }
        }

        fun setState(value: DragSettings, editing: Boolean, accentColor: Int) {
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
