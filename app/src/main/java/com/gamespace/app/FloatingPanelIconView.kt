package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Theme-aware functional icon renderer for Floating Panel.
 * Shapes remain purpose-specific while their active palette follows Theme Studio.
 */
class FloatingPanelIconView(
    context: Context,
    private val kind: String
) : View(context) {
    private val density = resources.displayMetrics.density
    private var mainColor = GameSuiteTheme.color(context)
    private var secondaryColor = secondaryTone(mainColor)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    init {
        contentDescription = kind.replace('-', ' ')
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Called by GameSuiteTheme when the player changes their Theme Studio accent. */
    fun setThemeAccent(accent: Int) {
        if (mainColor == accent) return
        mainColor = accent
        secondaryColor = secondaryTone(accent)
        invalidate()
    }

    private fun secondaryTone(color: Int): Int {
        fun lift(channel: Int) = (channel + (255 - channel) * 0.34f).toInt().coerceIn(0, 255)
        return Color.rgb(lift(Color.red(color)), lift(Color.green(color)), lift(Color.blue(color)))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val saved = canvas.save()
        canvas.translate((width - side) * .5f, (height - side) * .5f)
        canvas.scale(side / 24f, side / 24f)

        // A compact dark graphite tile gives every icon its own premium, fixed visual identity.
        rect.set(1f, 1f, 23f, 23f)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            2f, 2f, 22f, 22f,
            intArrayOf(Color.rgb(34, 43, 57), Color.rgb(17, 24, 36)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, 6.2f, 6.2f, paint)
        paint.shader = null
        paint.color = withAlpha(mainColor, 105)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .85f
        canvas.drawRoundRect(rect, 6.2f, 6.2f, paint)
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(secondaryColor, 145)
        canvas.drawRoundRect(4f, 3f, 7f, 4.2f, .6f, .6f, paint)

        linePaint.strokeWidth = 2.05f
        linePaint.color = mainColor
        paint.style = Paint.Style.FILL
        paint.color = mainColor

        when (kind.lowercase()) {
            "sensitivity", "touch" -> drawTouch(canvas)
            "nexus" -> drawNexus(canvas)
            "macro" -> drawMacro(canvas)
            "crosshair", "aim" -> drawCrosshair(canvas)
            "net", "network" -> drawNetwork(canvas)
            "monitor" -> drawMonitor(canvas)
            "thermal" -> drawThermal(canvas)
            "device" -> drawDevice(canvas)
            "ram" -> drawChip(canvas)
            "stopwatch" -> drawStopwatch(canvas)
            "moon" -> drawMoon(canvas)
            "sun" -> drawSun(canvas)
            "display" -> drawDisplay(canvas)
            "rotate", "refresh" -> drawRotate(canvas)
            "wrench", "tools" -> drawWrench(canvas)
            "info", "support" -> drawInfo(canvas)
            "gear" -> drawGear(canvas)
            "music" -> drawMusic(canvas)
            "palette" -> drawPalette(canvas)
            "volume" -> drawVolume(canvas)
            "chevron-left" -> drawChevron(canvas, false)
            "chevron-right" -> drawChevron(canvas, true)
            "minimize" -> {
                linePaint.color = mainColor
                line(canvas, 6f, 12f, 18f, 12f)
            }
            "close" -> {
                linePaint.color = mainColor
                line(canvas, 7f, 7f, 17f, 17f)
                line(canvas, 17f, 7f, 7f, 17f)
            }
            "layers" -> drawLayers(canvas)
            "activity" -> drawActivity(canvas)
            "bell" -> drawBell(canvas)
            "sliders" -> drawSliders(canvas)
            "ambient" -> drawAmbient(canvas)
            else -> drawInfo(canvas)
        }

        canvas.restoreToCount(saved)
    }

    private fun drawTouch(canvas: Canvas) {
        // Finger contact point with two calm, offset touch-response waves.
        path.reset()
        path.moveTo(9f, 20f)
        path.lineTo(6.8f, 15.7f)
        path.quadTo(5.4f, 13.3f, 7.3f, 12.2f)
        path.quadTo(8.9f, 11.4f, 10f, 13.4f)
        path.lineTo(10f, 7.2f)
        path.quadTo(10f, 4.5f, 12f, 4.5f)
        path.quadTo(14f, 4.5f, 14f, 7.2f)
        path.lineTo(14f, 12f)
        path.quadTo(16f, 10.3f, 17.5f, 12.2f)
        path.quadTo(19.5f, 11.8f, 20f, 14.4f)
        path.lineTo(20f, 16.5f)
        path.quadTo(19.3f, 20f, 15.5f, 20f)
        path.close()
        linePaint.color = mainColor
        canvas.drawPath(path, linePaint)
        linePaint.color = secondaryColor
        line(canvas, 5f, 6.5f, 3.5f, 5f)
        line(canvas, 19f, 5.5f, 20.5f, 4f)
        dot(canvas, 12f, 3f, 1.1f, secondaryColor)
    }

    private fun drawNexus(canvas: Canvas) {
        linePaint.color = secondaryColor
        line(canvas, 12f, 12f, 6f, 6f)
        line(canvas, 12f, 12f, 18f, 6f)
        line(canvas, 12f, 12f, 6f, 18f)
        line(canvas, 12f, 12f, 18f, 18f)
        line(canvas, 6f, 6f, 18f, 6f)
        line(canvas, 6f, 18f, 18f, 18f)
        dot(canvas, 12f, 12f, 3f, mainColor)
        dot(canvas, 6f, 6f, 2.2f, mainColor)
        dot(canvas, 18f, 6f, 2.2f, secondaryColor)
        dot(canvas, 6f, 18f, 2.2f, secondaryColor)
        dot(canvas, 18f, 18f, 2.2f, mainColor)
    }

    private fun drawMacro(canvas: Canvas) {
        paint.color = withAlpha(mainColor, 48)
        canvas.drawRoundRect(4f, 6f, 11f, 13f, 1.7f, 1.7f, paint)
        canvas.drawRoundRect(13f, 6f, 20f, 13f, 1.7f, 1.7f, paint)
        paint.color = mainColor
        canvas.drawRoundRect(5f, 7f, 10f, 12f, 1.2f, 1.2f, paint)
        paint.color = secondaryColor
        canvas.drawRoundRect(14f, 7f, 19f, 12f, 1.2f, 1.2f, paint)
        linePaint.color = mainColor
        line(canvas, 7.5f, 16f, 7.5f, 19f)
        line(canvas, 16.5f, 16f, 16.5f, 19f)
        line(canvas, 7.5f, 19f, 16.5f, 19f)
        path.reset()
        path.moveTo(11f, 14f); path.lineTo(15f, 17f); path.lineTo(11f, 20f); path.close()
        paint.color = secondaryColor
        canvas.drawPath(path, paint)
    }

    private fun drawCrosshair(canvas: Canvas) {
        linePaint.color = mainColor
        line(canvas, 12f, 3.5f, 12f, 8f)
        line(canvas, 12f, 16f, 12f, 20.5f)
        line(canvas, 3.5f, 12f, 8f, 12f)
        line(canvas, 16f, 12f, 20.5f, 12f)
        linePaint.color = secondaryColor
        canvas.drawCircle(12f, 12f, 4.4f, linePaint)
        paint.color = Color.WHITE
        canvas.drawCircle(12f, 12f, 1.5f, paint)
        dot(canvas, 12f, 3f, 1f, secondaryColor)
    }

    private fun drawNetwork(canvas: Canvas) {
        linePaint.color = mainColor
        rect.set(4f, 4.5f, 20f, 20.5f)
        canvas.drawArc(rect, 222f, 96f, false, linePaint)
        rect.set(7f, 8f, 17f, 18f)
        linePaint.color = secondaryColor
        canvas.drawArc(rect, 222f, 96f, false, linePaint)
        rect.set(9.5f, 11f, 14.5f, 16f)
        canvas.drawArc(rect, 222f, 96f, false, linePaint)
        dot(canvas, 12f, 19f, 1.65f, mainColor)
    }

    private fun drawMonitor(canvas: Canvas) {
        linePaint.color = mainColor
        rect.set(3.5f, 4f, 20.5f, 16.5f)
        canvas.drawRoundRect(rect, 2f, 2f, linePaint)
        linePaint.color = secondaryColor
        path.reset()
        path.moveTo(5.5f, 11.5f); path.lineTo(8f, 11.5f)
        path.lineTo(10f, 8.5f); path.lineTo(12.2f, 13.5f)
        path.lineTo(14.3f, 10f); path.lineTo(18f, 10f)
        canvas.drawPath(path, linePaint)
        linePaint.color = mainColor
        line(canvas, 12f, 16.5f, 12f, 20f)
        line(canvas, 8f, 20f, 16f, 20f)
    }

    private fun drawThermal(canvas: Canvas) {
        linePaint.color = secondaryColor
        rect.set(9f, 3f, 15f, 17f)
        canvas.drawRoundRect(rect, 3f, 3f, linePaint)
        line(canvas, 12f, 7f, 12f, 16f)
        paint.color = mainColor
        canvas.drawCircle(12f, 18f, 4f, paint)
        paint.color = Color.rgb(255, 236, 208)
        canvas.drawCircle(12f, 18f, 1.5f, paint)
        linePaint.color = secondaryColor
        line(canvas, 16.5f, 6f, 19f, 6f)
        line(canvas, 16.5f, 10f, 18f, 10f)
    }

    private fun drawDevice(canvas: Canvas) {
        linePaint.color = mainColor
        rect.set(6f, 2.7f, 18f, 21.3f)
        canvas.drawRoundRect(rect, 2.7f, 2.7f, linePaint)
        linePaint.color = secondaryColor
        line(canvas, 9f, 5.5f, 15f, 5.5f)
        line(canvas, 9f, 17.8f, 15f, 17.8f)
        dot(canvas, 12f, 19.5f, .8f, secondaryColor)
    }

    private fun drawChip(canvas: Canvas) {
        paint.color = withAlpha(mainColor, 42)
        canvas.drawRoundRect(6f, 6f, 18f, 18f, 2f, 2f, paint)
        linePaint.color = mainColor
        rect.set(6f, 6f, 18f, 18f)
        canvas.drawRoundRect(rect, 2f, 2f, linePaint)
        linePaint.color = secondaryColor
        for (i in 0..2) {
            val p = 8f + i * 4f
            line(canvas, p, 3f, p, 6f); line(canvas, p, 18f, p, 21f)
            line(canvas, 3f, p, 6f, p); line(canvas, 18f, p, 21f, p)
        }
        paint.color = mainColor
        canvas.drawRoundRect(9f, 9f, 15f, 15f, 1f, 1f, paint)
    }

    private fun drawStopwatch(canvas: Canvas) {
        linePaint.color = mainColor
        canvas.drawCircle(12f, 13f, 7.2f, linePaint)
        line(canvas, 12f, 5.8f, 12f, 3f)
        line(canvas, 9f, 3f, 15f, 3f)
        linePaint.color = secondaryColor
        line(canvas, 12f, 13f, 12f, 8.5f)
        line(canvas, 12f, 13f, 16f, 15f)
        dot(canvas, 12f, 13f, 1.2f, secondaryColor)
    }

    private fun drawMoon(canvas: Canvas) {
        path.reset()
        path.moveTo(17.5f, 4f)
        path.cubicTo(10f, 4.5f, 7f, 13f, 11f, 18.2f)
        path.cubicTo(12.6f, 20.4f, 16f, 21f, 19f, 19.2f)
        path.cubicTo(14f, 22f, 6f, 20f, 4.5f, 14f)
        path.cubicTo(2.8f, 7.8f, 8.5f, 2.2f, 17.5f, 4f)
        path.close()
        paint.color = mainColor
        canvas.drawPath(path, paint)
        dot(canvas, 19f, 5f, 1.15f, secondaryColor)
        dot(canvas, 21f, 10f, .7f, secondaryColor)
    }

    private fun drawSun(canvas: Canvas) {
        paint.color = secondaryColor
        canvas.drawCircle(12f, 12f, 4.2f, paint)
        linePaint.color = mainColor
        for (i in 0 until 8) {
            val a = i * PI / 4.0
            line(
                canvas,
                12f + cos(a).toFloat() * 7f, 12f + sin(a).toFloat() * 7f,
                12f + cos(a).toFloat() * 9.4f, 12f + sin(a).toFloat() * 9.4f
            )
        }
        paint.color = Color.rgb(255, 247, 212)
        canvas.drawCircle(10.7f, 10.6f, 1f, paint)
    }

    private fun drawDisplay(canvas: Canvas) {
        linePaint.color = mainColor
        rect.set(3f, 4f, 21f, 17f)
        canvas.drawRoundRect(rect, 2f, 2f, linePaint)
        paint.color = withAlpha(secondaryColor, 70)
        canvas.drawRect(5f, 6f, 19f, 15f, paint)
        linePaint.color = secondaryColor
        line(canvas, 8f, 20f, 16f, 20f)
        line(canvas, 12f, 17f, 12f, 20f)
        dot(canvas, 8f, 9f, .8f, mainColor)
        dot(canvas, 11f, 9f, .8f, secondaryColor)
        dot(canvas, 14f, 9f, .8f, mainColor)
    }

    private fun drawRotate(canvas: Canvas) {
        linePaint.color = mainColor
        rect.set(4f, 4f, 20f, 20f)
        canvas.drawArc(rect, 205f, 120f, false, linePaint)
        path.reset()
        path.moveTo(5f, 5f); path.lineTo(10f, 5f); path.lineTo(8f, 9f); path.close()
        paint.color = secondaryColor
        canvas.drawPath(path, paint)
        rect.set(4f, 4f, 20f, 20f)
        linePaint.color = secondaryColor
        canvas.drawArc(rect, 25f, 120f, false, linePaint)
        path.reset()
        path.moveTo(19f, 19f); path.lineTo(14f, 19f); path.lineTo(16f, 15f); path.close()
        paint.color = mainColor
        canvas.drawPath(path, paint)
    }

    private fun drawWrench(canvas: Canvas) {
        linePaint.color = mainColor
        path.reset()
        path.moveTo(14f, 3f)
        path.cubicTo(18f, 1.5f, 21f, 4f, 20f, 8f)
        path.cubicTo(19.7f, 9.4f, 18.8f, 10.4f, 17.5f, 11f)
        path.lineTo(14.5f, 8.5f); path.lineTo(9f, 14f)
        path.lineTo(11.5f, 16.5f); path.lineTo(8.5f, 19.5f)
        path.lineTo(4.5f, 15.5f); path.lineTo(7.5f, 12.5f)
        path.lineTo(10f, 15f); path.lineTo(15.5f, 9.5f)
        path.lineTo(13f, 7f); path.quadTo(12f, 4f, 14f, 3f)
        path.close()
        canvas.drawPath(path, linePaint)
        paint.color = secondaryColor
        canvas.drawCircle(6.7f, 17.3f, 1.3f, paint)
    }

    private fun drawInfo(canvas: Canvas) {
        linePaint.color = mainColor
        canvas.drawCircle(12f, 12f, 8.3f, linePaint)
        paint.color = secondaryColor
        canvas.drawCircle(12f, 7.2f, 1.1f, paint)
        linePaint.color = mainColor
        line(canvas, 12f, 10.5f, 12f, 17f)
    }

    private fun drawGear(canvas: Canvas) {
        linePaint.color = mainColor
        canvas.drawCircle(12f, 12f, 5.5f, linePaint)
        canvas.drawCircle(12f, 12f, 2f, linePaint)
        for (i in 0 until 8) {
            val a = i * PI / 4.0
            line(
                canvas,
                12f + cos(a).toFloat() * 6.8f, 12f + sin(a).toFloat() * 6.8f,
                12f + cos(a).toFloat() * 9.3f, 12f + sin(a).toFloat() * 9.3f
            )
        }
        dot(canvas, 12f, 12f, .8f, secondaryColor)
    }

    private fun drawMusic(canvas: Canvas) {
        linePaint.color = mainColor
        path.reset()
        path.moveTo(13f, 4f); path.lineTo(13f, 16f)
        path.lineTo(20f, 14f); path.lineTo(20f, 2f); path.close()
        paint.color = secondaryColor
        canvas.drawPath(path, paint)
        paint.color = mainColor
        canvas.drawCircle(8.5f, 18f, 3.2f, paint)
        canvas.drawCircle(16.8f, 16f, 3.2f, paint)
        dot(canvas, 8f, 18f, .8f, Color.WHITE)
    }

    private fun drawPalette(canvas: Canvas) {
        linePaint.color = mainColor
        path.reset()
        path.moveTo(12f, 3f)
        path.cubicTo(5f, 3f, 3f, 8f, 3f, 12f)
        path.cubicTo(3f, 18f, 7f, 21f, 12f, 21f)
        path.cubicTo(14.5f, 21f, 15f, 18f, 13.5f, 17f)
        path.cubicTo(12f, 16f, 13f, 14f, 15f, 14f)
        path.cubicTo(19f, 14f, 21f, 12f, 21f, 9f)
        path.cubicTo(21f, 5f, 17f, 3f, 12f, 3f)
        path.close()
        canvas.drawPath(path, linePaint)
        dot(canvas, 8f, 9f, 1.4f, Color.rgb(255, 99, 120))
        dot(canvas, 13f, 7f, 1.4f, Color.rgb(255, 201, 77))
        dot(canvas, 17f, 9f, 1.4f, Color.rgb(80, 210, 154))
    }

    private fun drawVolume(canvas: Canvas) {
        path.reset()
        path.moveTo(4f, 9f); path.lineTo(8f, 9f); path.lineTo(13f, 5f)
        path.lineTo(13f, 19f); path.lineTo(8f, 15f); path.lineTo(4f, 15f); path.close()
        paint.color = mainColor
        canvas.drawPath(path, paint)
        linePaint.color = secondaryColor
        rect.set(10f, 5f, 21f, 19f)
        canvas.drawArc(rect, -55f, 110f, false, linePaint)
        rect.set(12f, 2.5f, 24f, 21.5f)
        linePaint.color = mainColor
        canvas.drawArc(rect, -52f, 104f, false, linePaint)
    }

    private fun drawChevron(canvas: Canvas, right: Boolean) {
        linePaint.color = mainColor
        if (right) {
            line(canvas, 9f, 5f, 16f, 12f)
            line(canvas, 16f, 12f, 9f, 19f)
        } else {
            line(canvas, 15f, 5f, 8f, 12f)
            line(canvas, 8f, 12f, 15f, 19f)
        }
    }

    private fun drawLayers(canvas: Canvas) {
        linePaint.color = mainColor
        path.reset()
        path.moveTo(12f, 3f); path.lineTo(21f, 8f); path.lineTo(12f, 13f)
        path.lineTo(3f, 8f); path.close()
        canvas.drawPath(path, linePaint)
        linePaint.color = secondaryColor
        line(canvas, 3f, 12f, 12f, 17f)
        line(canvas, 12f, 17f, 21f, 12f)
        line(canvas, 3f, 16f, 12f, 21f)
        line(canvas, 12f, 21f, 21f, 16f)
    }

    private fun drawActivity(canvas: Canvas) {
        linePaint.color = mainColor
        path.reset()
        path.moveTo(3f, 13f); path.lineTo(7f, 13f); path.lineTo(9.5f, 7f)
        path.lineTo(13f, 18f); path.lineTo(16f, 11f); path.lineTo(18f, 13f); path.lineTo(21f, 13f)
        canvas.drawPath(path, linePaint)
        dot(canvas, 9.5f, 7f, 1.3f, secondaryColor)
        dot(canvas, 13f, 18f, 1.3f, secondaryColor)
    }

    private fun drawBell(canvas: Canvas) {
        linePaint.color = mainColor
        path.reset()
        path.moveTo(5f, 17f); path.lineTo(7f, 14.5f); path.lineTo(7f, 10f)
        path.cubicTo(7f, 3f, 17f, 3f, 17f, 10f)
        path.lineTo(17f, 14.5f); path.lineTo(19f, 17f); path.close()
        canvas.drawPath(path, linePaint)
        linePaint.color = secondaryColor
        line(canvas, 9f, 19f, 15f, 19f)
        dot(canvas, 12f, 20f, 1f, secondaryColor)
    }

    private fun drawSliders(canvas: Canvas) {
        linePaint.color = mainColor
        line(canvas, 4f, 7f, 20f, 7f)
        line(canvas, 4f, 17f, 20f, 17f)
        paint.color = secondaryColor
        canvas.drawCircle(9f, 7f, 2.7f, paint)
        canvas.drawCircle(16f, 17f, 2.7f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(9f, 7f, .8f, paint)
        canvas.drawCircle(16f, 17f, .8f, paint)
    }

    private fun drawAmbient(canvas: Canvas) {
        paint.color = mainColor
        canvas.drawCircle(10f, 11f, 5.8f, paint)
        path.reset()
        path.moveTo(15f, 4f); path.cubicTo(21f, 8f, 21f, 16f, 15f, 20f)
        path.cubicTo(18f, 14f, 18f, 9f, 15f, 4f); path.close()
        paint.color = secondaryColor
        canvas.drawPath(path, paint)
        dot(canvas, 20f, 5f, 1f, Color.WHITE)
    }

    private fun line(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        canvas.drawLine(x1, y1, x2, y2, linePaint)
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, r: Float, color: Int) {
        paint.color = color
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, r, paint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun primaryFor(key: String): Int = when (key.lowercase()) {
        "sensitivity", "touch" -> Color.rgb(75, 199, 238)
        "nexus" -> Color.rgb(177, 137, 255)
        "macro" -> Color.rgb(255, 131, 109)
        "crosshair", "aim" -> Color.rgb(255, 95, 104)
        "net", "network" -> Color.rgb(61, 203, 190)
        "monitor" -> Color.rgb(83, 211, 177)
        "thermal", "device", "ram" -> Color.rgb(255, 157, 83)
        "stopwatch" -> Color.rgb(255, 184, 77)
        "moon" -> Color.rgb(159, 156, 255)
        "sun" -> Color.rgb(255, 199, 72)
        "display" -> Color.rgb(83, 191, 245)
        "rotate", "refresh" -> Color.rgb(93, 207, 149)
        "wrench", "tools" -> Color.rgb(109, 172, 230)
        "info", "support" -> Color.rgb(112, 190, 255)
        "gear" -> Color.rgb(214, 184, 111)
        "music" -> Color.rgb(201, 143, 255)
        "palette" -> Color.rgb(255, 133, 171)
        "volume" -> Color.rgb(106, 184, 255)
        "layers" -> Color.rgb(139, 172, 255)
        "activity" -> Color.rgb(91, 224, 166)
        "bell" -> Color.rgb(255, 183, 94)
        "sliders" -> Color.rgb(92, 204, 213)
        "ambient" -> Color.rgb(156, 153, 255)
        else -> Color.rgb(175, 190, 207)
    }

    private fun secondaryFor(key: String): Int = when (key.lowercase()) {
        "sensitivity", "touch" -> Color.rgb(255, 190, 94)
        "nexus" -> Color.rgb(77, 211, 232)
        "macro" -> Color.rgb(255, 198, 83)
        "crosshair", "aim" -> Color.rgb(255, 194, 100)
        "net", "network" -> Color.rgb(113, 233, 199)
        "monitor", "display" -> Color.rgb(132, 242, 222)
        "thermal", "device", "ram" -> Color.rgb(255, 214, 121)
        "stopwatch" -> Color.rgb(255, 223, 124)
        "moon" -> Color.rgb(255, 216, 133)
        "sun" -> Color.rgb(255, 239, 154)
        "rotate", "refresh" -> Color.rgb(119, 233, 193)
        "wrench", "tools" -> Color.rgb(255, 203, 103)
        "info", "support" -> Color.rgb(179, 226, 255)
        "gear" -> Color.rgb(255, 223, 151)
        "music" -> Color.rgb(255, 169, 216)
        "palette" -> Color.rgb(255, 213, 115)
        "volume" -> Color.rgb(151, 225, 255)
        "layers" -> Color.rgb(104, 213, 230)
        "activity" -> Color.rgb(255, 193, 105)
        "bell" -> Color.rgb(255, 222, 139)
        "sliders" -> Color.rgb(180, 247, 224)
        "ambient" -> Color.rgb(105, 214, 242)
        else -> Color.rgb(222, 232, 244)
    }
}
