package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** HUD B chassis with clipped top-left and bottom-right corners; no rounded geometry. */
class HudCutCornerDrawable(
    fillColor: Int,
    strokeColor: Int,
    private val cutPx: Int,
    strokeWidthPx: Float = 1f
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = strokeColor
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
    }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val cut = cutPx.toFloat().coerceAtMost(min(b.width(), b.height()) * 0.45f)
        path.reset()
        path.moveTo(b.left + cut, b.top)
        path.lineTo(b.right.toFloat(), b.top.toFloat())
        path.lineTo(b.right.toFloat(), b.bottom - cut)
        path.lineTo(b.right - cut, b.bottom.toFloat())
        path.lineTo(b.left.toFloat(), b.bottom.toFloat())
        path.lineTo(b.left.toFloat(), b.top + cut)
        path.close()
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        strokePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Small vector-like outline icon set matching the HUD B line language. */
class HudLineIconView(
    context: Context,
    private val kind: String,
    tint: Int
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun setTint(color: Int) {
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = min(width, height).toFloat()
        val scale = side / 24f
        val save = canvas.save()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(scale, scale)
        val path = Path()
        when (kind) {
            "aim" -> {
                canvas.drawCircle(12f, 12f, 8f, paint)
                path.moveTo(12f, 2f); path.lineTo(12f, 8f)
                path.moveTo(12f, 16f); path.lineTo(12f, 22f)
                path.moveTo(2f, 12f); path.lineTo(8f, 12f)
                path.moveTo(16f, 12f); path.lineTo(22f, 12f)
            }
            "net" -> {
                path.moveTo(2f, 9f); path.cubicTo(7f, 4f, 17f, 4f, 22f, 9f)
                path.moveTo(5f, 13f); path.cubicTo(9f, 9f, 15f, 9f, 19f, 13f)
                path.moveTo(8.5f, 16.5f); path.cubicTo(10.5f, 14.5f, 13.5f, 14.5f, 15.5f, 16.5f)
                canvas.drawCircle(12f, 20f, 0.7f, paint)
            }
            "mode" -> {
                path.moveTo(13f, 2f); path.lineTo(4f, 14f); path.lineTo(11f, 14f)
                path.lineTo(10f, 22f); path.lineTo(20f, 10f); path.lineTo(13f, 10f); path.close()
            }
            "tools" -> {
                canvas.drawRect(3f, 3f, 10f, 10f, paint)
                canvas.drawRect(14f, 3f, 21f, 10f, paint)
                canvas.drawRect(3f, 14f, 10f, 21f, paint)
                canvas.drawRect(14f, 14f, 21f, 21f, paint)
            }
            "info" -> {
                canvas.drawCircle(12f, 12f, 9f, paint)
                path.moveTo(12f, 11f); path.lineTo(12f, 17f)
                canvas.drawCircle(12f, 7.5f, 0.7f, paint)
            }
            "drag" -> {
                path.moveTo(12f, 20f); path.lineTo(12f, 4f)
                path.moveTo(6f, 10f); path.lineTo(12f, 4f); path.lineTo(18f, 10f)
            }
            "stable" -> {
                canvas.drawCircle(12f, 12f, 7f, paint)
                canvas.drawCircle(12f, 12f, 2f, paint)
            }
            "nexus" -> {
                path.moveTo(12f, 2f); path.lineTo(15f, 9f); path.lineTo(22f, 12f)
                path.lineTo(15f, 15f); path.lineTo(12f, 22f); path.lineTo(9f, 15f)
                path.lineTo(2f, 12f); path.lineTo(9f, 9f); path.close()
            }
            "macro" -> {
                canvas.drawCircle(12f, 12f, 3f, paint)
                path.moveTo(12f, 3f); path.lineTo(12f, 6f)
                path.moveTo(12f, 18f); path.lineTo(12f, 21f)
                path.moveTo(3f, 12f); path.lineTo(6f, 12f)
                path.moveTo(18f, 12f); path.lineTo(21f, 12f)
            }
            "add" -> {
                path.moveTo(12f, 5f); path.lineTo(12f, 19f)
                path.moveTo(5f, 12f); path.lineTo(19f, 12f)
            }
            "close" -> {
                path.moveTo(6f, 6f); path.lineTo(18f, 18f)
                path.moveTo(18f, 6f); path.lineTo(6f, 18f)
            }
            "minimize" -> {
                path.moveTo(5f, 12f); path.lineTo(19f, 12f)
            }
            "gear" -> {
                canvas.drawCircle(12f, 12f, 5.1f, paint)
                canvas.drawCircle(12f, 12f, 1.7f, paint)
                for (i in 0 until 8) {
                    val a = i * PI / 4.0
                    path.moveTo(12f + cos(a).toFloat() * 7.2f, 12f + sin(a).toFloat() * 7.2f)
                    path.lineTo(12f + cos(a).toFloat() * 10.2f, 12f + sin(a).toFloat() * 10.2f)
                }
            }
            "editor" -> {
                canvas.drawCircle(12f, 12f, 8f, paint)
                path.moveTo(12f, 8f); path.lineTo(12f, 16f)
                path.moveTo(8f, 12f); path.lineTo(16f, 12f)
            }
            "monitor" -> {
                canvas.drawRect(3f, 4f, 21f, 17f, paint)
                path.moveTo(8f, 21f); path.lineTo(16f, 21f)
                path.moveTo(12f, 17f); path.lineTo(12f, 21f)
            }
            "volume" -> {
                path.moveTo(3f, 9f); path.lineTo(7f, 9f); path.lineTo(12f, 5f)
                path.lineTo(12f, 19f); path.lineTo(7f, 15f); path.lineTo(3f, 15f); path.close()
                path.moveTo(16f, 9f); path.quadTo(20f, 12f, 16f, 15f)
                path.moveTo(18f, 6f); path.quadTo(24f, 12f, 18f, 18f)
            }
            "sun" -> {
                canvas.drawCircle(12f, 12f, 4f, paint)
                for (i in 0 until 8) {
                    val a = i * PI / 4.0
                    path.moveTo(12f + cos(a).toFloat() * 7f, 12f + sin(a).toFloat() * 7f)
                    path.lineTo(12f + cos(a).toFloat() * 10f, 12f + sin(a).toFloat() * 10f)
                }
            }
            "display" -> {
                canvas.drawRect(3f, 4f, 21f, 17f, paint)
                path.moveTo(8f, 21f); path.lineTo(16f, 21f)
                path.moveTo(12f, 17f); path.lineTo(12f, 21f)
            }
            "rotate" -> {
                canvas.drawArc(4f, 4f, 20f, 20f, 40f, 280f, false, paint)
                path.moveTo(17f, 4f); path.lineTo(20f, 4f); path.lineTo(20f, 7f)
            }
            else -> canvas.drawCircle(12f, 12f, 7f, paint)
        }
        canvas.drawPath(path, paint)
        canvas.restoreToCount(save)
    }
}

