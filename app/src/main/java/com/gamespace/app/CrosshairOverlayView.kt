package com.gamespace.app

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

/** Real in-game crosshair overlay. It is touchable only while Live Editor is open. */
class CrosshairOverlayView(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: CrosshairDrawView? = null
    private var params: WindowManager.LayoutParams? = null
    private var onDragEnd: ((offsetXDp: Int, offsetYDp: Int) -> Unit)? = null
    private var editable = false

    fun show(style: CrosshairStyle, editable: Boolean = false, onDragEnd: ((Int, Int) -> Unit)? = null): Boolean {
        hide()
        this.onDragEnd = onDragEnd
        this.editable = editable

        val density = context.resources.displayMetrics.density
        val sizePx = ((style.sizeDp * 1.42f + 24f) * density).toInt().coerceAtLeast(1)
        val drawView = CrosshairDrawView(context).apply {
            this.style = style
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }
        val layoutParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            touchFlags(editable),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            x = (style.offsetXDp * density).roundToInt()
            y = (style.offsetYDp * density).roundToInt()
        }

        if (editable) attachDragHandling(drawView, layoutParams, density)
        try {
            windowManager.addView(drawView, layoutParams)
            view = drawView
            params = layoutParams
            return true
        } catch (_: Exception) {
            view = null
            params = null
            return false
        }
    }

    fun updateStyle(style: CrosshairStyle) {
        val target = view ?: return
        val lp = params ?: return
        val density = context.resources.displayMetrics.density
        target.style = style
        val newSize = ((style.sizeDp * 1.42f + 24f) * density).toInt().coerceAtLeast(1)
        lp.width = newSize
        lp.height = newSize
        lp.x = (style.offsetXDp * density).roundToInt()
        lp.y = (style.offsetYDp * density).roundToInt()
        try { windowManager.updateViewLayout(target, lp) } catch (_: Exception) { }
    }

    fun setEditable(value: Boolean, onDragEnd: ((Int, Int) -> Unit)? = this.onDragEnd) {
        val target = view ?: return
        val lp = params ?: return
        editable = value
        this.onDragEnd = onDragEnd
        lp.flags = touchFlags(value)
        if (value) attachDragHandling(target, lp, context.resources.displayMetrics.density)
        else target.setOnTouchListener(null)
        try { windowManager.updateViewLayout(target, lp) } catch (_: Exception) { }
    }

    fun isShowing(): Boolean = view != null
    fun isEditable(): Boolean = editable

    fun hide() {
        val target = view
        view = null
        params = null
        editable = false
        onDragEnd = null
        if (target != null) {
            target.setOnTouchListener(null)
            try { windowManager.removeView(target) } catch (_: Exception) { }
        }
    }

    private fun touchFlags(isEditable: Boolean): Int {
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        return if (isEditable) {
            base or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
    }

    private fun attachDragHandling(
        target: CrosshairDrawView,
        layoutParams: WindowManager.LayoutParams,
        density: Float
    ) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        target.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = initialX + (event.rawX - touchX).roundToInt()
                    layoutParams.y = initialY + (event.rawY - touchY).roundToInt()
                    try { windowManager.updateViewLayout(view, layoutParams) } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val offsetXDp = (layoutParams.x / density).roundToInt()
                    val offsetYDp = (layoutParams.y / density).roundToInt()
                    onDragEnd?.invoke(offsetXDp, offsetYDp)
                    true
                }
                else -> false
            }
        }
    }
}
