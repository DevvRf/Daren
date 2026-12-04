package com.gamespace.app

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Shared Activity shell: every Game Suite screen receives the same animated space/ROG background. */
abstract class GameSuiteActivity : AppCompatActivity() {
    /** Set false only for a screen that intentionally keeps its own visual environment (Game Lab). */
    protected open val repeatAmbientBackground: Boolean = true
    private var wrappedContent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.post { applyImmersiveFullscreen() }
    }

    /** Keep every Game Suite Activity immersive; bars are transiently revealed by swipe. */
    private fun applyImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** One shared background layer, inserted beneath the existing interactive screen content. */
    override fun onContentChanged() {
        super.onContentChanged()
        if (!repeatAmbientBackground || wrappedContent) return
        val content = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (content.childCount != 1) return
        val original = content.getChildAt(0) as? ViewGroup ?: return

        val originalBackground = original.background
        original.background = null
        content.removeView(original)

        val shell = FrameLayout(this).apply {
            background = originalBackground
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        shell.addView(
            SpaceRogBackgroundView(this),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        shell.addView(
            original,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        content.addView(shell)
        wrappedContent = true
    }
}

/**
 * Native, reusable animated background. It uses Canvas primitives instead of image assets so the
 * same scene scales cleanly across every Activity, stays sharp, and has no external asset dependency.
 */
private class SpaceRogBackgroundView(context: android.content.Context) : View(context) {
    private data class Star(
        val x: Float,
        val y: Float,
        val radius: Float,
        val depth: Float,
        val phase: Float,
        val drift: Float
    )

    private data class Shot(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val offset: Float
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcBounds = RectF()
    private var centerNebula: Shader? = null
    private var lowerNebula: Shader? = null
    private var upperNebula: Shader? = null
    private val random = Random(0x58524F47)
    private val stars = List(112) {
        Star(
            x = random.nextFloat(),
            y = random.nextFloat(),
            radius = 0.45f + random.nextFloat() * 1.25f,
            depth = random.nextFloat(),
            phase = random.nextFloat() * (PI * 2.0).toFloat(),
            drift = 0.035f + random.nextFloat() * 0.11f
        )
    }
    private val shots = arrayOf(
        Shot(-0.10f, 0.19f, 1.10f, 0.35f, 0.02f),
        Shot(1.10f, 0.30f, -0.10f, 0.12f, 0.29f),
        Shot(-0.10f, 0.78f, 1.10f, 0.57f, 0.53f),
        Shot(0.27f, 1.10f, 0.69f, -0.10f, 0.76f)
    )

    private var phase = 0f
    private var animator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) {
            centerNebula = null
            lowerNebula = null
            upperNebula = null
            return
        }
        val width = w.toFloat()
        val height = h.toFloat()
        val maxSide = max(width, height)
        centerNebula = RadialGradient(
            width * 0.50f, height * 0.49f, maxSide * 0.68f,
            intArrayOf(
                Color.argb(52, 66, 5, 31),
                Color.argb(27, 26, 8, 39),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.53f, 1f),
            Shader.TileMode.CLAMP
        )
        lowerNebula = RadialGradient(
            width * 0.12f, height * 0.84f, maxSide * 0.42f,
            intArrayOf(Color.argb(32, 28, 22, 83), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        upperNebula = RadialGradient(
            width * 0.91f, height * 0.13f, maxSide * 0.39f,
            intArrayOf(Color.argb(29, 94, 0, 30), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator != null || !ValueAnimator.areAnimatorsEnabled()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 15000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawColor(Color.rgb(2, 4, 13))
        drawNebula(canvas, w, h)
        drawStars(canvas, w, h)
        drawOrbitTraces(canvas, w, h)
        drawLaserShots(canvas, w, h)
        drawCenterX(canvas, w, h)
        drawDirectionalArrows(canvas, w, h)
    }

    private fun drawNebula(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = centerNebula
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = lowerNebula
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = upperNebula
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    private fun drawStars(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        stars.forEachIndexed { index, star ->
            val loopAngle = phase * 2f * PI.toFloat()
            val y = (star.y + sin(loopAngle + star.phase) * 0.005f * star.depth) * h
            val x = (star.x + sin(loopAngle + star.phase) * 0.004f) * w
            val twinkleRate = 1 + (star.depth * 2f).toInt()
            val twinkle = (sin(loopAngle * twinkleRate + star.phase) + 1f) * 0.5f
            val alpha = (48f + twinkle * (118f + star.depth * 75f)).toInt().coerceIn(35, 235)
            paint.color = if (star.depth > 0.82f) {
                Color.argb(alpha, 255, 145, 174)
            } else {
                Color.argb(alpha, 177, 197, 232)
            }
            val radius = star.radius * density * (0.72f + star.depth * 0.48f)
            canvas.drawCircle(x, y, radius, paint)

            if (index % 17 == 0 && star.depth > 0.62f) {
                paint.strokeWidth = max(0.65f * density, radius * 0.52f)
                paint.color = Color.argb(alpha / 2, 255, 92, 132)
                canvas.drawLine(x - radius * 2.8f, y, x + radius * 2.8f, y, paint)
                canvas.drawLine(x, y - radius * 2.8f, x, y + radius * 2.8f, paint)
            }
        }
    }

    private fun drawOrbitTraces(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val orbit = min(w, h) * 0.31f
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f * density
        paint.color = Color.argb(24, 255, 58, 100)
        canvas.drawOval(cx - orbit * 1.85f, cy - orbit * 0.52f, cx + orbit * 1.85f, cy + orbit * 0.52f, paint)

        canvas.save()
        canvas.rotate(-18f + phase * 360f, cx, cy)
        arcBounds.set(cx - orbit * 1.75f, cy - orbit * 0.59f, cx + orbit * 1.75f, cy + orbit * 0.59f)
        paint.strokeWidth = 1.05f * density
        paint.color = Color.argb(43, 255, 45, 86)
        canvas.drawArc(arcBounds, 194f, 128f, false, paint)
        paint.color = Color.argb(27, 255, 110, 142)
        canvas.drawArc(arcBounds, 18f, 94f, false, paint)
        canvas.restore()
    }

    private fun drawLaserShots(canvas: Canvas, w: Float, h: Float) {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        shots.forEach { shot ->
            val t = (phase * 2f + shot.offset) % 1f
            val strength = sin(t * PI.toFloat()).coerceAtLeast(0f)
            if (strength < 0.025f) return@forEach

            val sx = shot.startX * w
            val sy = shot.startY * h
            val ex = shot.endX * w
            val ey = shot.endY * h
            val dx = ex - sx
            val dy = ey - sy
            val distance = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val ux = dx / distance
            val uy = dy / distance
            val headX = sx + dx * t
            val headY = sy + dy * t
            val trail = (22f + strength * 54f) * density
            val tailX = headX - ux * trail
            val tailY = headY - uy * trail
            val glowAlpha = (strength * 57f).toInt().coerceIn(0, 57)
            val coreAlpha = (strength * 205f).toInt().coerceIn(0, 205)

            paint.strokeWidth = 5.4f * density
            paint.color = Color.argb(glowAlpha, 255, 22, 65)
            canvas.drawLine(tailX, tailY, headX, headY, paint)
            paint.strokeWidth = 1.35f * density
            paint.color = Color.argb(coreAlpha, 255, 74, 111)
            canvas.drawLine(tailX, tailY, headX, headY, paint)

            paint.style = Paint.Style.FILL
            paint.color = Color.argb(glowAlpha, 255, 35, 79)
            canvas.drawCircle(headX, headY, 3.5f * density, paint)
            paint.color = Color.argb(coreAlpha, 255, 205, 218)
            canvas.drawCircle(headX, headY, 1.05f * density, paint)
            paint.style = Paint.Style.STROKE
        }
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawCenterX(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val half = min(w, h) * 0.205f
        val pulse = 0.76f + 0.24f * ((sin(phase * 2f * PI.toFloat() * 2f) + 1f) * 0.5f)
        val glowAlpha = (24f + pulse * 23f).toInt()
        val lineAlpha = (145f + pulse * 90f).toInt().coerceIn(0, 235)

        // Thin rotating orbit arcs frame the central neon X without creating another logo element.
        canvas.save()
        canvas.rotate(-22f + phase * 360f, cx, cy)
        arcBounds.set(cx - half * 1.55f, cy - half * 0.72f, cx + half * 1.55f, cy + half * 0.72f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.1f * density
        paint.color = Color.argb(34, 255, 43, 89)
        canvas.drawArc(arcBounds, 202f, 116f, false, paint)
        paint.color = Color.argb(27, 255, 111, 146)
        canvas.drawArc(arcBounds, 23f, 91f, false, paint)
        canvas.restore()

        val left = cx - half
        val right = cx + half
        val top = cy - half
        val bottom = cy + half
        canvas.save()
        canvas.rotate(sin(phase * 2f * PI.toFloat()) * 2.2f, cx, cy)
        drawNeonXLine(canvas, left, top, right, bottom, glowAlpha, lineAlpha)
        drawNeonXLine(canvas, left, bottom, right, top, glowAlpha, lineAlpha)
        canvas.restore()
    }

    private fun drawNeonXLine(
        canvas: Canvas,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        glowAlpha: Int,
        lineAlpha: Int
    ) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 15f * density
        paint.color = Color.argb(glowAlpha, 255, 0, 54)
        canvas.drawLine(startX, startY, endX, endY, paint)
        paint.strokeWidth = 6.2f * density
        paint.color = Color.argb((glowAlpha * 1.65f).toInt().coerceAtMost(110), 255, 20, 69)
        canvas.drawLine(startX, startY, endX, endY, paint)
        paint.strokeWidth = 2.35f * density
        paint.color = Color.argb(lineAlpha, 255, 31, 82)
        canvas.drawLine(startX, startY, endX, endY, paint)
        paint.strokeWidth = 0.85f * density
        paint.color = Color.argb((lineAlpha * 0.72f).toInt(), 255, 190, 207)
        canvas.drawLine(startX, startY, endX, endY, paint)
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawDirectionalArrows(canvas: Canvas, w: Float, h: Float) {
        val inset = 13f * density
        val length = (31f + 5f * sin(phase * 2f * PI.toFloat())).coerceAtLeast(24f) * density
        val cx = w * 0.5f
        val cy = h * 0.5f
        val alpha = (128f + 72f * ((sin(phase * 2f * PI.toFloat() * 2f) + 1f) * 0.5f))
            .toInt().coerceIn(90, 205)

        drawArrow(canvas, inset, cy, inset + length, cy, alpha, 0.00f)
        drawArrow(canvas, w - inset, cy, w - inset - length, cy, alpha, 0.25f)
        drawArrow(canvas, cx, inset, cx, inset + length, alpha, 0.50f)
        drawArrow(canvas, cx, h - inset, cx, h - inset - length, alpha, 0.75f)
    }

    private fun drawArrow(
        canvas: Canvas,
        startX: Float,
        startY: Float,
        tipX: Float,
        tipY: Float,
        alpha: Int,
        phaseOffset: Float
    ) {
        val dx = tipX - startX
        val dy = tipY - startY
        val distance = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        val ux = dx / distance
        val uy = dy / distance
        val head = 8.5f * density
        val wing = 7.2f * density
        val baseX = tipX - ux * head
        val baseY = tipY - uy * head
        val perpX = -uy
        val perpY = ux

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 5.2f * density
        paint.color = Color.argb(alpha / 4, 255, 13, 61)
        canvas.drawLine(startX, startY, tipX, tipY, paint)
        canvas.drawLine(tipX, tipY, baseX + perpX * wing, baseY + perpY * wing, paint)
        canvas.drawLine(tipX, tipY, baseX - perpX * wing, baseY - perpY * wing, paint)

        paint.strokeWidth = 1.45f * density
        paint.color = Color.argb(alpha, 255, 48, 93)
        canvas.drawLine(startX, startY, tipX, tipY, paint)
        canvas.drawLine(tipX, tipY, baseX + perpX * wing, baseY + perpY * wing, paint)
        canvas.drawLine(tipX, tipY, baseX - perpX * wing, baseY - perpY * wing, paint)

        val movingDot = (phase * 2f + phaseOffset) % 1f
        val dotX = startX + dx * movingDot
        val dotY = startY + dy * movingDot
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, 255, 170, 190)
        canvas.drawCircle(dotX, dotY, 1.45f * density, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeJoin = Paint.Join.MITER
    }
}