/** Six telemetry axes; missing drivers stay visibly unfilled rather than being fabricated. */
class HudSixAxisRadarView(context: Context, private val accent: Int) : View(context) {
    private val density = resources.displayMetrics.density
    private val axes = arrayOf("CPU", "RAM", "BAT", "TEMP", "FPS", "Hz")
    private val values = arrayOfNulls<Float>(6)
    private val valueLabels = Array(6) { "N/A" }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.parseColor("#1C2633")
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.parseColor("#263645")
    }
    private val dataPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(36, 34, 211, 238)
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = accent
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7C8799")
        textSize = 8.5f * density
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6EBF2")
        textSize = 8f * density
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    fun setMetrics(
        cpu: Float?,
        ram: Float?,
        battery: Float?,
        temperature: Float?,
        fps: Float?,
        refreshRate: Float?,
        maxRefreshRate: Float?
    ) {
        values[0] = cpu?.coerceIn(0f, 100f)
        values[1] = ram?.coerceIn(0f, 100f)
        values[2] = battery?.coerceIn(0f, 100f)
        values[3] = temperature?.let { ((it - 20f) / 80f * 100f).coerceIn(0f, 100f) }
        values[4] = fps?.let { (it / 120f * 100f).coerceIn(0f, 100f) }
        values[5] = if (refreshRate != null && maxRefreshRate != null && maxRefreshRate > 0f) {
            (refreshRate / maxRefreshRate * 100f).coerceIn(0f, 100f)
        } else null
        valueLabels[0] = cpu?.let { "%.0f%%".format(java.util.Locale.US, it) } ?: "N/A"
        valueLabels[1] = ram?.let { "%.0f%%".format(java.util.Locale.US, it) } ?: "N/A"
        valueLabels[2] = battery?.let { "%.0f%%".format(java.util.Locale.US, it) } ?: "N/A"
        valueLabels[3] = temperature?.let { "%.0f°".format(java.util.Locale.US, it) } ?: "N/A"
        valueLabels[4] = fps?.let { "%.0f".format(java.util.Locale.US, it) } ?: "—"
        valueLabels[5] = refreshRate?.let { "%.0f".format(java.util.Locale.US, it) } ?: "N/A"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (min(width * 0.34f, height * 0.34f)).coerceAtLeast(12f * density)
        for (ring in 1..4) {
            drawPolygon(canvas, cx, cy, radius * ring / 4f, gridPaint)
        }
        for (i in 0 until 6) {
            val a = -PI / 2.0 + i * PI / 3.0
            canvas.drawLine(cx, cy, cx + cos(a).toFloat() * radius, cy + sin(a).toFloat() * radius, axisPaint)
            val labelRadius = radius + 15f * density
            val lx = cx + cos(a).toFloat() * labelRadius
            val ly = cy + sin(a).toFloat() * labelRadius
            labelPaint.color = if (values[i] == null) Color.parseColor("#596575") else accent
            canvas.drawText(axes[i], lx, ly, labelPaint)
            canvas.drawText(valueLabels[i], lx, ly + 10f * density, valuePaint)
        }
        val path = Path()
        var valid = 0
        for (i in 0 until 6) {
            val v = values[i] ?: continue
            val a = -PI / 2.0 + i * PI / 3.0
            val x = cx + cos(a).toFloat() * radius * (0.08f + 0.92f * v / 100f)
            val y = cy + sin(a).toFloat() * radius * (0.08f + 0.92f * v / 100f)
            if (valid == 0) path.moveTo(x, y) else path.lineTo(x, y)
            valid++
        }
        if (valid >= 3) {
            if (values.all { it != null }) path.close()
            canvas.drawPath(path, dataPaint)
            canvas.drawPath(path, strokePaint)
        } else if (valid == 2) {
            canvas.drawPath(path, strokePaint)
        }
        for (i in 0 until 6) {
            val v = values[i] ?: continue
            val a = -PI / 2.0 + i * PI / 3.0
            val x = cx + cos(a).toFloat() * radius * (0.08f + 0.92f * v / 100f)
            val y = cy + sin(a).toFloat() * radius * (0.08f + 0.92f * v / 100f)
            canvas.drawCircle(x, y, 2.1f * density, dotPaint)
        }
    }

    private fun drawPolygon(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        val path = Path()
        for (i in 0 until 6) {
            val a = -PI / 2.0 + i * PI / 3.0
            val x = cx + cos(a).toFloat() * radius
            val y = cy + sin(a).toFloat() * radius
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }
}

