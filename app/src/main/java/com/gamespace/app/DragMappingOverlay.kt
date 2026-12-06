package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.min

/** Separate small windows for each trigger/target; the game remains touchable outside their bounds. */
class DragMappingOverlay(
    private val context: Context,
    private val onPositionChanged: (String, DragEditPoint, Float, Float) -> Unit,
    private val onPointerEvent: (DragMapping, Int, Float, Float) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val markers = linkedMapOf<MarkerKey, Marker>()
    private var config = DragMappingConfig()
    private var editing = false
    private var selectedMappingId: String? = null
    private var editPoint = DragEditPoint.TRIGGER

    private data class MarkerKey(val mappingId: String, val point: DragEditPoint)
    private data class Marker(
        val view: MarkerView,
        val params: WindowManager.LayoutParams,
        val sizePx: Int
    )

    fun show(
        nextConfig: DragMappingConfig,
        editMode: Boolean,
        selectedId: String? = null,
        selectedPoint: DragEditPoint = DragEditPoint.TRIGGER
    ): Boolean {
        config = nextConfig.sanitized()
        editing = editMode
        selectedMappingId = selectedId ?: config.mappings.firstOrNull()?.id
        editPoint = selectedPoint
        return syncMarkers()
    }

    fun update(
        nextConfig: DragMappingConfig,
        editMode: Boolean = editing,
        selectedId: String? = selectedMappingId,
        selectedPoint: DragEditPoint = editPoint
    ) {
        config = nextConfig.sanitized()
        editing = editMode
        selectedMappingId = selectedId ?: config.mappings.firstOrNull()?.id
        editPoint = selectedPoint
        syncMarkers()
    }

    fun hide() {
        markers.values.toList().forEach { marker ->
            try { windowManager.removeViewImmediate(marker.view) } catch (_: Exception) { }
        }
        markers.clear()
        editing = false
    }

    fun isVisible(): Boolean = markers.isNotEmpty()

    private fun syncMarkers(): Boolean {
        val visible = if (editing) {
            config.mappings.flatMap { mapping ->
                listOf(MarkerKey(mapping.id, DragEditPoint.TRIGGER), MarkerKey(mapping.id, DragEditPoint.TARGET))
            }
        } else {
            if (!config.enabled) emptyList()
            else config.mappings.filter { it.enabled }.map { MarkerKey(it.id, DragEditPoint.TRIGGER) }
        }
        val wanted = visible.toSet()
        markers.keys.toList().filter { it !in wanted }.forEach(::removeMarker)

        var allAttached = true
        visible.forEach { key ->
            val mapping = config.mappings.firstOrNull { it.id == key.mappingId } ?: return@forEach
            val size = markerSize(mapping, key.point)
            var marker = markers[key]
            if (marker != null && marker.sizePx != size) {
                removeMarker(key)
                marker = null
            }
            if (marker == null) {
                marker = createMarker(key, size)
                if (marker == null) {
                    allAttached = false
                    return@forEach
                }
                markers[key] = marker
            }
            positionMarker(marker, mapping, key.point)
            marker.view.isSelectedMarker = key.mappingId == selectedMappingId && key.point == editPoint
            marker.view.isEditing = editing
            marker.view.isEnabledMarker = mapping.enabled
            marker.view.invalidate()
        }
        return allAttached
    }

    private fun createMarker(key: MarkerKey, sizePx: Int): Marker? {
        val view = MarkerView(context, key.point)
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1f
        }
        view.setOnTouchListener { touched, event ->
            val mapping = config.mappings.firstOrNull { it.id == key.mappingId } ?: return@setOnTouchListener false
            if (editing) {
                handleEditorTouch(key, touched, event)
            } else {
                if (key.point != DragEditPoint.TRIGGER || !mapping.enabled) return@setOnTouchListener false
                handleTriggerTouch(mapping, touched, event)
            }
        }
        return try {
            windowManager.addView(view, params)
            Marker(view, params, sizePx)
        } catch (_: Exception) {
            null
        }
    }

    private fun handleTriggerTouch(mapping: DragMapping, view: View, event: MotionEvent): Boolean {
        val centerX = view.width / 2f
        val centerY = view.height / 2f
        val radius = min(view.width, view.height) / 2f - dp(6)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = event.x - centerX
                val dy = event.y - centerY
                if (dx * dx + dy * dy > radius * radius) return false
                onPointerEvent(mapping, MotionEvent.ACTION_DOWN, event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                onPointerEvent(mapping, MotionEvent.ACTION_MOVE, event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_UP -> {
                onPointerEvent(mapping, MotionEvent.ACTION_UP, event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                onPointerEvent(mapping, MotionEvent.ACTION_CANCEL, event.rawX, event.rawY)
                return true
            }
        }
        return true
    }

    private fun handleEditorTouch(key: MarkerKey, view: View, event: MotionEvent): Boolean {
        val marker = markers[key] ?: return false
        if (key.mappingId != selectedMappingId || key.point != editPoint) return true
        val dimensions = screenDimensions()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val downRawX = event.rawX
                val downRawY = event.rawY
                val startCenterX = marker.params.x + marker.sizePx / 2f
                val startCenterY = marker.params.y + marker.sizePx / 2f
                view.setTag(EditorTouchState(downRawX, downRawY, startCenterX, startCenterY))
                view.parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val state = view.getTag() as? EditorTouchState ?: return true
                val cx = (state.startCenterX + event.rawX - state.downRawX)
                    .coerceIn(marker.sizePx / 2f, (dimensions.x - marker.sizePx / 2f).coerceAtLeast(marker.sizePx / 2f))
                val cy = (state.startCenterY + event.rawY - state.downRawY)
                    .coerceIn(marker.sizePx / 2f, (dimensions.y - marker.sizePx / 2f).coerceAtLeast(marker.sizePx / 2f))
                marker.params.x = (cx - marker.sizePx / 2f).toInt()
                marker.params.y = (cy - marker.sizePx / 2f).toInt()
                try { windowManager.updateViewLayout(view, marker.params) } catch (_: Exception) { }
                val fx = (cx / dimensions.x.coerceAtLeast(1)).coerceIn(0.02f, 0.98f)
                val fy = (cy / dimensions.y.coerceAtLeast(1)).coerceIn(0.02f, 0.98f)
                onPositionChanged(key.mappingId, key.point, fx, fy)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.setTag(null)
                return true
            }
        }
        return true
    }

    private data class EditorTouchState(
        val downRawX: Float,
        val downRawY: Float,
        val startCenterX: Float,
        val startCenterY: Float
    )

    private fun positionMarker(marker: Marker, mapping: DragMapping, point: DragEditPoint) {
        val dimensions = screenDimensions()
        val fractionX = if (point == DragEditPoint.TRIGGER) mapping.triggerX else mapping.targetX
        val fractionY = if (point == DragEditPoint.TRIGGER) mapping.triggerY else mapping.targetY
        val nextX = (fractionX * dimensions.x - marker.sizePx / 2f).toInt()
            .coerceIn(0, (dimensions.x - marker.sizePx).coerceAtLeast(0))
        val nextY = (fractionY * dimensions.y - marker.sizePx / 2f).toInt()
            .coerceIn(0, (dimensions.y - marker.sizePx).coerceAtLeast(0))
        if (marker.params.x == nextX && marker.params.y == nextY) return
        marker.params.x = nextX
        marker.params.y = nextY
        try { windowManager.updateViewLayout(marker.view, marker.params) } catch (_: Exception) { }
    }

    private fun markerSize(mapping: DragMapping, point: DragEditPoint): Int =
        if (point == DragEditPoint.TRIGGER) dp(mapping.radiusDp * 2) else dp(42)

    private fun removeMarker(key: MarkerKey) {
        val marker = markers.remove(key) ?: return
        try { windowManager.removeViewImmediate(marker.view) } catch (_: Exception) { }
    }

    private fun screenDimensions(): Point {
        val point = Point()
        try {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(point)
        } catch (_: Exception) {
            point.x = context.resources.displayMetrics.widthPixels
            point.y = context.resources.displayMetrics.heightPixels
        }
        point.x = point.x.coerceAtLeast(1)
        point.y = point.y.coerceAtLeast(1)
        return point
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt().coerceAtLeast(1)

    private class MarkerView(context: Context, private val point: DragEditPoint) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var isSelectedMarker = false
        var isEditing = false
        var isEnabledMarker = true

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = min(width, height) / 2f - dp(6)
            val base = when (point) {
                DragEditPoint.TRIGGER -> Color.rgb(51, 205, 255)
                DragEditPoint.TARGET -> Color.rgb(255, 193, 82)
            }
            val color = if (isEnabledMarker) base else Color.GRAY
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(if (isEditing) 38 else 26, Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(cx, cy, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(if (isSelectedMarker) 2.5f else 1.8f)
            paint.color = if (isSelectedMarker) Color.WHITE else color
            canvas.drawCircle(cx, cy, radius, paint)
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawCircle(cx, cy, dp(3).toFloat(), paint)
            if (point == DragEditPoint.TARGET) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1.4f)
                canvas.drawLine(cx - dp(10), cy, cx + dp(10), cy, paint)
                canvas.drawLine(cx, cy - dp(10), cx, cy + dp(10), paint)
            }
            if (isEditing) {
                paint.style = Paint.Style.FILL
                paint.color = Color.WHITE
                paint.textSize = dp(9).toFloat()
                paint.typeface = Typeface.DEFAULT_BOLD
                val label = if (point == DragEditPoint.TRIGGER) "IN" else "OUT"
                canvas.drawText(label, cx - paint.measureText(label) / 2f, cy + radius + dp(11), paint)
            }
        }

        private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt().coerceAtLeast(1)
        private fun dp(value: Float): Float = value * resources.displayMetrics.density
    }
}
