package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Static 3D plasma cube with moving AI scan overlays.
 * The cube is deliberately fixed; only scan beams, energy particles and HUD markers move.
 */
class CubeReactorScanView(
    context: Context,
    private val subject: String,
    private val heading: String
) : View(context) {
    companion object {
        const val DURATION_MS = 4_000L
    }

    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = progress
        val base = min(w, h)
        val cx = w * 0.5f
        val cy = h * 0.465f
        val coreSize = base * 0.142f

        fill.shader = RadialGradient(
            cx, cy, base * 0.92f,
            intArrayOf(0xFF210610.toInt(), 0xFF0C070D.toInt(), Color.BLACK),
            floatArrayOf(0f, 0.54f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        stroke.strokeWidth = dp(0.55f)
        stroke.color = 0x1EFD476B
        var gx = 0f
        while (gx <= w) {
            canvas.drawLine(gx, 0f, gx, h, stroke)
            gx += dp(42f)
        }
        var gy = 0f
        while (gy <= h) {
            canvas.drawLine(0f, gy, w, gy, stroke)
            gy += dp(42f)
        }
        drawBrackets(canvas, w, h, p)
        drawHudText(canvas, w, h, p, cx)

        rect.set(cx - base * 0.285f, cy - base * 0.285f, cx + base * 0.285f, cy + base * 0.285f)
        stroke.strokeWidth = dp(0.8f)
        stroke.color = 0x665D202D
        canvas.drawCircle(cx, cy, base * 0.285f, stroke)
        stroke.strokeWidth = dp(2.0f)
        stroke.color = 0xDFFF3D61.toInt()
        canvas.drawArc(rect, -90f + p * 300f, 92f, false, stroke)
        stroke.strokeWidth = dp(1.0f)
        stroke.color = 0x997A2539.toInt()
        canvas.drawArc(rect, 95f + p * 180f, 42f, false, stroke)
        stroke.color = 0x88FFC45E.toInt()
        canvas.drawArc(rect, 255f - p * 210f, 27f, false, stroke)

        drawPlasmaCube(canvas, cx, cy, coreSize, p)

        val scanY = cy - coreSize * 1.25f + coreSize * 2.5f * p
        fill.shader = android.graphics.LinearGradient(
            0f, scanY - dp(15f), 0f, scanY + dp(15f),
            intArrayOf(Color.TRANSPARENT, 0x66FF3159.toInt(), 0xAAFFC4D0.toInt(), 0x66FF3159.toInt(), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(cx - coreSize * 1.35f, scanY - dp(15f), cx + coreSize * 1.35f, scanY + dp(15f), fill)
        fill.shader = null
        stroke.strokeWidth = dp(1f)
        stroke.color = 0xCCFF6A83.toInt()
        canvas.drawLine(cx - coreSize * 1.23f, scanY, cx + coreSize * 1.23f, scanY, stroke)
        drawProgress(canvas, w, h, p)
    }

    private fun drawPlasmaCube(canvas: Canvas, cx: Float, cy: Float, size: Float, p: Float) {
        val top = Path().apply {
            moveTo(cx, cy - size)
            lineTo(cx + size, cy - size * 0.50f)
            lineTo(cx, cy)
            lineTo(cx - size, cy - size * 0.50f)
            close()
        }
        val left = Path().apply {
            moveTo(cx - size, cy - size * 0.50f)
            lineTo(cx, cy)
            lineTo(cx, cy + size)
            lineTo(cx - size, cy + size * 0.50f)
            close()
        }
        val right = Path().apply {
            moveTo(cx + size, cy - size * 0.50f)
            lineTo(cx, cy)
            lineTo(cx, cy + size)
            lineTo(cx + size, cy + size * 0.50f)
            close()
        }

        fill.shader = RadialGradient(cx, cy, size * 2.15f,
            intArrayOf(0xA8FF163F.toInt(), 0x44FF1035, Color.TRANSPARENT),
            floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, size * 2.15f, fill)
        fill.shader = null

        fill.color = Color.argb((35 + p * 50).toInt(), 150, 9, 28)
        canvas.drawPath(top, fill)
        fill.color = Color.argb((55 + p * 95).toInt(), 255, 28, 62)
        canvas.drawPath(left, fill)
        fill.color = Color.argb((45 + p * 105).toInt(), 184, 8, 34)
        canvas.drawPath(right, fill)

        stroke.strokeWidth = dp(5.0f)
        stroke.color = Color.argb((35 + p * 75).toInt(), 255, 34, 70)
        canvas.drawPath(top, stroke)
        canvas.drawPath(left, stroke)
        canvas.drawPath(right, stroke)
        stroke.strokeWidth = dp(1.65f)
        stroke.color = Color.argb((120 + p * 130).toInt(), 255, 66, 96)
        canvas.drawPath(top, stroke)
        canvas.drawPath(left, stroke)
        canvas.drawPath(right, stroke)

        val inner = size * 0.43f
        val coreTop = Path().apply {
            moveTo(cx, cy - inner * 0.78f)
            lineTo(cx + inner * 0.82f, cy - inner * 0.38f)
            lineTo(cx, cy)
            lineTo(cx - inner * 0.82f, cy - inner * 0.38f)
            close()
        }
        val coreLeft = Path().apply {
            moveTo(cx - inner * 0.82f, cy - inner * 0.38f)
            lineTo(cx, cy)
            lineTo(cx, cy + inner * 0.78f)
            lineTo(cx - inner * 0.82f, cy + inner * 0.38f)
            close()
        }
        val coreRight = Path().apply {
            moveTo(cx + inner * 0.82f, cy - inner * 0.38f)
            lineTo(cx, cy)
            lineTo(cx, cy + inner * 0.78f)
            lineTo(cx + inner * 0.82f, cy + inner * 0.38f)
            close()
        }
        fill.color = 0xFFFFB0BC.toInt()
        canvas.drawPath(coreTop, fill)
        fill.color = 0xFFFF355B.toInt()
        canvas.drawPath(coreLeft, fill)
        fill.color = 0xFFB9002A.toInt()
        canvas.drawPath(coreRight, fill)
        fill.shader = RadialGradient(cx, cy, inner * 0.75f,
            intArrayOf(0xDDFFF1F3.toInt(), 0x55FF204B, Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, inner * 0.76f, fill)
        fill.shader = null

        for (i in 0 until 12) {
            val angle = (i * 30f + p * 290f) * Math.PI.toFloat() / 180f
            val radius = size * (0.72f + (i % 3) * 0.10f)
            val x = cx + cos(angle) * radius
            val y = cy + sin(angle) * radius * 0.55f
            fill.color = if (i % 3 == 0) 0xFFFFC65A.toInt() else 0xFFFF6681.toInt()
            canvas.drawCircle(x, y, dp(if (i % 3 == 0) 2.0f else 1.25f), fill)
            stroke.strokeWidth = dp(0.8f)
            stroke.color = 0x66FF5070
            canvas.drawLine(cx, cy, x, y, stroke)
        }
        fill.color = Color.WHITE
        canvas.drawCircle(cx, cy, dp(2.5f), fill)
    }

    private fun drawBrackets(canvas: Canvas, w: Float, h: Float, p: Float) {
        stroke.strokeWidth = dp(2.0f)
        stroke.color = 0xDFFFBE4C.toInt()
        val inset = dp(24f)
        val len = dp(30f)
        val corners = arrayOf(
            floatArrayOf(inset, inset, 1f, 1f),
            floatArrayOf(w - inset, inset, -1f, 1f),
            floatArrayOf(inset, h - inset, 1f, -1f),
            floatArrayOf(w - inset, h - inset, -1f, -1f)
        )
        for (corner in corners) {
            val x = corner[0]; val y = corner[1]
            val sx = corner[2]; val sy = corner[3]
            canvas.drawLine(x, y, x + sx * len, y, stroke)
            canvas.drawLine(x, y, x, y + sy * len, stroke)
        }
        stroke.strokeWidth = dp(1f)
        stroke.color = Color.argb((75 + p * 120).toInt(), 255, 48, 80)
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, dp(10f), dp(10f), stroke)
    }

    private fun drawHudText(canvas: Canvas, w: Float, h: Float, p: Float, cx: Float) {
        text.color = 0xFFFF647E.toInt()
        text.textSize = dp(9.0f)
        canvas.drawText("CUBEREACTOR  /  AI SYSTEM", cx, dp(31f), text)
        text.color = 0xFFB3BAC5.toInt()
        text.textSize = dp(7.5f)
        canvas.drawText(heading.uppercase(), cx, dp(45f), text)
        text.color = Color.WHITE
        text.textSize = dp(15.5f)
        canvas.drawText(subject.take(34), cx, h - dp(48f), text)
        text.color = 0xFFFFC45E.toInt()
        text.textSize = dp(7.5f)
        val status = when {
            p < 0.18f -> "ACQUIRING TARGET  /  INITIALIZING"
            p < 0.43f -> "AI SCAN  /  MAPPING GAME PROFILE"
            p < 0.72f -> "SYNCHRONIZING REACTOR ENERGY GRID"
            else -> "SYSTEM ACTIVE  /  DEPLOYMENT READY"
        }
        canvas.drawText(status, cx, h - dp(31f), text)
        text.color = 0xFF808A98.toInt()
        text.textSize = dp(6.5f)
        canvas.drawText("SECURE LINK  •  NEURAL INTERFACE  •  CUBE CORE", cx, h - dp(15f), text)
    }

    private fun drawProgress(canvas: Canvas, w: Float, h: Float, p: Float) {
        val y = h - dp(8f)
        stroke.strokeWidth = dp(2f)
        stroke.color = 0x663D2530
        canvas.drawLine(w * 0.28f, y, w * 0.72f, y, stroke)
        stroke.strokeWidth = dp(2.4f)
        stroke.color = 0xFFFF365E.toInt()
        canvas.drawLine(w * 0.28f, y, w * (0.28f + 0.44f * p), y, stroke)
    }

    private fun dp(value: Float): Float = value * density
}