/** A live preview of the active crosshair style, without replacing its editor or runtime. */
class CrosshairPreviewView(
    context: Context,
    private val styleProvider: () -> CrosshairStyle
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val style = runCatching { styleProvider() }.getOrDefault(CrosshairStyle())
        val color = runCatching { Color.parseColor(style.colorHex) }.getOrDefault(Color.parseColor("#22D3EE"))
        val alpha = (style.opacityPercent.coerceIn(0, 100) * 255 / 100).coerceIn(0, 255)
        val cx = width / 2f + style.offsetXDp * resources.displayMetrics.density
        val cy = height / 2f + style.offsetYDp * resources.displayMetrics.density
        val size = (style.sizeDp.coerceIn(6, 120) * resources.displayMetrics.density).coerceAtMost(min(width, height) * 0.75f)
        val gap = size * 0.18f
        val arm = size * 0.34f
        paint.color = color
        paint.alpha = alpha
        paint.strokeWidth = style.thicknessDp.coerceIn(1, 12) * resources.displayMetrics.density
        canvas.save()
        canvas.rotate(style.rotationDeg, cx, cy)
        when (style.shape) {
            CrosshairShape.DOT, CrosshairShape.MINIMAL_DOT -> {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, paint.strokeWidth * 1.15f, paint)
            }
            CrosshairShape.CIRCLE -> {
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, size * 0.32f, paint)
                canvas.drawCircle(cx, cy, size * 0.045f, paint)
            }
            CrosshairShape.CROSS, CrosshairShape.FOUR_LINE -> {
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - gap - arm, cy, cx - gap, cy, paint)
                canvas.drawLine(cx + gap, cy, cx + gap + arm, cy, paint)
                canvas.drawLine(cx, cy - gap - arm, cx, cy - gap, paint)
                canvas.drawLine(cx, cy + gap, cx, cy + gap + arm, paint)
                if (style.shape == CrosshairShape.CROSS) canvas.drawCircle(cx, cy, paint.strokeWidth * 0.65f, paint)
            }
        }
        canvas.restore()
    }
}
