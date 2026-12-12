package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import kotlin.math.min

/** Full-screen CubeReactor reactor sequence shown while a game card is deploying. */
class GameDeployTransitionView(context: Context, private val gameName: String) : View(context) {
    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private val renderer = ArkCubeReactorRenderer(context)
    private val density = resources.displayMetrics.density
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        textSize = 25f * density
    }
    private val subtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF5C78.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textSize = 9f * density
    }
    private val tiny = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB5BDC8.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 7.5f * density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = progress
        renderer.draw(canvas, w, h,
            (p / .72f).coerceIn(0f, 1f),
            ((p - .63f) / .37f).coerceIn(0f, 1f),
            (p * 1.35f) % 1f
        )

        val fade = when {
            p < .035f -> p / .035f
            p > .92f -> (1f - p) / .08f
            else -> 1f
        }.coerceIn(0f, 1f)
        title.alpha = (255f * fade).toInt()
        subtitle.alpha = (245f * fade).toInt()
        tiny.alpha = (220f * fade).toInt()
        val cx = w * .5f
        val base = min(w, h)
        val textY = h * .79f
        canvas.drawText("CUBEREACTOR  /  GAME DEPLOYMENT", cx, textY - 30f * density, subtitle)
        canvas.drawText(gameName.take(48), cx, textY, title)
        val stage = when {
            p < .18f -> "LOCKING GAME PROFILE"
            p < .43f -> "CHARGING REACTOR CORE"
            p < .69f -> "SYNCHRONIZING ENERGY GRID"
            p < .91f -> "FULL POWER  /  DEPLOYING"
            else -> "READY"
        }
        canvas.drawText(stage, cx, textY + 23f * density, tiny)
        val barWidth = base * .30f
        val barY = textY + 43f * density
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x77545C67
            strokeWidth = 2.4f * density
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(cx - barWidth, barY, cx + barWidth, barY, track)
        track.color = 0xFFFF345D.toInt()
        track.strokeWidth = 3f * density
        canvas.drawLine(cx - barWidth, barY, cx - barWidth + barWidth * 2f * p, barY, track)
        if (isAttachedToWindow && p < 1f) postInvalidateOnAnimation()
    }
}
