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
    strokeWidthPx: Float = 1f,
    private val dashed: Boolean = false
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
    fun withAccent(accent: Int): HudCutCornerDrawable =
        HudCutCornerDrawable(fillPaint.color, accent, cutPx, strokePaint.strokeWidth, dashed)

    init {
        if (dashed) strokePaint.pathEffect = DashPathEffect(
            floatArrayOf((cutPx * 0.82f).coerceAtLeast(3f), (cutPx * 0.52f).coerceAtLeast(2f)), 0f
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val cut = cutPx.toFloat().coerceAtMost(min(b.width(), b.height()) * 0.45f)
        path.reset()
        path.moveTo(b.left.toFloat() + cut, b.top.toFloat())
        path.lineTo(b.right.toFloat(), b.top.toFloat())
        path.lineTo(b.right.toFloat(), b.bottom.toFloat() - cut)
        path.lineTo(b.right.toFloat() - cut, b.bottom.toFloat())
        path.lineTo(b.left.toFloat(), b.bottom.toFloat())
        path.lineTo(b.left.toFloat(), b.top.toFloat() + cut)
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

/** Unified CubeReactor icon set: crisp rounded geometry, consistent stroke and proportions. */
class HudLineIconView(
    context: Context,
    private val kind: String,
    tint: Int
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.STROKE
        strokeWidth = 1.9f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val plateLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = .8f * density
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val platePath = Path()
    private val iconPath = Path()
    private val iconRect = RectF()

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
        val tint = paint.color
        val red = Color.red(tint)
        val green = Color.green(tint)
        val blue = Color.blue(tint)
        haloPaint.shader = android.graphics.RadialGradient(
            12f, 12f, 15f,
            intArrayOf(Color.argb(55, red, green, blue), Color.argb(0, red, green, blue)),
            floatArrayOf(0f, 1f), android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(12f, 12f, 14.5f, haloPaint)
        haloPaint.shader = null

        platePath.reset()
        platePath.moveTo(6f, 1.8f)
        platePath.lineTo(18f, 1.8f)
        platePath.lineTo(22.2f, 6f)
        platePath.lineTo(22.2f, 18f)
        platePath.lineTo(18f, 22.2f)
        platePath.lineTo(6f, 22.2f)
        platePath.lineTo(1.8f, 18f)
        platePath.lineTo(1.8f, 6f)
        platePath.close()
        platePaint.color = Color.rgb(13, 19, 28)
        plateLinePaint.color = Color.argb(116, red, green, blue)
        canvas.drawPath(platePath, platePaint)
        canvas.drawPath(platePath, plateLinePaint)

        // Machined micro-accents and corner slashes make the icon family feel like one reactor system.
        plateLinePaint.color = Color.argb(160, red, green, blue)
        plateLinePaint.strokeWidth = .9f
        canvas.drawLine(5f, 1.8f, 9f, 1.8f, plateLinePaint)
        canvas.drawLine(15f, 22.2f, 19f, 22.2f, plateLinePaint)
        platePaint.color = tint
        canvas.drawCircle(19.1f, 4.9f, .65f, platePaint)

        val path = iconPath
        path.reset()
        when (kind) {
            "aim" -> {
                canvas.drawCircle(12f, 12f, 7.2f, paint)
                canvas.drawCircle(12f, 12f, 2.5f, paint)
                path.moveTo(12f, 1.5f); path.lineTo(12f, 5f)
                path.moveTo(12f, 19f); path.lineTo(12f, 22.5f)
                path.moveTo(1.5f, 12f); path.lineTo(5f, 12f)
                path.moveTo(19f, 12f); path.lineTo(22.5f, 12f)
            }
            "sensitivity" -> {
                canvas.drawCircle(12f, 12f, 7.3f, paint)
                canvas.drawCircle(12f, 12f, 4.1f, paint)
                path.moveTo(12f, 1.5f); path.lineTo(12f, 4f)
                path.moveTo(12f, 20f); path.lineTo(12f, 22.5f)
                path.moveTo(1.5f, 12f); path.lineTo(4f, 12f)
                path.moveTo(20f, 12f); path.lineTo(22.5f, 12f)
                path.moveTo(15f, 9f); path.lineTo(20f, 4f)
                path.lineTo(20f, 7f)
                path.moveTo(20f, 4f); path.lineTo(17f, 4f)
            }
            "crosshair" -> {
                path.moveTo(4f, 9f); path.lineTo(4f, 4f); path.lineTo(9f, 4f)
                path.moveTo(15f, 4f); path.lineTo(20f, 4f); path.lineTo(20f, 9f)
                path.moveTo(20f, 15f); path.lineTo(20f, 20f); path.lineTo(15f, 20f)
                path.moveTo(9f, 20f); path.lineTo(4f, 20f); path.lineTo(4f, 15f)
                path.moveTo(12f, 6f); path.lineTo(12f, 18f)
                path.moveTo(6f, 12f); path.lineTo(18f, 12f)
                canvas.drawCircle(12f, 12f, 2f, paint)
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
            "wrench" -> {
                path.moveTo(14f, 3f)
                path.cubicTo(18.5f, 1f, 22f, 4.2f, 21f, 8.5f)
                path.cubicTo(20.7f, 10f, 19.8f, 11.1f, 18.5f, 12f)
                path.lineTo(15.5f, 9.2f); path.lineTo(10.6f, 14.1f)
                path.lineTo(13.3f, 16.8f); path.lineTo(10.1f, 20f)
                path.lineTo(2.5f, 12.4f); path.lineTo(5.7f, 9.2f)
                path.lineTo(8.5f, 12f); path.lineTo(13.4f, 7.1f); path.lineTo(10.7f, 4.4f)
                path.quadTo(12f, 3.2f, 14f, 3f)
            }
            "touch" -> {
                path.moveTo(9f, 21f); path.lineTo(6f, 16f)
                path.quadTo(4.5f, 13.5f, 6.5f, 12.5f); path.quadTo(8f, 12f, 9f, 14f)
                path.lineTo(9f, 5.5f); path.quadTo(9f, 3f, 11f, 3f); path.quadTo(13f, 3f, 13f, 5.5f)
                path.lineTo(13f, 12f); path.quadTo(15f, 10f, 17f, 12f); path.quadTo(19f, 11f, 20f, 14f)
                path.lineTo(20f, 17f); path.quadTo(19f, 21f, 15f, 21f); path.close()
                path.moveTo(4f, 4f); path.lineTo(2f, 2f); path.moveTo(19f, 4f); path.lineTo(21f, 2f)
            }
            "thermal" -> {
                iconRect.set(9f, 3f, 15f, 17f); canvas.drawRoundRect(iconRect, 3f, 3f, paint)
                canvas.drawCircle(12f, 18f, 4f, paint)
                path.moveTo(12f, 7f); path.lineTo(12f, 18f)
                path.moveTo(15f, 7f); path.lineTo(17f, 7f); path.moveTo(15f, 11f); path.lineTo(17f, 11f)
            }
            "device" -> {
                iconRect.set(6f, 2.5f, 18f, 21.5f); canvas.drawRoundRect(iconRect, 2.8f, 2.8f, paint)
                path.moveTo(9f, 5.5f); path.lineTo(15f, 5.5f)
                path.moveTo(10f, 18.5f); path.lineTo(14f, 18.5f)
            }
            "ram" -> {
                canvas.drawRect(6f, 6f, 18f, 18f, paint); canvas.drawRect(9f, 9f, 15f, 15f, paint)
                for (i in 0..2) {
                    val p = 8f + i * 4f
                    path.moveTo(p, 2f); path.lineTo(p, 6f); path.moveTo(p, 18f); path.lineTo(p, 22f)
                    path.moveTo(2f, p); path.lineTo(6f, p); path.moveTo(18f, p); path.lineTo(22f, p)
                }
            }
            "ambient" -> {
                canvas.drawCircle(10f, 10f, 6f, paint)
                path.moveTo(15f, 4f); path.quadTo(20f, 12f, 15f, 19f); path.quadTo(22f, 16f, 22f, 11f); path.quadTo(21f, 5f, 15f, 4f)
                path.moveTo(4f, 20f); path.lineTo(4f, 21f); path.moveTo(22f, 2f); path.lineTo(22f, 3f)
            }
            "palette" -> {
                canvas.drawCircle(12f, 12f, 9f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(8f, 8f, 1.25f, paint); canvas.drawCircle(15f, 7f, 1.25f, paint); canvas.drawCircle(17f, 14f, 1.25f, paint)
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(10f, 16f, 1.2f, paint)
            }
            "refresh" -> {
                path.moveTo(19f, 8f); path.lineTo(19f, 3f); path.lineTo(14f, 3f)
                path.moveTo(19f, 3f); path.quadTo(22f, 7f, 20f, 12f)
                path.moveTo(5f, 16f); path.lineTo(5f, 21f); path.lineTo(10f, 21f)
                path.moveTo(5f, 21f); path.quadTo(2f, 17f, 4f, 12f)
            }
            "music" -> {
                path.moveTo(14f, 4f); path.lineTo(14f, 17f); path.lineTo(21f, 15f); path.lineTo(21f, 2f); path.close()
                canvas.drawCircle(9f, 18f, 3f, paint); canvas.drawCircle(18f, 16f, 3f, paint)
            }
            "info" -> {
                canvas.drawCircle(12f, 12f, 9f, paint)
                path.moveTo(12f, 10.5f); path.lineTo(12f, 17f)
                canvas.drawCircle(12f, 7f, 0.8f, paint)
            }
            "moon" -> {
                path.moveTo(17f, 3f)
                path.cubicTo(10f, 4.5f, 7f, 13f, 11f, 19f)
                path.cubicTo(12.5f, 21f, 15f, 22f, 17.5f, 21.5f)
                path.cubicTo(13f, 24f, 5f, 21f, 3.5f, 15f)
                path.cubicTo(1f, 8f, 8f, 1.5f, 17f, 3f)
                path.close()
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
                path.moveTo(12f, 2f); path.lineTo(20.5f, 7f); path.lineTo(20.5f, 17f)
                path.lineTo(12f, 22f); path.lineTo(3.5f, 17f); path.lineTo(3.5f, 7f); path.close()
                path.moveTo(12f, 2f); path.lineTo(12f, 12f); path.lineTo(20.5f, 7f)
                path.moveTo(12f, 12f); path.lineTo(3.5f, 7f)
                path.moveTo(12f, 12f); path.lineTo(12f, 22f)
                path.moveTo(3.5f, 17f); path.lineTo(12f, 12f); path.lineTo(20.5f, 17f)
                canvas.drawCircle(12f, 12f, 2f, paint)
            }
            "macro" -> {
                iconRect.set(4f, 4f, 20f, 20f)
                canvas.drawRoundRect(iconRect, 4f, 4f, paint)
                path.moveTo(2f, 8f); path.lineTo(4f, 8f)
                path.moveTo(2f, 16f); path.lineTo(4f, 16f)
                path.moveTo(20f, 8f); path.lineTo(22f, 8f)
                path.moveTo(20f, 16f); path.lineTo(22f, 16f)
                path.moveTo(8f, 2f); path.lineTo(8f, 4f)
                path.moveTo(16f, 2f); path.lineTo(16f, 4f)
                path.moveTo(8f, 20f); path.lineTo(8f, 22f)
                path.moveTo(16f, 20f); path.lineTo(16f, 22f)
                path.moveTo(7f, 12f); path.lineTo(10f, 12f); path.lineTo(12f, 8f)
                path.lineTo(14f, 16f); path.lineTo(17f, 12f)
            }
            "minecraft" -> {
                // Pixel grass block: bright turf over a shaded cube.
                path.moveTo(12f, 2f); path.lineTo(21f, 7f); path.lineTo(12f, 12f)
                path.lineTo(3f, 7f); path.close()
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(3f, 7f); path.lineTo(12f, 12f); path.lineTo(12f, 22f)
                path.lineTo(3f, 17f); path.close()
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(12f, 12f); path.lineTo(21f, 7f); path.lineTo(21f, 17f)
                path.lineTo(12f, 22f); path.close()
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(3f, 7f); path.lineTo(12f, 12f); path.lineTo(21f, 7f)
                path.moveTo(12f, 12f); path.lineTo(12f, 22f)
            }
            "compass" -> {
                canvas.drawCircle(12f, 12f, 9f, paint)
                path.moveTo(15.8f, 7f); path.lineTo(13.2f, 13.2f); path.lineTo(7f, 17f)
                path.lineTo(10.8f, 10.8f); path.close()
                canvas.drawCircle(12f, 12f, 1.2f, paint)
            }
            "dimension" -> {
                iconRect.set(5f, 2.5f, 19f, 21.5f)
                canvas.drawRoundRect(iconRect, 6f, 6f, paint)
                iconRect.set(8f, 5.5f, 16f, 18.5f)
                canvas.drawRoundRect(iconRect, 4f, 4f, paint)
                path.moveTo(4f, 7f); path.lineTo(2f, 7f); path.lineTo(2f, 17f); path.lineTo(4f, 17f)
                path.moveTo(20f, 7f); path.lineTo(22f, 7f); path.lineTo(22f, 17f); path.lineTo(20f, 17f)
            }
            "checklist" -> {
                iconRect.set(7f, 3f, 21f, 21f)
                canvas.drawRoundRect(iconRect, 2f, 2f, paint)
                path.moveTo(3f, 7f); path.lineTo(4.5f, 8.5f); path.lineTo(6f, 5.5f)
                path.moveTo(3f, 13f); path.lineTo(4.5f, 14.5f); path.lineTo(6f, 11.5f)
                path.moveTo(3f, 19f); path.lineTo(4.5f, 20.5f); path.lineTo(6f, 17.5f)
                path.moveTo(10f, 8f); path.lineTo(18f, 8f)
                path.moveTo(10f, 14f); path.lineTo(18f, 14f)
                path.moveTo(10f, 19f); path.lineTo(16f, 19f)
            }
            "add" -> {
                path.moveTo(12f, 5f); path.lineTo(12f, 19f)
                path.moveTo(5f, 12f); path.lineTo(19f, 12f)
            }
            "close" -> {
                path.moveTo(6f, 6f); path.lineTo(18f, 18f)
                path.moveTo(18f, 6f); path.lineTo(6f, 18f)
            }
            "chevron-right" -> {
                path.moveTo(8f, 4.5f); path.lineTo(16f, 12f); path.lineTo(8f, 19.5f)
            }
            "chevron-left" -> {
                path.moveTo(16f, 4.5f); path.lineTo(8f, 12f); path.lineTo(16f, 19.5f)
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
            "stopwatch" -> {
                canvas.drawCircle(12f, 13f, 7.5f, paint)
                path.moveTo(12f, 5.5f); path.lineTo(12f, 3f)
                path.moveTo(9f, 2.5f); path.lineTo(15f, 2.5f)
                path.moveTo(12f, 13f); path.lineTo(12f, 8f)
                path.moveTo(12f, 13f); path.lineTo(16f, 15f)
            }
            "monitor" -> {
                iconRect.set(3f, 3.5f, 21f, 17.5f)
                canvas.drawRoundRect(iconRect, 2.5f, 2.5f, paint)
                path.moveTo(7f, 21f); path.lineTo(17f, 21f)
                path.moveTo(12f, 17.5f); path.lineTo(12f, 21f)
                path.moveTo(5.5f, 12f); path.lineTo(8.5f, 12f)
                path.lineTo(10.5f, 8.5f); path.lineTo(13.5f, 14.5f)
                path.lineTo(15.5f, 11f); path.lineTo(18.5f, 11f)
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
            "layers" -> {
                path.moveTo(12f, 3f); path.lineTo(21f, 8f); path.lineTo(12f, 13f); path.lineTo(3f, 8f); path.close()
                path.moveTo(3f, 12f); path.lineTo(12f, 17f); path.lineTo(21f, 12f)
                path.moveTo(3f, 16f); path.lineTo(12f, 21f); path.lineTo(21f, 16f)
            }
            "activity" -> {
                path.moveTo(2f, 13f); path.lineTo(6f, 13f); path.lineTo(9f, 7f)
                path.lineTo(13f, 18f); path.lineTo(16f, 11f); path.lineTo(18f, 13f); path.lineTo(22f, 13f)
            }
            "bell" -> {
                path.moveTo(5f, 17f); path.lineTo(7f, 14f); path.lineTo(7f, 10f)
                path.cubicTo(7f, 3f, 17f, 3f, 17f, 10f)
                path.lineTo(17f, 14f); path.lineTo(19f, 17f); path.close()
                canvas.drawCircle(12f, 20f, 1.2f, paint)
            }
            "sliders" -> {
                path.moveTo(3f, 7f); path.lineTo(21f, 7f)
                path.moveTo(3f, 17f); path.lineTo(21f, 17f)
                canvas.drawCircle(9f, 7f, 2.5f, paint)
                canvas.drawCircle(16f, 17f, 2.5f, paint)
            }
            "support" -> {
                path.moveTo(12f, 3f); path.lineTo(20f, 6f); path.lineTo(19f, 15f)
                path.lineTo(12f, 21f); path.lineTo(5f, 15f); path.lineTo(4f, 6f); path.close()
                path.moveTo(8f, 12f); path.lineTo(11f, 15f); path.lineTo(16f, 9f)
            }
            "stopwatch" -> {
                canvas.drawCircle(12f, 13f, 7.5f, paint)
                path.moveTo(12f, 5.5f); path.lineTo(12f, 13f); path.lineTo(16f, 10f)
                path.moveTo(9f, 2f); path.lineTo(15f, 2f)
                path.moveTo(12f, 2f); path.lineTo(12f, 4.5f)
                path.moveTo(18f, 6f); path.lineTo(20f, 4f)
            }
            else -> canvas.drawCircle(12f, 12f, 7f, paint)
        }
        glowPaint.color = Color.argb(84, red, green, blue)
        glowPaint.strokeWidth = 4.2f
        canvas.drawPath(path, glowPaint)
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
    private var singularityActive = false
    private var orbPhase = 0f
    private var orbAnimator: android.animation.ValueAnimator? = null
    private val orbFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val orbRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val orbParticle = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun setSingularityActive(active: Boolean) {
        if (singularityActive == active) return
        singularityActive = active
        if (active && isAttachedToWindow) startOrbLoop() else if (!active) stopOrbLoop()
        invalidate()
    }

    private fun startOrbLoop() {
        if (!singularityActive || orbAnimator?.isRunning == true) return
        orbAnimator = android.animation.ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 5_200L
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                orbPhase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopOrbLoop() {
        orbAnimator?.cancel()
        orbAnimator = null
        orbPhase = 0f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (singularityActive) startOrbLoop()
    }

    override fun onDetachedFromWindow() {
        stopOrbLoop()
        super.onDetachedFromWindow()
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
        val points = arrayOfNulls<Pair<Float, Float>>(6)
        var valid = 0
        for (i in 0 until 6) {
            val value = values[i] ?: continue
            val angle = -PI / 2.0 + i * PI / 3.0
            val x = cx + cos(angle).toFloat() * radius * (0.08f + 0.92f * value / 100f)
            val y = cy + sin(angle).toFloat() * radius * (0.08f + 0.92f * value / 100f)
            points[i] = x to y
            valid++
        }
        if (valid == 6) {
            val polygon = Path()
            points.forEachIndexed { index, point ->
                val p = point ?: return@forEachIndexed
                if (index == 0) polygon.moveTo(p.first, p.second) else polygon.lineTo(p.first, p.second)
            }
            polygon.close()
            canvas.drawPath(polygon, dataPaint)
            canvas.drawPath(polygon, strokePaint)
        } else {
            // Draw only adjacent known axes. Do not bridge an unavailable metric
            // across the radar or imply a complete polygon from incomplete telemetry.
            for (index in 0 until 5) {
                val from = points[index] ?: continue
                val to = points[index + 1] ?: continue
                canvas.drawLine(from.first, from.second, to.first, to.second, strokePaint)
            }
        }
        points.forEach { point ->
            if (point != null) canvas.drawCircle(point.first, point.second, 2.1f * density, dotPaint)
        }
        if (singularityActive) drawSilverCore(canvas, cx, cy, radius * 0.19f)
    }

    private fun drawSilverCore(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        orbFill.shader = android.graphics.RadialGradient(
            cx - r * 0.32f, cy - r * 0.40f, r * 1.7f,
            intArrayOf(Color.WHITE, Color.parseColor("#E6EBF2"), Color.parseColor("#7C8799"), Color.BLACK),
            floatArrayOf(0f, 0.28f, 0.68f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, orbFill)
        orbFill.shader = null
        val angle = Math.toRadians(orbPhase.toDouble())
        for (ring in 0..2) {
            orbRing.color = Color.argb(150 - ring * 28, 235, 241, 250)
            orbRing.strokeWidth = (0.75f + ring * 0.18f) * density
            val rx = r * (1.55f + ring * 0.24f)
            val ry = r * (0.56f + ring * 0.12f)
            val oval = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
            canvas.save()
            canvas.rotate(orbPhase * (ring + 1), cx, cy)
            canvas.drawArc(oval, 26f + ring * 31f, 118f + ring * 17f, false, orbRing)
            canvas.restore()
        }
        for (i in 0 until 12) {
            val a = angle * (i % 3 + 1) + i * (PI / 6.0)
            val rx = r * (1.8f + (i % 3) * 0.28f)
            val ry = r * (0.64f + (i % 3) * 0.17f)
            orbParticle.color = Color.argb(190 - (i % 4) * 25, 245, 249, 255)
            canvas.drawCircle(
                cx + cos(a).toFloat() * rx,
                cy + sin(a).toFloat() * ry,
                (0.75f + (i % 2) * 0.35f) * density,
                orbParticle
            )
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
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F1A22")
        strokeWidth = 1f * resources.displayMetrics.density
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val step = 24f * resources.displayMetrics.density
        var y = step
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += step
        }
        val sourceStyle = runCatching { styleProvider() }.getOrDefault(CrosshairStyle())
        val style = if (sourceStyle == CrosshairStyle()) {
            sourceStyle.copy(colorHex = "#22D3EE", sizeDp = 72, thicknessDp = 2)
        } else sourceStyle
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
