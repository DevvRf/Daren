package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Small ship-hangar insignia for the Add Game screen. */
class AddGameHeroView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.72f; val cy = h * 0.50f; val size = h * 0.34f
        paint.shader = RadialGradient(cx, cy, size * 2.8f,
            intArrayOf(0x66FF315A, 0x22BD153B, 0x00BD153B), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, size * 2.8f, paint); paint.shader = null
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1f); paint.color = 0x66FF4569
        canvas.drawOval(cx - size * 2.1f, cy - size * 0.52f, cx + size * 2.1f, cy + size * 0.52f, paint)
        paint.color = 0x33D8224B; canvas.drawOval(cx - size * 2.5f, cy - size * 0.72f, cx + size * 2.5f, cy + size * 0.72f, paint)
        paint.style = Paint.Style.FILL
        path.reset(); path.moveTo(cx + size * 1.5f, cy); path.lineTo(cx - size * 0.65f, cy - size * 0.42f)
        path.lineTo(cx - size * 0.34f, cy); path.lineTo(cx - size * 0.65f, cy + size * 0.42f); path.close()
        paint.color = 0xFFFFE7EC.toInt(); canvas.drawPath(path, paint)
        paint.color = 0xFFFF375F.toInt(); canvas.drawCircle(cx - size * 0.1f, cy, size * 0.13f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1.4f); paint.color = 0x88FF607B.toInt()
        canvas.drawLine(cx - size * 0.65f, cy, cx - size * 2.15f, cy, paint)
        paint.style = Paint.Style.FILL
        for (i in 0 until 18) {
            val angle = i * PI.toFloat() * 2f / 18f
            val r = size * (2.25f + (i % 3) * 0.16f)
            paint.color = if (i % 4 == 0) 0xAAFFE4EA.toInt() else 0x667E2338
            canvas.drawCircle(cx + cos(angle) * r, cy + sin(angle) * r * 0.45f, dp(if (i % 4 == 0) 1.5f else 0.8f), paint)
        }
    }
    private fun dp(v: Float) = v * resources.displayMetrics.density
}
