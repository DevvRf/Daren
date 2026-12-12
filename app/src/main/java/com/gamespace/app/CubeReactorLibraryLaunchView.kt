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
import kotlin.math.min

/** Three-second Home Library handoff. The plasma cube stays stationary while its core charges. */
class CubeReactorLibraryLaunchView(context: Context, private val gameTitle: String) : View(context) {
    companion object { const val DURATION_MS = 3_000L }

    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val bounds = RectF()

    init { isClickable = true; isFocusable = true }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = progress
        val base = min(w, h)
        val cx = w * .5f
        val cy = h * .46f
        val size = base * .135f

        fill.shader = RadialGradient(cx, cy, base * .88f,
            intArrayOf(0xFF310A19.toInt(), 0xFF10070D.toInt(), Color.BLACK),
            floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        line.strokeWidth = dp(.55f)
        line.color = 0x24FF315B
        var gx = 0f
        while (gx < w) { canvas.drawLine(gx, 0f, gx, h, line); gx += dp(38f) }
        var gy = 0f
        while (gy < h) { canvas.drawLine(0f, gy, w, gy, line); gy += dp(38f) }

        drawFrame(canvas, w, h)
        bounds.set(cx - base * .285f, cy - base * .285f, cx + base * .285f, cy + base * .285f)
        line.strokeWidth = dp(1f)
        line.color = 0x665B1B2D
        canvas.drawCircle(cx, cy, base * .285f, line)
        line.strokeWidth = dp(2.2f)
        line.color = 0xFFFF355D.toInt()
        canvas.drawArc(bounds, -90f, 360f * p, false, line)
        line.strokeWidth = dp(1f)
        line.color = 0x99FFC45E.toInt()
        canvas.drawArc(bounds, 218f, 34f * p, false, line)

        drawCube(canvas, cx, cy, size, p)
        val beamY = cy - size * 1.2f + size * 2.4f * p
        fill.shader = android.graphics.LinearGradient(0f, beamY - dp(14f), 0f, beamY + dp(14f),
            intArrayOf(Color.TRANSPARENT, 0x55FF315B, 0xAAFFD0D9.toInt(), 0x55FF315B, Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(cx - size * 1.35f, beamY - dp(14f), cx + size * 1.35f, beamY + dp(14f), fill)
        fill.shader = null

        text.color = 0xFFFF718B.toInt()
        text.textSize = dp(9f)
        canvas.drawText("CUBEREACTOR  /  GAME LIBRARY", cx, dp(36f), text)
        text.color = Color.WHITE
        text.textSize = dp(16f)
        canvas.drawText(gameTitle.take(30), cx, h - dp(58f), text)
        text.color = 0xFFFFC45E.toInt()
        text.textSize = dp(8f)
        val phase = when {
            p < .24f -> "INITIALIZING SESSION CORE"
            p < .52f -> "CHARGING PLASMA REACTOR"
            p < .82f -> "SYNCHRONIZING GAME PROFILE"
            else -> "SESSION READY  /  DEPLOYING"
        }
        canvas.drawText(phase, cx, h - dp(38f), text)
        text.color = 0xFF89919E.toInt()
        text.textSize = dp(6.5f)
        canvas.drawText("SECURE GAME HANDOFF  ·  CUBE CORE ONLINE", cx, h - dp(18f), text)
        line.strokeWidth = dp(2.4f)
        line.color = 0x66442130
        canvas.drawLine(w * .30f, h - dp(7f), w * .70f, h - dp(7f), line)
        line.color = 0xFFFF365E.toInt()
        canvas.drawLine(w * .30f, h - dp(7f), w * (.30f + .40f * p), h - dp(7f), line)
    }

    private fun drawCube(canvas: Canvas, cx: Float, cy: Float, s: Float, p: Float) {
        val top = Path().apply {
            moveTo(cx, cy - s); lineTo(cx + s, cy - s * .5f); lineTo(cx, cy); lineTo(cx - s, cy - s * .5f); close()
        }
        val left = Path().apply {
            moveTo(cx - s, cy - s * .5f); lineTo(cx, cy); lineTo(cx, cy + s); lineTo(cx - s, cy + s * .5f); close()
        }
        val right = Path().apply {
            moveTo(cx + s, cy - s * .5f); lineTo(cx, cy); lineTo(cx, cy + s); lineTo(cx + s, cy + s * .5f); close()
        }
        fill.shader = RadialGradient(cx, cy, s * 2.2f,
            intArrayOf(Color.argb((75 + p * 85).toInt(), 255, 18, 58), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, s * 2.2f, fill)
        fill.shader = null
        fill.color = Color.argb((35 + p * 55).toInt(), 255, 62, 88); canvas.drawPath(top, fill)
        fill.color = Color.argb((50 + p * 95).toInt(), 255, 20, 56); canvas.drawPath(left, fill)
        fill.color = Color.argb((45 + p * 90).toInt(), 158, 7, 35); canvas.drawPath(right, fill)
        line.strokeWidth = dp(5f)
        line.color = Color.argb((45 + p * 70).toInt(), 255, 30, 67)
        canvas.drawPath(top, line); canvas.drawPath(left, line); canvas.drawPath(right, line)
        line.strokeWidth = dp(1.7f)
        line.color = 0xFFFF6682.toInt()
        canvas.drawPath(top, line); canvas.drawPath(left, line); canvas.drawPath(right, line)

        val inner = s * (.25f + .20f * p)
        fill.shader = RadialGradient(cx, cy, inner * 1.8f,
            intArrayOf(0xFFFFF2F4.toInt(), 0xFFFF3159.toInt(), Color.TRANSPARENT),
            floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, inner * 1.8f, fill)
        fill.shader = null
        fill.color = Color.WHITE
        canvas.drawCircle(cx, cy, dp(2.6f), fill)
        // Fine energy rays charge outward; cube geometry itself never rotates.
        line.strokeWidth = dp(.8f)
        line.color = Color.argb((35 + p * 95).toInt(), 255, 82, 111)
        for (i in 0 until 8) {
            val angle = i * Math.PI / 4.0
            val x = cx + kotlin.math.cos(angle).toFloat() * s * 1.42f
            val y = cy + kotlin.math.sin(angle).toFloat() * s * 1.12f
            canvas.drawLine(cx, cy, x, y, line)
        }
    }

    private fun drawFrame(canvas: Canvas, w: Float, h: Float) {
        val inset = dp(23f)
        val len = dp(28f)
        line.strokeWidth = dp(2f)
        line.color = 0xDDFFC45E.toInt()
        val corners = arrayOf(
            floatArrayOf(inset, inset, 1f, 1f),
            floatArrayOf(w - inset, inset, -1f, 1f),
            floatArrayOf(inset, h - inset, 1f, -1f),
            floatArrayOf(w - inset, h - inset, -1f, -1f)
        )
        corners.forEach { c ->
            canvas.drawLine(c[0], c[1], c[0] + c[2] * len, c[1], line)
            canvas.drawLine(c[0], c[1], c[0], c[1] + c[3] * len, line)
        }
    }

    private fun dp(value: Float) = value * density
}
