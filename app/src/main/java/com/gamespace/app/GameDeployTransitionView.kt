package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Six-second, fully drawn game-entry sequence; does not depend on a video decoder. */
class GameDeployTransitionView(context: Context, private val gameName: String) : View(context) {
    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private val density = resources.displayMetrics.density
    private val accent = GameSuiteTheme.color(context)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * density }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); textSize = 27f * density
    }
    private val subtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD); textSize = 9f * density
    }
    private val game = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD6DCE6.toInt(); textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); textSize = 13f * density
    }
    private val tiny = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9CA8B9.toInt(); textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); textSize = 7.5f * density
    }
    // Reuse draw objects: allocating dozens of Paint instances per frame creates avoidable GC.
    private val particlePaints = Array(32) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val cornerPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = progress
        val cx = w * 0.5f
        val cy = h * 0.5f
        val side = min(w, h)
        val fadeIn = (p / 0.08f).coerceIn(0f, 1f)
        val fadeOut = if (p > 0.88f) ((1f - p) / 0.12f).coerceIn(0f, 1f) else 1f
        val alpha = (255f * fadeIn * fadeOut).toInt()

        fill.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(0xFF070A13.toInt(), 0xFF101523.toInt(), 0xFF080A11.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        line.color = 0x225D718D
        line.strokeWidth = 1f * density
        val grid = 38f * density
        var x = (w % grid) * 0.5f
        while (x < w) { canvas.drawLine(x, 0f, x, h, line); x += grid }
        var y = (h % grid) * 0.5f
        while (y < h) { canvas.drawLine(0f, y, w, y, line); y += grid }

        val radius = side * (0.12f + 0.13f * p)
        val rotation = p * 420f
        line.color = accent
        line.alpha = (alpha * 0.72f).toInt()
        line.strokeWidth = 2.2f * density
        line.setShadowLayer(15f * density, 0f, 0f, accent)
        canvas.drawCircle(cx, cy, radius, line)
        line.clearShadowLayer()
        line.alpha = (alpha * 0.32f).toInt()
        line.strokeWidth = 1f * density
        canvas.drawCircle(cx, cy, radius * 1.25f, line)
        canvas.drawCircle(cx, cy, radius * 1.55f, line)

        val rect = RectF(cx - radius * 1.55f, cy - radius * 1.55f, cx + radius * 1.55f, cy + radius * 1.55f)
        line.alpha = alpha
        line.strokeWidth = 4f * density
        canvas.drawArc(rect, rotation, 225f, false, line)
        line.color = 0xFF6C9BFF.toInt()
        line.alpha = (alpha * 0.82f).toInt()
        canvas.drawArc(rect, rotation + 180f, 115f, false, line)

        for (index in 0 until 32) {
            val seed = index * 2.39996f
            val orbit = radius * (1.25f + (index % 4) * 0.18f)
            val angle = seed + Math.toRadians(rotation.toDouble()).toFloat()
            val px = cx + cos(angle) * orbit
            val py = cy + sin(angle) * orbit
            val particle = particlePaints[index]
            particle.color = if (index % 3 == 0) 0xFF79C9FF.toInt() else accent
            particle.alpha = (alpha * (0.25f + (index % 5) * 0.12f)).toInt()
            canvas.drawCircle(px, py, (1.1f + (index % 3) * 0.6f) * density, particle)
        }

        val scanY = h * (0.18f + 0.64f * p)
        line.color = accent
        line.alpha = (alpha * 0.42f).toInt()
        line.strokeWidth = 1.3f * density
        canvas.drawLine(w * 0.12f, scanY, w * 0.88f, scanY, line)

        title.alpha = alpha
        subtitle.alpha = alpha
        game.alpha = alpha
        tiny.alpha = (alpha * 0.75f).toInt()
        val textY = cy + side * 0.24f
        canvas.drawText("GAME SUITE", cx, textY - 23f * density, title)
        val phase = when {
            p < 0.18f -> "ESTABLISHING SESSION LINK"
            p < 0.43f -> "LOADING GAME PROFILE"
            p < 0.68f -> "SYNCING PERFORMANCE CONTROLS"
            p < 0.9f -> "PREPARING GAME ENVIRONMENT"
            else -> "READY TO DEPLOY"
        }
        canvas.drawText(phase, cx, textY, subtitle)
        canvas.drawText(gameName.take(48), cx, textY + 23f * density, game)
        val barWidth = side * 0.42f
        val barTop = textY + 43f * density
        line.color = 0x553D4655
        line.strokeWidth = 3f * density
        canvas.drawLine(cx - barWidth / 2, barTop, cx + barWidth / 2, barTop, line)
        line.color = accent
        line.strokeWidth = 3f * density
        canvas.drawLine(cx - barWidth / 2, barTop, cx - barWidth / 2 + barWidth * p, barTop, line)
        canvas.drawText("SYSTEM PREPARATION  ·  ${(p * 100f).toInt()}%", cx, barTop + 20f * density, tiny)

        line.alpha = alpha
        line.strokeWidth = 2f * density
        val inset = 26f * density
        val corner = 19f * density
        cornerPath.reset()
        cornerPath.moveTo(inset, inset + corner); cornerPath.lineTo(inset, inset); cornerPath.lineTo(inset + corner, inset)
        cornerPath.moveTo(w - inset - corner, inset); cornerPath.lineTo(w - inset, inset); cornerPath.lineTo(w - inset, inset + corner)
        cornerPath.moveTo(inset, h - inset - corner); cornerPath.lineTo(inset, h - inset); cornerPath.lineTo(inset + corner, h - inset)
        cornerPath.moveTo(w - inset - corner, h - inset); cornerPath.lineTo(w - inset, h - inset); cornerPath.lineTo(w - inset, h - inset - corner)
        canvas.drawPath(cornerPath, line)
        if (isAttachedToWindow && p < 1f) postInvalidateOnAnimation()
    }
}
