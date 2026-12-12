package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.min

/** A dedicated, responsive portrait backdrop for Permission Gate. */
internal class PermissionGateBackgroundView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun dp(v: Float) = v * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(0xFF030305.toInt(), 0xFF10070C.toInt(), 0xFF050507.toInt()),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val cx = w * 0.5f
        val cy = h * 0.255f
        val r = min(w * 0.34f, h * 0.15f)
        paint.shader = RadialGradient(cx, cy, maxOf(w, h) * 0.78f,
            intArrayOf(0x00000000, 0x66000000, 0xD9000000.toInt()),
            floatArrayOf(0f, 0.63f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val trace = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.3f)
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.MITER
            color = 0x77343842
        }
        val rails = listOf(
            Path().apply { moveTo(0f,h*.16f); lineTo(w*.2f,h*.16f); lineTo(w*.29f,h*.21f); lineTo(cx-w*.2f,h*.21f) },
            Path().apply { moveTo(w,h*.13f); lineTo(w*.82f,h*.13f); lineTo(w*.72f,h*.19f); lineTo(cx+w*.22f,h*.19f) },
            Path().apply { moveTo(0f,cy); lineTo(w*.13f,cy); lineTo(w*.19f,cy+h*.035f); lineTo(cx-w*.29f,cy+h*.035f) },
            Path().apply { moveTo(w,cy+h*.02f); lineTo(w*.86f,cy+h*.02f); lineTo(w*.8f,cy+h*.06f); lineTo(cx+w*.28f,cy+h*.06f) }
        )
        rails.forEach { canvas.drawPath(it, trace) }
        trace.color = 0x88B51A37.toInt()
        trace.strokeWidth = dp(1.6f)
        val redRails = Path().apply {
            moveTo(0f,cy+h*.035f); lineTo(w*.19f,cy+h*.035f)
            moveTo(w,cy+h*.06f); lineTo(w*.8f,cy+h*.06f)
        }
        canvas.drawPath(redRails, trace)

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx,cy,r*2.55f,
            intArrayOf(0x66F20B3F,0x24C90A32,0x00000000),
            floatArrayOf(0f,.46f,1f),Shader.TileMode.CLAMP)
        canvas.drawCircle(cx,cy,r*2.55f,paint)
        paint.shader = null

        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style=Paint.Style.STROKE
            strokeCap=Paint.Cap.SQUARE
        }
        listOf(
            Triple(1.95f,0x593A3A43,1.2f),
            Triple(1.72f,0xA02F3038.toInt(),2.3f),
            Triple(1.42f,0xB74C4D56.toInt(),3.8f),
            Triple(1.18f,0xA02D2E36.toInt(),1.5f)
        ).forEach { (scale,color,stroke) ->
            ring.color=color; ring.strokeWidth=dp(stroke); canvas.drawCircle(cx,cy,r*scale,ring)
        }
        ring.color=0xCCFF244F.toInt(); ring.strokeWidth=dp(2.1f)
        canvas.drawArc(RectF(cx-r*1.86f,cy-r*1.86f,cx+r*1.86f,cy+r*1.86f),214f,72f,false,ring)
        ring.color=0x99FF405F.toInt(); ring.strokeWidth=dp(1.45f)
        val inner=RectF(cx-r*1.56f,cy-r*1.56f,cx+r*1.56f,cy+r*1.56f)
        canvas.drawArc(inner,34f,46f,false,ring)
        canvas.drawArc(inner,145f,38f,false,ring)

        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(cx-r*.23f,cy-r*.27f,r*1.24f,
            intArrayOf(0xFF24242B.toInt(),0xFF130B11.toInt(),0xFF020204.toInt()),
            floatArrayOf(0f,.54f,1f),Shader.TileMode.CLAMP)
        canvas.drawCircle(cx,cy,r*.88f,paint)
        paint.shader=null
        paint.style=Paint.Style.STROKE; paint.strokeWidth=dp(2.3f); paint.color=0xD9FF244D.toInt()
        canvas.drawCircle(cx,cy,r*.88f,paint)

        // Wireframe cube and two energy nodes are unique to this permission screen.
        val topX=cx; val topY=cy-r*.54f
        val leftX=cx-r*.60f; val rightX=cx+r*.60f
        val sideY=cy-r*.20f; val midY=cy+r*.14f
        val bottomY=cy+r*.48f
        val cube=Path().apply {
            moveTo(topX,topY); lineTo(rightX,sideY); lineTo(cx,midY); lineTo(leftX,sideY); close()
            moveTo(leftX,sideY); lineTo(leftX,bottomY); lineTo(cx,midY)
            lineTo(rightX,bottomY); lineTo(rightX,sideY)
            moveTo(cx,midY); lineTo(cx,cy+r*.79f)
        }
        ring.color=0xD9FF3B61.toInt(); ring.strokeWidth=dp(2f); ring.strokeJoin=Paint.Join.ROUND
        canvas.drawPath(cube,ring)
        paint.style=Paint.Style.FILL; paint.color=0xFFFFB447.toInt()
        canvas.drawCircle(cx,topY,dp(3.8f),paint); canvas.drawCircle(cx,cy+r*.79f,dp(3.8f),paint)

        // Dark, low-contrast rails keep the lower permission area calm and legible.
        paint.style=Paint.Style.STROKE; paint.strokeWidth=dp(1f); paint.color=0x492F333B
        val lower=Path().apply {
            moveTo(0f,h*.55f); lineTo(w*.18f,h*.55f); lineTo(w*.25f,h*.60f)
            moveTo(w,h*.58f); lineTo(w*.78f,h*.58f); lineTo(w*.72f,h*.62f)
            moveTo(0f,h*.88f); lineTo(w*.16f,h*.88f); lineTo(w*.21f,h*.84f)
            moveTo(w,h*.91f); lineTo(w*.82f,h*.91f); lineTo(w*.76f,h*.86f)
        }
        canvas.drawPath(lower,paint)
    }
}
