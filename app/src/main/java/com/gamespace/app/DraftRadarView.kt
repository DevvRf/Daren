package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Six-axis hero readout: durability, damage, CC, mobility, utility, difficulty. */
class DraftRadarView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val labels = listOf("DURABLE", "DAMAGE", "CC", "MOBILITY", "UTILITY", "DIFFICULTY")
    private val values = FloatArray(6)
    private var selectedName = "SELECT A HERO"
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1f); color = 0x405E7188 }
    private val dataPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0x55FF1744 }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f); color = 0xFFFF1744.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(9f); color = 0xFFB9C3D2.toInt(); textAlign = Paint.Align.CENTER }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(12f); color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) }

    fun setHero(hero: DraftHero?) {
        if (hero == null) {
            selectedName = "SELECT A HERO"
            values.fill(0f)
        } else {
            selectedName = hero.name.uppercase()
            values[0] = hero.durability.toFloat()
            values[1] = hero.damage.toFloat()
            values[2] = hero.crowdControl.toFloat()
            values[3] = hero.mobility.toFloat()
            values[4] = hero.utility.toFloat()
            values[5] = hero.difficulty.toFloat()
        }
        val accent = GameSuiteTheme.color(context)
        linePaint.color = accent
        dataPaint.color = Color.argb(62, Color.red(accent), Color.green(accent), Color.blue(accent))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f + dp(5f)
        val radius = (minOf(width, height) / 2f - dp(39f)).coerceAtLeast(dp(48f))
        canvas.drawText(selectedName, cx, dp(16f), titlePaint)
        for (ring in 1..5) {
            val r = radius * ring / 5f
            val path = Path()
            for (i in 0 until 6) {
                val angle = Math.toRadians((-90.0 + i * 60.0))
                val x = cx + cos(angle).toFloat() * r
                val y = cy + sin(angle).toFloat() * r
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            canvas.drawPath(path, gridPaint)
        }
        val dataPath = Path()
        for (i in 0 until 6) {
            val angle = Math.toRadians((-90.0 + i * 60.0))
            val r = radius * values[i].coerceIn(0f,100f) / 100f
            val x = cx + cos(angle).toFloat() * r
            val y = cy + sin(angle).toFloat() * r
            if (i == 0) dataPath.moveTo(x, y) else dataPath.lineTo(x, y)
            canvas.drawLine(cx, cy, cx + cos(angle).toFloat() * radius, cy + sin(angle).toFloat() * radius, gridPaint)
            val labelX = cx + cos(angle).toFloat() * (radius + dp(22f))
            val labelY = cy + sin(angle).toFloat() * (radius + dp(22f)) + dp(3f)
            canvas.drawText(labels[i], labelX, labelY, textPaint)
        }
        dataPath.close()
        if (values.any { it > 0f }) {
            canvas.drawPath(dataPath, dataPaint)
            canvas.drawPath(dataPath, linePaint)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
