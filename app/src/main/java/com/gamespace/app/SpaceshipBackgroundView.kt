package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lightweight reusable spaceship-observation background used underneath every non-splash screen.
 * All scene elements are drawn on one Canvas so the UI stays interactive and no image/dependency
 * loading is required. Animation is lifecycle-bound and respects Android's animator scale.
 */
internal class SpaceshipBackgroundView @JvmOverloads constructor(
    context: Context,
) : View(context) {

    private data class Star(
        val x: Float,
        val y: Float,
        val radius: Float,
        val depth: Float,
        val phase: Float,
        val cool: Boolean,
    )

    private data class Meteor(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val offset: Float,
        val speed: Float,
        val scale: Float,
    )

    private data class Rock(
        val x: Float,
        val y: Float,
        val radius: Float,
        val rotation: Float,
        val seed: Int,
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val bounds = RectF()
    private val random = Random(0x58534850)

    private val stars = List(138) {
        Star(
            x = random.nextFloat(),
            y = random.nextFloat(),
            radius = 0.35f + random.nextFloat() * 1.1f,
            depth = random.nextFloat(),
            phase = random.nextFloat() * (PI * 2.0).toFloat(),
            cool = random.nextFloat() > 0.18f,
        )
    }

    private val rocks = listOf(
        Rock(0.075f, 0.565f, 0.030f, -18f, 1),
        Rock(0.145f, 0.625f, 0.022f, 24f, 2),
        Rock(0.875f, 0.805f, 0.040f, 13f, 3),
        Rock(0.755f, 0.865f, 0.018f, -31f, 4),
        Rock(0.925f, 0.705f, 0.012f, 11f, 5),
    )

    // Every trail travels toward the lower-left Earth horizon, with staggered timing and speed.
    private val meteors = listOf(
        Meteor(1.08f, 0.105f, 0.075f, 0.815f, 0.03f, 0.88f, 1.00f),
        Meteor(0.91f, 0.335f, 0.045f, 0.895f, 0.39f, 0.67f, 0.72f),
        Meteor(0.68f, 0.075f, 0.025f, 0.775f, 0.70f, 0.78f, 0.58f),
        Meteor(1.02f, 0.575f, 0.095f, 0.925f, 0.54f, 0.56f, 0.48f),
    )

    private var phase = 0f
    private var animator: ValueAnimator? = null
    private var backgroundShader: Shader? = null
    private var nebulaLeft: Shader? = null
    private var nebulaCenter: Shader? = null
    private var nebulaRight: Shader? = null
    private var planetShader: Shader? = null
    private var planetHaloShader: Shader? = null
    private var galaxyCoreShader: Shader? = null
    private var xSurfaceShader: Shader? = null
    private var moonShader: Shader? = null
    private var earthShader: Shader? = null
    private var metalShader: Shader? = null
    private var xGlowShader: Shader? = null

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val width = w.toFloat()
        val height = h.toFloat()
        val shortSide = min(width, height)

        backgroundShader = LinearGradient(
            0f, 0f, width, height,
            intArrayOf(
                Color.rgb(2, 5, 13),
                Color.rgb(4, 10, 22),
                Color.rgb(2, 4, 12),
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        nebulaLeft = RadialGradient(
            width * 0.20f, height * 0.28f, max(width * 0.52f, shortSide * 0.48f),
            intArrayOf(
                Color.argb(76, 76, 105, 145),
                Color.argb(39, 46, 70, 108),
                Color.argb(0, 35, 52, 83),
            ),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP,
        )
        nebulaCenter = RadialGradient(
            width * 0.56f, height * 0.56f, max(width * 0.65f, shortSide * 0.56f),
            intArrayOf(
                Color.argb(33, 62, 78, 111),
                Color.argb(20, 35, 54, 84),
                Color.argb(0, 18, 30, 54),
            ),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        nebulaRight = RadialGradient(
            width * 0.88f, height * 0.48f, max(width * 0.43f, shortSide * 0.45f),
            intArrayOf(
                Color.argb(34, 67, 89, 127),
                Color.argb(15, 40, 55, 87),
                Color.argb(0, 18, 30, 54),
            ),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP,
        )

        val planetRadius = shortSide * 0.245f
        val planetCx = width * 0.91f
        val planetCy = height * 0.115f
        planetHaloShader = RadialGradient(
            planetCx - planetRadius * 0.30f,
            planetCy - planetRadius * 0.28f,
            planetRadius * 1.55f,
            intArrayOf(Color.argb(45, 136, 176, 219), Color.argb(13, 71, 113, 159), Color.TRANSPARENT),
            floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP,
        )
        planetShader = RadialGradient(
            planetCx - planetRadius * 0.42f,
            planetCy - planetRadius * 0.44f,
            planetRadius * 1.63f,
            intArrayOf(
                Color.rgb(180, 204, 225),
                Color.rgb(83, 111, 143),
                Color.rgb(29, 48, 72),
                Color.rgb(5, 11, 23),
            ),
            floatArrayOf(0f, 0.38f, 0.76f, 1f),
            Shader.TileMode.CLAMP,
        )
        val moonR = shortSide * 0.045f
        moonShader = RadialGradient(
            width * 0.685f - moonR * 0.34f,
            height * 0.292f - moonR * 0.40f,
            moonR * 1.7f,
            intArrayOf(Color.rgb(155, 170, 190), Color.rgb(56, 70, 91), Color.rgb(8, 14, 27)),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP,
        )
        earthShader = LinearGradient(
            0f, height * 0.76f, width * 0.84f, height,
            intArrayOf(
                Color.rgb(35, 53, 72),
                Color.rgb(14, 24, 39),
                Color.rgb(4, 9, 19),
            ),
            floatArrayOf(0f, 0.54f, 1f), Shader.TileMode.CLAMP,
        )
        metalShader = LinearGradient(
            0f, 0f, width * 0.30f, height * 0.15f,
            intArrayOf(
                Color.rgb(73, 81, 93),
                Color.rgb(28, 34, 44),
                Color.rgb(8, 11, 18),
                Color.rgb(41, 48, 59),
            ),
            floatArrayOf(0f, 0.30f, 0.74f, 1f), Shader.TileMode.CLAMP,
        )
        galaxyCoreShader = RadialGradient(
            width * 0.265f, height * 0.205f, max(min(width * 0.245f, height * 0.30f) * 0.46f, 1f),
            intArrayOf(Color.argb(85, 224, 229, 238), Color.argb(30, 151, 170, 194), Color.TRANSPARENT),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP,
        )
        xSurfaceShader = LinearGradient(
            width * 0.5f - shortSide * 0.205f * 1.28f,
            height * 0.485f - shortSide * 0.205f,
            width * 0.5f + shortSide * 0.205f * 1.28f,
            height * 0.485f + shortSide * 0.205f,
            intArrayOf(Color.rgb(49, 7, 20), Color.rgb(13, 8, 17), Color.rgb(65, 5, 23)),
            null, Shader.TileMode.CLAMP,
        )
        xGlowShader = RadialGradient(
            width * 0.5f, height * 0.485f, shortSide * 0.31f,
            intArrayOf(
                Color.argb(58, 255, 18, 65),
                Color.argb(25, 164, 14, 53),
                Color.argb(0, 65, 9, 31),
            ),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resumeAnimation()
    }

    /** Pause the decorative scene whenever its Activity leaves the foreground. */
    fun pauseAnimation() {
        animator?.cancel()
        animator = null
    }

    /** Resume only while attached and while Android animations are enabled. */
    fun resumeAnimation() {
        if (!isAttachedToWindow || animator != null || !animationsAllowed()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 29_000L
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
        pauseAnimation()
        super.onDetachedFromWindow()
    }

    private fun animationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()) {
            return false
        }
        return runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        drawSpace(canvas, w, h)
        drawMeteors(canvas, w, h)
        drawEnergyCore(canvas, w, h)
        drawSpaceshipFrame(canvas, w, h)
    }

    private fun drawSpace(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = backgroundShader
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        drawNebula(canvas, w, h)
        drawGalaxy(canvas, w, h)
        drawStars(canvas, w, h)
        drawDistantPlanet(canvas, w, h)
        drawMoon(canvas, w, h)
        rocks.forEach { drawAsteroid(canvas, w, h, it) }
        drawEarthHorizon(canvas, w, h)
    }

    private fun drawNebula(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = nebulaLeft
        bounds.set(-w * 0.13f, -h * 0.02f, w * 0.64f, h * 0.59f)
        canvas.drawOval(bounds, paint)
        paint.shader = nebulaCenter
        bounds.set(w * 0.03f, h * 0.27f, w * 1.08f, h * 0.90f)
        canvas.drawOval(bounds, paint)
        paint.shader = nebulaRight
        bounds.set(w * 0.56f, h * 0.20f, w * 1.20f, h * 0.79f)
        canvas.drawOval(bounds, paint)
        paint.shader = null

        // Fine blue-grey dust lanes, kept deliberately subtle so red remains an energy accent.
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 1.1f * density
        paint.color = Color.argb(17, 143, 169, 200)
        val lane = Path().apply {
            moveTo(-w * 0.08f, h * 0.54f)
            cubicTo(w * 0.20f, h * 0.36f, w * 0.50f, h * 0.61f, w * 1.05f, h * 0.34f)
        }
        canvas.drawPath(lane, paint)
        paint.strokeWidth = 0.65f * density
        paint.color = Color.argb(13, 190, 206, 225)
        canvas.drawPath(lane.apply {
            reset()
            moveTo(-w * 0.08f, h * 0.59f)
            cubicTo(w * 0.23f, h * 0.42f, w * 0.55f, h * 0.67f, w * 1.08f, h * 0.40f)
        }, paint)
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawGalaxy(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.265f
        val cy = h * 0.205f
        val rx = min(w * 0.245f, h * 0.30f)
        val ry = rx * 0.34f
        canvas.save()
        canvas.rotate(-23f, cx, cy)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0..4) {
            val inset = i * 0.075f
            paint.strokeWidth = (1.8f - i * 0.19f).coerceAtLeast(0.55f) * density
            paint.color = Color.argb(31 - i * 4, 174, 190, 210)
            bounds.set(cx - rx * (1f - inset), cy - ry * (1f - inset),
                cx + rx * (1f - inset), cy + ry * (1f - inset))
            canvas.drawOval(bounds, paint)
        }
        for (arm in 0..2) {
            val angle = arm * (2f * PI.toFloat() / 3f)
            val path = Path()
            val startX = cx + cos(angle) * rx * 0.08f
            val startY = cy + sin(angle) * ry * 0.08f
            path.moveTo(startX, startY)
            path.cubicTo(
                cx + cos(angle + 0.65f) * rx * 0.50f,
                cy + sin(angle + 0.65f) * ry * 0.82f,
                cx + cos(angle + 1.75f) * rx * 0.80f,
                cy + sin(angle + 1.75f) * ry * 0.82f,
                cx + cos(angle + 2.55f) * rx,
                cy + sin(angle + 2.55f) * ry,
            )
            paint.strokeWidth = 2.2f * density
            paint.color = Color.argb(24, 199, 209, 224)
            canvas.drawPath(path, paint)
        }
        paint.style = Paint.Style.FILL
        paint.shader = galaxyCoreShader
        canvas.drawCircle(cx, cy, rx * 0.48f, paint)
        paint.shader = null
        canvas.restore()
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawStars(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        stars.forEachIndexed { index, star ->
            val cycle = phase * (2f * PI.toFloat())
            val drift = sin(cycle + star.phase) * 0.0028f * star.depth
            val x = (star.x + drift) * w
            val y = (star.y + sin(cycle * 0.7f + star.phase) * 0.002f) * h
            val twinkle = (sin(cycle * (1.0f + star.depth * 2f) + star.phase) + 1f) * 0.5f
            val alpha = (50f + twinkle * (98f + star.depth * 78f)).toInt().coerceIn(30, 220)
            paint.color = if (star.cool) {
                Color.argb(alpha, 174, 197, 224)
            } else {
                Color.argb((alpha * 0.78f).toInt(), 224, 229, 238)
            }
            val radius = star.radius * density * (0.72f + star.depth * 0.55f)
            canvas.drawCircle(x, y, radius, paint)

            if (index % 23 == 0 && star.depth > 0.70f) {
                paint.color = Color.argb(alpha / 3, 213, 226, 242)
                paint.strokeWidth = max(0.55f * density, radius * 0.42f)
                canvas.drawLine(x - radius * 3f, y, x + radius * 3f, y, paint)
                canvas.drawLine(x, y - radius * 3f, x, y + radius * 3f, paint)
            }
        }
    }

    private fun drawDistantPlanet(canvas: Canvas, w: Float, h: Float) {
        val radius = min(w, h) * 0.245f
        val cx = w * 0.91f
        val cy = h * 0.115f
        paint.style = Paint.Style.FILL
        paint.shader = planetHaloShader
        canvas.drawCircle(cx, cy, radius * 1.42f, paint)
        paint.shader = planetShader
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null

        val sphere = Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(sphere)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 1.1f * density
        paint.color = Color.argb(42, 216, 230, 246)
        val surfaceLines = listOf(
            Path().apply { moveTo(cx - radius, cy - radius * 0.10f); cubicTo(cx - radius * 0.28f, cy - radius * 0.43f, cx + radius * 0.23f, cy - radius * 0.02f, cx + radius, cy - radius * 0.27f) },
            Path().apply { moveTo(cx - radius * 0.82f, cy + radius * 0.32f); cubicTo(cx - radius * 0.18f, cy + radius * 0.04f, cx + radius * 0.28f, cy + radius * 0.52f, cx + radius * 0.88f, cy + radius * 0.20f) },
            Path().apply { moveTo(cx - radius * 0.55f, cy + radius * 0.72f); cubicTo(cx - radius * 0.12f, cy + radius * 0.34f, cx + radius * 0.22f, cy + radius * 0.64f, cx + radius * 0.62f, cy + radius * 0.51f) },
        )
        surfaceLines.forEach { canvas.drawPath(it, paint) }
        paint.strokeWidth = 0.55f * density
        paint.color = Color.argb(30, 222, 233, 247)
        canvas.drawArc(
            cx - radius * 0.84f, cy - radius * 0.82f,
            cx + radius * 0.78f, cy + radius * 0.78f,
            15f, 138f, false, paint,
        )
        canvas.restore()

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.1f * density
        paint.color = Color.argb(78, 182, 211, 239)
        canvas.drawCircle(cx, cy, radius, paint)
    }

    private fun drawMoon(canvas: Canvas, w: Float, h: Float) {
        val radius = min(w, h) * 0.045f
        val cx = w * 0.685f
        val cy = h * 0.292f
        paint.style = Paint.Style.FILL
        paint.shader = moonShader
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.75f * density
        paint.color = Color.argb(85, 154, 178, 205)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(20, 214, 224, 237)
        canvas.drawCircle(cx - radius * 0.22f, cy - radius * 0.16f, radius * 0.12f, paint)
        canvas.drawCircle(cx + radius * 0.24f, cy + radius * 0.20f, radius * 0.08f, paint)
    }

    private fun drawAsteroid(canvas: Canvas, w: Float, h: Float, rock: Rock) {
        val radius = min(w, h) * rock.radius
        val cx = w * rock.x
        val cy = h * rock.y
        val points = when (rock.seed % 3) {
            0 -> floatArrayOf(-0.78f, -0.38f, -0.30f, -0.91f, 0.42f, -0.74f, 0.91f, -0.10f, 0.64f, 0.66f, -0.20f, 0.91f, -0.86f, 0.34f)
            1 -> floatArrayOf(-0.82f, -0.20f, -0.12f, -0.88f, 0.55f, -0.58f, 0.84f, 0.20f, 0.38f, 0.82f, -0.50f, 0.70f, -0.92f, 0.28f)
            else -> floatArrayOf(-0.66f, -0.62f, 0.08f, -0.90f, 0.78f, -0.42f, 0.90f, 0.38f, 0.25f, 0.84f, -0.72f, 0.54f, -0.90f, -0.06f)
        }
        val path = Path()
        canvas.save()
        canvas.rotate(rock.rotation, cx, cy)
        for (i in points.indices step 2) {
            val px = cx + points[i] * radius
            val py = cy + points[i + 1] * radius
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(31, 40, 53)
        canvas.drawPath(path, paint)
        paint.color = Color.argb(72, 121, 136, 154)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f * density
        paint.color = Color.argb(92, 135, 151, 173)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(38, 185, 198, 214)
        canvas.drawCircle(cx - radius * 0.22f, cy - radius * 0.12f, radius * 0.15f, paint)
        paint.color = Color.argb(34, 4, 8, 15)
        canvas.drawCircle(cx + radius * 0.28f, cy + radius * 0.16f, radius * 0.13f, paint)
        canvas.restore()
    }

    private fun drawEarthHorizon(canvas: Canvas, w: Float, h: Float) {
        val horizon = Path().apply {
            moveTo(-w * 0.12f, h * 0.765f)
            cubicTo(w * 0.30f, h * 0.745f, w * 0.59f, h * 0.885f, w * 1.12f, h * 1.025f)
            lineTo(w * 1.18f, h * 1.18f)
            lineTo(-w * 0.12f, h * 1.18f)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.shader = earthShader
        canvas.drawPath(horizon, paint)
        paint.shader = null

        canvas.save()
        canvas.clipPath(horizon)
        // Low-contrast continental forms and ice/cloud bands create a textured planetary surface.
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(34, 115, 144, 170)
        val landA = Path().apply {
            moveTo(-w * 0.03f, h * 0.84f)
            cubicTo(w * 0.09f, h * 0.80f, w * 0.15f, h * 0.86f, w * 0.27f, h * 0.855f)
            cubicTo(w * 0.37f, h * 0.85f, w * 0.42f, h * 0.90f, w * 0.33f, h * 0.925f)
            cubicTo(w * 0.19f, h * 0.93f, w * 0.10f, h * 0.90f, -w * 0.03f, h * 0.92f)
            close()
        }
        canvas.drawPath(landA, paint)
        paint.color = Color.argb(26, 139, 160, 179)
        val landB = Path().apply {
            moveTo(w * 0.39f, h * 0.91f)
            cubicTo(w * 0.53f, h * 0.88f, w * 0.62f, h * 0.95f, w * 0.79f, h * 0.965f)
            cubicTo(w * 0.89f, h * 0.98f, w * 0.95f, h * 1.03f, w * 0.83f, h * 1.045f)
            cubicTo(w * 0.63f, h * 1.01f, w * 0.49f, h * 0.98f, w * 0.39f, h * 0.91f)
            close()
        }
        canvas.drawPath(landB, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 1.2f * density
        paint.color = Color.argb(35, 159, 184, 207)
        for (i in 0..4) {
            val y = h * (0.845f + i * 0.027f)
            val path = Path().apply {
                moveTo(-w * 0.02f, y)
                cubicTo(w * 0.19f, y - h * 0.018f, w * 0.35f, y + h * 0.030f, w * 0.66f, y + h * 0.070f)
            }
            canvas.drawPath(path, paint)
        }
        canvas.restore()

        val atmosphere = Path().apply {
            moveTo(-w * 0.12f, h * 0.765f)
            cubicTo(w * 0.30f, h * 0.745f, w * 0.59f, h * 0.885f, w * 1.12f, h * 1.025f)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 8f * density
        paint.color = Color.argb(29, 106, 170, 226)
        canvas.drawPath(atmosphere, paint)
        paint.strokeWidth = 3.0f * density
        paint.color = Color.argb(92, 120, 186, 235)
        canvas.drawPath(atmosphere, paint)
        paint.strokeWidth = 1.15f * density
        paint.color = Color.argb(180, 195, 222, 246)
        canvas.drawPath(atmosphere, paint)
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawMeteors(canvas: Canvas, w: Float, h: Float) {
        paint.shader = null
        paint.strokeCap = Paint.Cap.ROUND
        meteors.forEach { meteor ->
            val t = (phase * meteor.speed + meteor.offset) % 1f
            val envelope = when {
                t < 0.08f -> t / 0.08f
                t > 0.88f -> (1f - t) / 0.12f
                else -> 1f
            }.coerceIn(0f, 1f)
            val strength = envelope * sin(t * PI.toFloat()).coerceAtLeast(0f)
            if (strength < 0.025f) return@forEach

            val startX = meteor.startX * w
            val startY = meteor.startY * h
            val endX = meteor.endX * w
            val endY = meteor.endY * h
            val headX = startX + (endX - startX) * t
            val headY = startY + (endY - startY) * t
            val dx = endX - startX
            val dy = endY - startY
            val length = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val tailLength = (min(w, h) * (0.075f + strength * 0.045f)) * meteor.scale
            val tailX = headX - dx / length * tailLength
            val tailY = headY - dy / length * tailLength
            val glow = (strength * 67f * meteor.scale).toInt().coerceIn(0, 75)
            val core = (strength * 205f * meteor.scale).toInt().coerceIn(0, 220)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5.8f * density * meteor.scale
            paint.color = Color.argb(glow, 255, 37, 82)
            canvas.drawLine(tailX, tailY, headX, headY, paint)
            paint.strokeWidth = 1.55f * density * meteor.scale
            paint.color = Color.argb(core, 255, 74, 111)
            canvas.drawLine(tailX, tailY, headX, headY, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(glow, 255, 35, 81)
            canvas.drawCircle(headX, headY, 3.2f * density * meteor.scale, paint)
            paint.color = Color.argb(core, 255, 226, 232)
            canvas.drawCircle(headX, headY, 0.95f * density * meteor.scale, paint)
        }
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawEnergyCore(canvas: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f
        val cy = h * 0.485f
        val half = min(w, h) * 0.205f
        val breath = 0.5f + 0.5f * sin(phase * 2f * PI.toFloat() * 1.7f)
        val glowAlpha = (34f + breath * 25f).toInt()

        paint.style = Paint.Style.FILL
        paint.shader = xGlowShader
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // A low-intensity expanding pulse radiates from the energy core once per loop.
        val pulse = (phase * 1.65f) % 1f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.3f * density
        paint.color = Color.argb(((1f - pulse) * 38f).toInt(), 255, 38, 82)
        canvas.drawCircle(cx, cy, half * (0.48f + pulse * 1.55f), paint)
        paint.color = Color.argb(((1f - pulse) * 18f).toInt(), 255, 112, 145)
        canvas.drawCircle(cx, cy, half * (0.66f + pulse * 1.85f), paint)

        val xPath = buildXPath(cx, cy, half)
        paint.style = Paint.Style.FILL
        paint.shader = xSurfaceShader
        canvas.drawPath(xPath, paint)
        paint.shader = null

        // Layered neon edge: soft halo, saturated red channel, then a fine pale-hot highlight.
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 12f * density
        paint.color = Color.argb(glowAlpha, 255, 0, 51)
        canvas.drawPath(xPath, paint)
        paint.strokeWidth = 6.2f * density
        paint.color = Color.argb((glowAlpha * 1.55f).toInt().coerceAtMost(118), 255, 16, 61)
        canvas.drawPath(xPath, paint)
        paint.strokeWidth = 2.1f * density
        paint.color = Color.argb((148f + breath * 83f).toInt(), 255, 37, 83)
        canvas.drawPath(xPath, paint)
        paint.strokeWidth = 0.75f * density
        paint.color = Color.argb(148, 255, 190, 207)
        canvas.drawPath(xPath, paint)

        // Energy travels along the bevel as a restrained moving dash, rather than spinning the logo.
        paint.pathEffect = DashPathEffect(floatArrayOf(13f * density, 39f * density), phase * 112f * density)
        paint.strokeWidth = 2.8f * density
        paint.color = Color.argb(155, 255, 100, 132)
        canvas.drawPath(xPath, paint)
        paint.pathEffect = null

        // A narrow light sweep crosses the glass-metal surface and is clipped to the X silhouette.
        val sweep = ((phase * 1.35f) % 1f)
        val sweepX = cx - half * 1.8f + sweep * half * 3.6f
        canvas.save()
        canvas.clipPath(xPath)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 7.5f * density
        paint.color = Color.argb(25 + (breath * 20f).toInt(), 255, 211, 225)
        canvas.drawLine(sweepX, cy - half, sweepX - half * 0.18f, cy + half, paint)
        paint.strokeWidth = 1.0f * density
        paint.color = Color.argb(72 + (breath * 35f).toInt(), 255, 239, 244)
        canvas.drawLine(sweepX, cy - half, sweepX - half * 0.18f, cy + half, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.shader = null
        canvas.restore()

        drawEnergySparks(canvas, cx, cy, half)
        paint.strokeJoin = Paint.Join.MITER
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun buildXPath(cx: Float, cy: Float, half: Float): Path {
        val p = Path()
        val a = floatArrayOf(
            -0.44f, -0.54f, -0.22f, -0.54f, 0.44f, 0.22f, 0.54f, 0.44f,
            0.44f, 0.54f, 0.22f, 0.54f, -0.44f, -0.22f, -0.54f, -0.44f,
        )
        val b = floatArrayOf(
            0.44f, -0.54f, 0.54f, -0.44f, 0.44f, -0.22f, -0.22f, 0.54f,
            -0.44f, 0.54f, -0.54f, 0.44f, -0.44f, 0.22f, 0.22f, -0.54f,
        )
        fun addPolygon(points: FloatArray) {
            for (i in points.indices step 2) {
                val x = cx + points[i] * half * 1.28f
                val y = cy + points[i + 1] * half
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
        }
        addPolygon(a)
        addPolygon(b)
        return p
    }

    private fun drawEnergySparks(canvas: Canvas, cx: Float, cy: Float, half: Float) {
        paint.style = Paint.Style.FILL
        for (i in 0 until 8) {
            val angle = -PI.toFloat() / 4f + i * (PI.toFloat() / 4f)
            val travel = (phase * 0.82f + i * 0.137f) % 1f
            val distance = half * (0.62f + travel * 0.70f)
            val x = cx + cos(angle) * distance * 1.28f
            val y = cy + sin(angle) * distance
            val alpha = (sin(travel * PI.toFloat()) * 100f).toInt().coerceIn(0, 100)
            paint.color = Color.argb(alpha, 255, 104, 139)
            canvas.drawCircle(x, y, (0.8f + travel * 0.7f) * density, paint)
        }

        // Intermittent tiny electrical flickers at the ends of the four X arms.
        for (i in 0..3) {
            val t = (phase * 2.1f + i * 0.31f) % 1f
            if (t > 0.18f && t < 0.31f) {
                val angle = -3f * PI.toFloat() / 4f + i * PI.toFloat() / 2f
                val x = cx + cos(angle) * half * 0.70f
                val y = cy + sin(angle) * half * 0.70f
                paint.strokeWidth = 1.0f * density
                paint.color = Color.argb(145, 255, 151, 175)
                canvas.drawLine(x - 3f * density, y - 1f * density, x + 4f * density, y + 2f * density, paint)
                paint.color = Color.argb(75, 255, 42, 89)
                canvas.drawCircle(x, y, 3f * density, paint)
            }
        }
    }

    private fun drawSpaceshipFrame(canvas: Canvas, w: Float, h: Float) {
        val topLeft = floatArrayOf(
            0f, 0f, 0.34f, 0f, 0.275f, 0.025f, 0.165f, 0.025f,
            0.105f, 0.078f, 0.045f, 0.105f, 0f, 0.105f,
        )
        val topRight = floatArrayOf(
            0.66f, 0f, 1f, 0f, 1f, 0.105f, 0.955f, 0.105f,
            0.895f, 0.078f, 0.835f, 0.025f, 0.725f, 0.025f,
        )
        val bottomLeft = floatArrayOf(
            0f, 0.895f, 0.045f, 0.895f, 0.105f, 0.922f, 0.165f, 0.975f,
            0.275f, 0.975f, 0.34f, 1f, 0f, 1f,
        )
        val bottomRight = floatArrayOf(
            0.66f, 1f, 1f, 1f, 1f, 0.895f, 0.955f, 0.895f,
            0.895f, 0.922f, 0.835f, 0.975f, 0.725f, 0.975f,
        )

        drawMetalPanel(canvas, w, h, topLeft)
        drawMetalPanel(canvas, w, h, topRight)
        drawMetalPanel(canvas, w, h, bottomLeft)
        drawMetalPanel(canvas, w, h, bottomRight)
        drawSideRail(canvas, w, h, true)
        drawSideRail(canvas, w, h, false)

        // Layered seams and recessed vents make the corner assemblies read as machined panels.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.9f * density
        paint.color = Color.argb(92, 118, 130, 146)
        canvas.drawLine(0f, h * 0.055f, w * 0.105f, h * 0.055f, paint)
        canvas.drawLine(w * 0.895f, h * 0.055f, w, h * 0.055f, paint)
        canvas.drawLine(0f, h * 0.945f, w * 0.105f, h * 0.945f, paint)
        canvas.drawLine(w * 0.895f, h * 0.945f, w, h * 0.945f, paint)

        paint.strokeWidth = 1.0f * density
        paint.color = Color.argb(56, 202, 211, 222)
        for (i in 0..3) {
            val x = w * (0.10f + i * 0.022f)
            canvas.drawLine(x, h * 0.021f, x + w * 0.018f, h * 0.021f, paint)
            canvas.drawLine(x, h * 0.979f, x + w * 0.018f, h * 0.979f, paint)
        }

        // Fine hairline wear on the metal only: subtle enough to retain the refined metal finish.
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 0.48f * density
        paint.color = Color.argb(43, 205, 216, 229)
        canvas.drawLine(w * 0.205f, h * 0.042f, w * 0.224f, h * 0.034f, paint)
        canvas.drawLine(w * 0.238f, h * 0.051f, w * 0.251f, h * 0.046f, paint)
        canvas.drawLine(w * 0.795f, h * 0.042f, w * 0.776f, h * 0.034f, paint)
        canvas.drawLine(w * 0.762f, h * 0.051f, w * 0.749f, h * 0.046f, paint)
        canvas.drawLine(w * 0.205f, h * 0.958f, w * 0.224f, h * 0.966f, paint)
        canvas.drawLine(w * 0.795f, h * 0.958f, w * 0.776f, h * 0.966f, paint)
        paint.color = Color.argb(34, 1, 3, 7)
        canvas.drawLine(w * 0.210f, h * 0.045f, w * 0.229f, h * 0.037f, paint)
        canvas.drawLine(w * 0.790f, h * 0.045f, w * 0.771f, h * 0.037f, paint)
        paint.strokeCap = Paint.Cap.BUTT

        drawLed(canvas, w * 0.145f, h * 0.052f, min(w, h) * 0.092f, -36f)
        drawLed(canvas, w * 0.855f, h * 0.052f, min(w, h) * 0.092f, 36f)
        drawLed(canvas, w * 0.145f, h * 0.948f, min(w, h) * 0.092f, 36f)
        drawLed(canvas, w * 0.855f, h * 0.948f, min(w, h) * 0.092f, -36f)

        drawBolt(canvas, w * 0.045f, h * 0.082f)
        drawBolt(canvas, w * 0.955f, h * 0.082f)
        drawBolt(canvas, w * 0.045f, h * 0.918f)
        drawBolt(canvas, w * 0.955f, h * 0.918f)
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawMetalPanel(canvas: Canvas, w: Float, h: Float, points: FloatArray) {
        val path = Path()
        for (i in points.indices step 2) {
            val x = points[i] * w
            val y = points[i + 1] * h
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        paint.style = Paint.Style.FILL
        paint.shader = metalShader
        canvas.drawPath(path, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.1f * density
        paint.color = Color.argb(180, 3, 5, 10)
        canvas.drawPath(path, paint)
        paint.strokeWidth = 0.95f * density
        paint.color = Color.argb(105, 139, 151, 168)
        canvas.drawPath(path, paint)
        paint.strokeWidth = 0.55f * density
        paint.color = Color.argb(48, 219, 225, 234)
        canvas.drawPath(path, paint)
    }

    private fun drawSideRail(canvas: Canvas, w: Float, h: Float, left: Boolean) {
        val xOuter = if (left) 0f else w
        val xInner = if (left) w * 0.022f else w * 0.978f
        val path = Path().apply {
            moveTo(xOuter, h * 0.145f)
            lineTo(xInner, h * 0.174f)
            lineTo(xInner, h * 0.827f)
            lineTo(xOuter, h * 0.855f)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.shader = metalShader
        canvas.drawPath(path, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.25f * density
        paint.color = Color.argb(120, 117, 130, 149)
        canvas.drawPath(path, paint)
        paint.strokeWidth = 0.8f * density
        paint.color = Color.argb(100, 2, 4, 9)
        val innerEdge = if (left) xInner else xInner
        canvas.drawLine(innerEdge, h * 0.20f, innerEdge, h * 0.80f, paint)

        // Small recessed red status segments at the side joints.
        val ledX = if (left) w * 0.010f else w * 0.990f
        drawLed(canvas, ledX, h * 0.315f, min(w, h) * 0.042f, if (left) 90f else -90f)
        drawLed(canvas, ledX, h * 0.685f, min(w, h) * 0.042f, if (left) 90f else -90f)
    }

    private fun drawLed(canvas: Canvas, cx: Float, cy: Float, length: Float, rotation: Float) {
        canvas.save()
        canvas.rotate(rotation, cx, cy)
        bounds.set(cx - length * 0.5f, cy - 2.2f * density, cx + length * 0.5f, cy + 2.2f * density)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5.5f * density
        paint.color = Color.argb(45, 255, 25, 69)
        canvas.drawRoundRect(bounds, 4f * density, 4f * density, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(99, 9, 29)
        canvas.drawRoundRect(bounds, 3f * density, 3f * density, paint)
        bounds.inset(1.1f * density, 1.1f * density)
        paint.color = Color.argb(236, 255, 32, 75)
        canvas.drawRoundRect(bounds, 2f * density, 2f * density, paint)
        paint.color = Color.argb(145, 255, 179, 194)
        canvas.drawRect(bounds.left + 1f * density, bounds.centerY() - 0.45f * density,
            bounds.right - 1f * density, bounds.centerY() + 0.45f * density, paint)
        canvas.restore()
    }

    private fun drawBolt(canvas: Canvas, cx: Float, cy: Float) {
        val r = 2.0f * density
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(19, 25, 34)
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = Color.argb(210, 119, 131, 148)
        canvas.drawCircle(cx - r * 0.18f, cy - r * 0.18f, r * 0.66f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.55f * density
        paint.color = Color.argb(160, 3, 5, 9)
        canvas.drawLine(cx - r * 0.48f, cy, cx + r * 0.48f, cy, paint)
    }
}
