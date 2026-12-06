package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Ambient-only event layer. The shared GameSuite background remains underneath and untouched.
 * Up to three cinematic events may overlap; event timing, paths and variants are randomized.
 */
class AmbientSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    fun interface EventListener {
        fun onEventStarted(event: AmbientEventType)
    }

    private data class EventRun(
        val type: AmbientEventType,
        var startedAt: Long,
        val durationMs: Long,
        val seed: Int,
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
        val cx1: Float,
        val cy1: Float,
        val cx2: Float,
        val cy2: Float,
        val scale: Float,
        val variant: Int,
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val path = Path()
    private val bodyPath = Path()
    private val handler = Handler(Looper.getMainLooper())
    private var scheduler: AmbientEventScheduler? = null
    private val activeEvents = mutableListOf<EventRun>()
    private var eventListener: EventListener? = null
    private var loopRunning = false
    private var pausedAt = 0L
    private var dimensionsReady = false
    private var random = Random(System.nanoTime())
    private var ufoHalo: Shader? = null
    private var entityHalo: Shader? = null

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!loopRunning || !isAttachedToWindow) return
            val now = SystemClock.uptimeMillis()
            activeEvents.removeAll { now - it.startedAt >= it.durationMs }
            if (dimensionsReady && activeEvents.size < AmbientEventScheduler.MAX_OVERLAPPING_EVENTS) {
                val slots = AmbientEventScheduler.MAX_OVERLAPPING_EVENTS - activeEvents.size
                val readyEvents = scheduler?.nextEvents(now, slots).orEmpty()
                readyEvents.forEach { type ->
                    activeEvents += createEvent(type, now + random.nextLong(0L, 850L))
                    runCatching { eventListener?.onEventStarted(type) }
                }
            }
            invalidate()
            handler.postDelayed(this, FRAME_DELAY_MS)
        }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    fun setEventListener(listener: EventListener?) {
        eventListener = listener
    }

    fun pauseScene() {
        if (!loopRunning) return
        loopRunning = false
        pausedAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(frameRunnable)
    }

    fun resumeScene() {
        if (loopRunning || !isAttachedToWindow || !animationsAllowed()) return
        val now = SystemClock.uptimeMillis()
        if (pausedAt > 0L) {
            val shift = (now - pausedAt).coerceAtLeast(0L)
            scheduler?.shiftForPause(shift)
            activeEvents.forEach { it.startedAt += shift }
            pausedAt = 0L
        }
        startLoop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        dimensionsReady = true
        val shortSide = min(w, h).toFloat()
        ufoHalo = RadialGradient(
            0f, 0f, shortSide * 0.12f,
            intArrayOf(Color.argb(86, 91, 206, 255), Color.argb(24, 74, 142, 215), Color.TRANSPARENT),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP,
        )
        entityHalo = RadialGradient(
            0f, 0f, shortSide * 0.17f,
            intArrayOf(Color.argb(62, 130, 180, 255), Color.argb(23, 94, 120, 210), Color.TRANSPARENT),
            floatArrayOf(0f, 0.46f, 1f), Shader.TileMode.CLAMP,
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (scheduler == null) scheduler = AmbientEventScheduler(nowMs = SystemClock.uptimeMillis())
        startLoop()
    }

    override fun onDetachedFromWindow() {
        pauseScene()
        super.onDetachedFromWindow()
    }

    private fun startLoop() {
        if (loopRunning || !animationsAllowed()) return
        loopRunning = true
        handler.removeCallbacks(frameRunnable)
        handler.post(frameRunnable)
    }

    private fun animationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !android.animation.ValueAnimator.areAnimatorsEnabled()) return false
        return runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (activeEvents.isEmpty()) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val now = SystemClock.uptimeMillis()
        // Earlier events are drawn first; later arrivals layer naturally above them.
        activeEvents.sortedBy { it.startedAt }.forEach { run ->
            val progress = ((now - run.startedAt).toFloat() / run.durationMs).coerceIn(0f, 1f)
            canvas.save()
            when (run.type) {
                AmbientEventType.UFO_ABDUCTION -> drawUfoAbduction(canvas, run, progress, w, h)
                AmbientEventType.DEEP_SPACE_FLYBY -> drawDeepSpaceFlyby(canvas, run, progress, w, h)
                AmbientEventType.METEOR_DRIFT -> drawMeteorDrift(canvas, run, progress, w, h)
                AmbientEventType.LOST_SATELLITE -> drawLostSatellite(canvas, run, progress, w, h)
                AmbientEventType.COSMIC_DOGFIGHT -> drawCosmicDogfight(canvas, run, progress, w, h)
                AmbientEventType.PLANET_AMBUSH -> drawPlanetAmbush(canvas, run, progress, w, h)
                AmbientEventType.WORMHOLE_OPENING -> drawWormhole(canvas, run, progress, w, h)
                AmbientEventType.ALIEN_FLEET -> drawAlienFleet(canvas, run, progress, w, h)
                AmbientEventType.ASTEROID_COLLAPSE -> drawAsteroidCollapse(canvas, run, progress, w, h)
                AmbientEventType.COSMIC_ENTITY -> drawCosmicEntity(canvas, run, progress, w, h)
            }
            canvas.restore()
        }
    }

    private fun createEvent(type: AmbientEventType, now: Long): EventRun {
        val r = Random(random.nextInt())
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val fromLeft = r.nextBoolean()
        val x0 = if (fromLeft) -w * 0.14f else w * 1.14f
        val x1 = if (fromLeft) w * 1.14f else -w * 0.14f
        val y0 = h * r.nextFloat().coerceIn(0.10f, 0.78f)
        val y1 = h * r.nextFloat().coerceIn(0.12f, 0.84f)
        return EventRun(
            type = type,
            startedAt = now,
            durationMs = type.durationMs,
            seed = r.nextInt(),
            x0 = x0,
            y0 = y0,
            x1 = x1,
            y1 = y1,
            cx1 = w * r.nextFloat().coerceIn(0.18f, 0.82f),
            cy1 = h * r.nextFloat().coerceIn(0.04f, 0.88f),
            cx2 = w * r.nextFloat().coerceIn(0.18f, 0.82f),
            cy2 = h * r.nextFloat().coerceIn(0.04f, 0.88f),
            scale = min(w, h) * (0.018f + r.nextFloat() * 0.022f),
            variant = r.nextInt(4),
        )
    }

    private fun drawDeepSpaceFlyby(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val point = cubic(e.x0, e.y0, e.cx1, e.cy1, e.cx2, e.cy2, e.x1, e.y1, t)
        val before = cubic(e.x0, e.y0, e.cx1, e.cy1, e.cx2, e.cy2, e.x1, e.y1, (t - 0.015f).coerceAtLeast(0f))
        val after = cubic(e.x0, e.y0, e.cx1, e.cy1, e.cx2, e.cy2, e.x1, e.y1, (t + 0.015f).coerceAtMost(1f))
        val alpha = edgeFade(t, 0.14f)
        drawShip(c, point.first, point.second, e.scale, alpha, angle(before, after))
    }

    private fun drawMeteorDrift(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val r = Random(e.seed)
        repeat(6) { i ->
            val offset = i / 6f
            val local = (t * 1.17f + offset * 0.27f).coerceIn(0f, 1f)
            val startX = -w * 0.12f + r.nextFloat() * w * 0.42f
            val startY = -h * 0.08f + r.nextFloat() * h * 0.20f
            val endX = startX + w * (0.55f + r.nextFloat() * 0.5f)
            val endY = startY + h * (0.48f + r.nextFloat() * 0.38f)
            val x = lerp(startX, endX, local)
            val y = lerp(startY, endY, local)
            val alpha = (edgeFade(local, 0.25f) * (0.28f + r.nextFloat() * 0.48f)).coerceIn(0f, 1f)
            drawMeteor(c, x, y, e.scale * (0.11f + r.nextFloat() * 0.11f), alpha, -0.7f)
        }
    }

    private fun drawLostSatellite(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val p = cubic(e.x0, e.y0, e.cx1, e.cy1, e.cx2, e.cy2, e.x1, e.y1, t)
        val alpha = edgeFade(t, 0.18f)
        c.save()
        c.translate(p.first, p.second)
        c.rotate(lerp(-25f, 210f, t))
        val s = e.scale * 0.72f
        paint.color = alphaColor(alpha, 166, 190, 212)
        paint.style = Paint.Style.FILL
        c.drawRoundRect(-s * 0.24f, -s * 0.22f, s * 0.24f, s * 0.22f, s * 0.06f, s * 0.06f, paint)
        paint.color = alphaColor(alpha * 0.66f, 90, 178, 220)
        c.drawRect(-s * 1.08f, -s * 0.15f, -s * 0.34f, s * 0.15f, paint)
        c.drawRect(s * 0.34f, -s * 0.15f, s * 1.08f, s * 0.15f, paint)
        paint.color = alphaColor(alpha * 0.8f, 228, 244, 255)
        paint.strokeWidth = max(0.8f * density, s * 0.045f)
        paint.style = Paint.Style.STROKE
        c.drawLine(0f, -s * 0.23f, s * 0.16f, -s * 0.72f, paint)
        paint.style = Paint.Style.FILL
        c.drawCircle(s * 0.16f, -s * 0.72f, s * 0.07f, paint)
        c.restore()
    }

    private fun drawCosmicDogfight(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val offset = (e.variant - 1.5f) * h * 0.075f
        val p1 = cubic(e.x0, e.y0, e.cx1, e.cy1, e.cx2, e.cy2, e.x1, e.y1, t)
        val p2 = cubic(e.x1, e.y1 + offset, e.cx2, e.cy2 - offset, e.cx1, e.cy1 + offset, e.x0, e.y0 + offset, t)
        val alpha = edgeFade(t, 0.14f)
        if (t in 0.27f..0.70f) {
            val pulse = (sin(t * PI * 13.0).toFloat() * 0.5f + 0.5f)
            if (pulse > 0.36f) {
                drawLaser(c, p1.first, p1.second, p2.first, p2.second, alpha * 0.72f, Color.rgb(96, 210, 255), e.scale * 0.12f)
                drawLaser(c, p2.first, p2.second, p1.first, p1.second, alpha * 0.62f, Color.rgb(255, 95, 130), e.scale * 0.09f)
            }
        }
        drawShip(c, p1.first, p1.second, e.scale * 0.78f, alpha, -18f + 25f * sin(t * PI.toFloat() * 2f))
        drawShip(c, p2.first, p2.second, e.scale * 0.72f, alpha, 162f + 20f * sin(t * PI.toFloat() * 2f))
    }

    private fun drawPlanetAmbush(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        // The shared background's upper-right planet is the concealment point. The ship fades
        // in as it clears a randomized part of the planet rim, without editing the shared view.
        val rimX = w * (0.91f + (e.variant - 1.5f) * 0.012f)
        val rimY = h * (0.10f + (e.variant % 3) * 0.025f)
        val p = cubic(rimX, rimY, e.cx1, e.cy1, e.cx2 * 0.92f, e.cy2, e.x1 * 0.72f, e.y1, t)
        val alpha = (edgeFade(t, 0.16f) * ((t / 0.28f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
        drawShip(c, p.first, p.second, e.scale * 1.12f, alpha, 155f)
        if (t > 0.22f && t < 0.46f) {
            val pulse = (sin((t - 0.22f) / 0.24f * PI.toFloat() * 4f) * 0.5f + 0.5f)
            drawLaser(c, p.first, p.second, p.first - e.scale * 2.2f, p.second + e.scale * 0.8f, alpha * pulse * 0.45f, Color.rgb(116, 214, 255), e.scale * 0.07f)
        }
    }

    private fun drawWormhole(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val x = lerp(e.x0 * 0.45f + e.x1 * 0.55f, e.x1 * 0.45f + e.x0 * 0.55f, t)
        val y = h * (0.18f + 0.55f * (e.seed.mod(997) / 997f))
        val open = (sin(t * PI.toFloat()).coerceAtLeast(0f)).toFloat()
        val radius = min(w, h) * (0.018f + 0.12f * open)
        if (open <= 0.01f) return
        c.save()
        c.translate(x, y)
        c.rotate(e.variant * 17f + t * 90f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1.4f * density, radius * 0.055f)
        paint.color = alphaColor(open * 0.7f, 117, 183, 255)
        c.drawOval(-radius * 1.3f, -radius * 0.56f, radius * 1.3f, radius * 0.56f, paint)
        paint.strokeWidth = max(0.8f * density, radius * 0.02f)
        paint.color = alphaColor(open * 0.48f, 203, 158, 255)
        c.drawOval(-radius, -radius * 0.43f, radius, radius * 0.43f, paint)
        paint.style = Paint.Style.FILL
        paint.shader = entityHalo
        paint.color = alphaColor(open * 0.48f, 110, 176, 255)
        c.drawCircle(0f, 0f, radius * 0.76f, paint)
        paint.shader = null
        paint.color = alphaColor(open * 0.72f, 8, 17, 38)
        c.drawOval(-radius * 0.76f, -radius * 0.28f, radius * 0.76f, radius * 0.28f, paint)
        c.restore()
    }

    private fun drawAlienFleet(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val base = cubic(e.x0, e.y0, e.cx1, e.cy1, e.cx2, e.cy2, e.x1, e.y1, t)
        val alpha = edgeFade(t, 0.16f)
        repeat(4) { index ->
            val delay = index * 0.055f
            val local = ((t - delay) / (1f - delay)).coerceIn(0f, 1f)
            val side = if (index % 2 == 0) -1f else 1f
            val spread = e.scale * (0.8f + index * 0.35f)
            val x = base.first + side * spread * 1.1f
            val y = base.second + (index - 1.5f) * spread * 0.65f
            drawUfo(c, x, y, e.scale * (0.43f + index * 0.035f), alpha * edgeFade(local, 0.22f), index * 24f)
        }
    }

    private fun drawAsteroidCollapse(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val cx = lerp(e.x0 * 0.22f + e.x1 * 0.78f, e.x1 * 0.22f + e.x0 * 0.78f, t)
        val cy = h * (0.25f + (e.variant % 3) * 0.19f)
        val alpha = edgeFade(t, 0.16f)
        val base = e.scale * 0.9f
        drawAsteroid(c, cx, cy, base * 0.72f, alpha * (1f - t * 0.2f), e.seed)
        val r = Random(e.seed xor 0x5544)
        repeat(7) { i ->
            val a = i * (PI.toFloat() * 2f / 7f) + r.nextFloat() * 0.45f
            val distance = base * (0.30f + t * 2.4f)
            val x = cx + cos(a) * distance
            val y = cy + sin(a) * distance * 0.72f + t * t * base * 0.7f
            drawAsteroid(c, x, y, base * (0.11f + r.nextFloat() * 0.10f), alpha * edgeFade(t, 0.95f), e.seed + i * 31)
        }
    }

    private fun drawCosmicEntity(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        val p = cubic(e.x0, h * 0.42f, e.cx1, e.cy1, e.cx2, e.cy2, e.x1, h * 0.54f, t)
        val alpha = edgeFade(t, 0.19f) * 0.7f
        val size = e.scale * 2.4f
        c.save()
        c.translate(p.first, p.second)
        c.rotate(sin(t * PI.toFloat() * 2f) * 9f)
        paint.style = Paint.Style.FILL
        paint.shader = entityHalo
        paint.color = alphaColor(alpha * 0.85f, 117, 156, 255)
        c.drawCircle(0f, 0f, size * 1.7f, paint)
        paint.shader = null
        paint.color = alphaColor(alpha * 0.55f, 116, 169, 228)
        c.drawOval(-size * 0.48f, -size * 0.56f, size * 0.48f, size * 0.56f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f * density, size * 0.04f)
        paint.color = alphaColor(alpha * 0.64f, 177, 205, 255)
        repeat(5) { i ->
            val angle = i * PI.toFloat() * 2f / 5f + t * 1.6f
            val sx = cos(angle) * size * 0.22f
            val sy = sin(angle) * size * 0.27f
            val ex = cos(angle + 0.24f) * size * (0.85f + 0.12f * sin(t * 4f + i))
            val ey = sin(angle + 0.24f) * size * 0.92f
            path.reset(); path.moveTo(sx, sy); path.quadTo(ex * 0.55f, ey * 0.45f, ex, ey)
            c.drawPath(path, paint)
        }
        c.restore()
    }

    private fun drawUfoAbduction(c: Canvas, e: EventRun, t: Float, w: Float, h: Float) {
        // The existing shared background planet sits in the upper-right. The beam lands on
        // its visible upper-left rim; the small alien walks around that same local area.
        val landX = w * (0.815f + (e.variant - 1.5f) * 0.012f)
        val landY = h * (0.235f + (e.variant % 2) * 0.018f)
        val parkedX = landX - w * 0.055f
        val parkedY = landY - h * 0.18f
        val entryX = if (e.variant % 2 == 0) -w * 0.12f else w * 1.12f
        val exitX = -entryX
        val entryY = h * (0.035f + (e.variant % 3) * 0.018f)
        val exitY = h * (0.015f + (e.variant % 2) * 0.055f)
        val approachRaw = (t / 0.16f).coerceIn(0f, 1f)
        val depart = ease((t - 0.84f) / 0.16f)
        val approach = ease(approachRaw)
        val approachArc = sin(approachRaw * PI.toFloat()) * h * (if (e.variant % 2 == 0) -0.06f else 0.06f)
        val ufoX = when {
            t < 0.16f -> lerp(entryX, parkedX, approach)
            t < 0.84f -> parkedX
            else -> lerp(parkedX, exitX, depart)
        }
        val ufoY = when {
            t < 0.16f -> lerp(entryY, parkedY, approach) + approachArc
            t < 0.84f -> parkedY
            else -> lerp(parkedY, exitY, depart)
        }
        val ufoAlpha = when {
            t < 0.10f -> (t / 0.10f).coerceIn(0f, 1f)
            t > 0.93f -> ((1f - t) / 0.07f).coerceIn(0f, 1f)
            else -> 1f
        }
        val beamDown = when {
            t in 0.18f..0.40f -> ((t - 0.18f) / 0.08f).coerceIn(0f, 1f) * (1f - ((t - 0.34f) / 0.06f).coerceIn(0f, 1f))
            t in 0.69f..0.85f -> ((t - 0.69f) / 0.05f).coerceIn(0f, 1f) * (1f - ((t - 0.80f) / 0.05f).coerceIn(0f, 1f))
            else -> 0f
        }
        if (beamDown > 0f) drawAbductionBeam(c, ufoX, ufoY + e.scale * 0.17f, landX, landY, beamDown)

        // Alien descends, explores for several seconds, and is lifted back into the saucer.
        val descend = ((t - 0.30f) / 0.12f).coerceIn(0f, 1f)
        val walk = ((t - 0.42f) / 0.27f).coerceIn(0f, 1f)
        val lift = ((t - 0.69f) / 0.13f).coerceIn(0f, 1f)
        val alienVisible = when {
            t in 0.30f..0.82f -> 1f
            else -> 0f
        }
        if (alienVisible > 0f) {
            val ax: Float
            val ay: Float
            when {
                t < 0.42f -> {
                    ax = landX
                    ay = lerp(parkedY + e.scale * 0.20f, landY, ease(descend))
                }
                t < 0.69f -> {
                    val arc = sin(walk * PI.toFloat()) * e.scale * 0.18f
                    ax = landX + (walk - 0.35f) * e.scale * 2.2f
                    ay = landY - arc
                }
                else -> {
                    ax = lerp(landX + e.scale * 0.7f, ufoX, ease(lift))
                    ay = lerp(landY, parkedY + e.scale * 0.20f, ease(lift))
                }
            }
            drawSmallAlien(c, ax, ay, e.scale * 0.28f, alienVisible * ufoAlpha, walk, t in 0.42f..0.69f)
        }
        drawUfo(c, ufoX, ufoY, e.scale * 1.2f, ufoAlpha, sin(t * PI.toFloat() * 2f) * 2.5f)
    }

    private fun drawAbductionBeam(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, amount: Float) {
        val alpha = (amount * 110f).toInt().coerceIn(0, 110)
        path.reset()
        path.moveTo(x0 - density * 1.5f, y0)
        path.lineTo(x0 + density * 1.5f, y0)
        path.lineTo(x1 + density * 15f, y1)
        path.lineTo(x1 - density * 15f, y1)
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((alpha * 0.52f).toInt(), 124, 218, 255)
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density * 1.2f
        paint.color = Color.argb((alpha * 0.68f).toInt(), 166, 235, 255)
        c.drawLine(x0, y0, x1, y1, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((alpha * 0.35f).toInt(), 143, 220, 255)
        c.drawCircle(x1, y1, density * (5f + 5f * amount), paint)
    }

    private fun drawUfo(c: Canvas, x: Float, y: Float, s: Float, fade: Float, tilt: Float) {
        val a = (fade * 255f).toInt().coerceIn(0, 255)
        if (a <= 0) return
        c.save()
        c.translate(x, y)
        c.rotate(tilt)
        paint.shader = ufoHalo
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((a * 0.34f).toInt(), 102, 204, 255)
        c.drawCircle(0f, 0f, s * 1.55f, paint)
        paint.shader = null
        paint.color = Color.argb((a * 0.95f).toInt(), 55, 82, 112)
        c.drawOval(-s, -s * 0.18f, s, s * 0.40f, paint)
        paint.color = Color.argb((a * 0.92f).toInt(), 154, 185, 209)
        c.drawOval(-s * 0.82f, -s * 0.24f, s * 0.82f, s * 0.26f, paint)
        paint.color = Color.argb((a * 0.88f).toInt(), 83, 157, 195)
        c.drawOval(-s * 0.39f, -s * 0.57f, s * 0.39f, s * 0.08f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(0.7f * density, s * 0.035f)
        paint.color = Color.argb((a * 0.72f).toInt(), 200, 232, 255)
        c.drawOval(-s, -s * 0.18f, s, s * 0.40f, paint)
        paint.style = Paint.Style.FILL
        for (i in -2..2) {
            val light = if ((SystemClock.uptimeMillis() / 180L + i * 3) % 4L == 0L) 255 else 160
            paint.color = Color.argb((a * 0.75f).toInt(), 105, light, 255)
            c.drawCircle(i * s * 0.34f, s * 0.28f, s * 0.045f, paint)
        }
        c.restore()
    }

    private fun drawSmallAlien(c: Canvas, x: Float, y: Float, s: Float, fade: Float, walk: Float, walking: Boolean) {
        val a = (fade * 255f).toInt().coerceIn(0, 255)
        if (a <= 0) return
        c.save()
        c.translate(x, y)
        val bob = if (walking) abs(sin(walk * PI.toFloat() * 12f)) * s * 0.10f else 0f
        c.translate(0f, -bob)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((a * 0.34f).toInt(), 117, 255, 183)
        c.drawCircle(0f, 0f, s * 1.85f, paint)
        paint.color = Color.argb(a, 91, 190, 125)
        c.drawOval(-s * 0.54f, -s * 0.56f, s * 0.54f, s * 0.52f, paint)
        paint.color = Color.argb(a, 5, 20, 26)
        c.drawOval(-s * 0.39f, -s * 0.17f, -s * 0.11f, s * 0.24f, paint)
        c.drawOval(s * 0.11f, -s * 0.17f, s * 0.39f, s * 0.24f, paint)
        paint.color = Color.argb((a * 0.82f).toInt(), 228, 255, 239)
        c.drawCircle(-s * 0.27f, -s * 0.08f, s * 0.045f, paint)
        c.drawCircle(s * 0.23f, -s * 0.08f, s * 0.045f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(0.65f * density, s * 0.075f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.argb(a, 87, 173, 111)
        val legSwing = if (walking) sin(walk * PI.toFloat() * 12f) * s * 0.19f else 0f
        c.drawLine(-s * 0.20f, s * 0.42f, -s * 0.24f + legSwing, s * 0.83f, paint)
        c.drawLine(s * 0.20f, s * 0.42f, s * 0.24f - legSwing, s * 0.83f, paint)
        c.restore()
    }

    private fun drawShip(c: Canvas, x: Float, y: Float, s: Float, fade: Float, rotation: Float) {
        val a = (fade * 255f).toInt().coerceIn(0, 255)
        if (a <= 0) return
        c.save()
        c.translate(x, y)
        c.rotate(rotation)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = s * 0.28f
        paint.color = Color.argb((a * 0.13f).toInt(), 80, 188, 255)
        c.drawLine(-s * 0.65f, 0f, -s * 1.65f, 0f, paint)
        paint.strokeWidth = s * 0.10f
        paint.color = Color.argb((a * 0.58f).toInt(), 111, 226, 255)
        c.drawLine(-s * 0.78f, 0f, -s * 1.43f, 0f, paint)
        path.reset()
        path.moveTo(s * 1.50f, 0f)
        path.lineTo(s * 0.40f, -s * 0.28f)
        path.lineTo(s * 0.12f, -s * 0.68f)
        path.lineTo(-s * 0.22f, -s * 0.48f)
        path.lineTo(-s * 0.98f, -s * 0.39f)
        path.lineTo(-s * 0.70f, 0f)
        path.lineTo(-s * 0.98f, s * 0.39f)
        path.lineTo(-s * 0.22f, s * 0.48f)
        path.lineTo(s * 0.12f, s * 0.68f)
        path.lineTo(s * 0.40f, s * 0.28f)
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((a * 0.92f).toInt(), 13, 32, 51)
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(0.75f * density, s * 0.025f)
        paint.color = Color.argb((a * 0.85f).toInt(), 129, 213, 246)
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((a * 0.94f).toInt(), 78, 208, 247)
        c.drawOval(s * 0.08f, -s * 0.13f, s * 0.62f, s * 0.13f, paint)
        c.restore()
    }

    private fun drawMeteor(c: Canvas, x: Float, y: Float, size: Float, fade: Float, direction: Float) {
        val a = (fade * 255f).toInt().coerceIn(0, 255)
        if (a <= 0) return
        val dx = cos(direction) * size * 8f
        val dy = sin(direction) * size * 8f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(0.65f * density, size * 0.28f)
        paint.color = Color.argb((a * 0.18f).toInt(), 138, 194, 255)
        c.drawLine(x - dx, y - dy, x, y, paint)
        paint.strokeWidth = max(0.45f * density, size * 0.08f)
        paint.color = Color.argb(a, 211, 235, 255)
        c.drawLine(x - dx * 0.65f, y - dy * 0.65f, x, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(a, 240, 248, 255)
        c.drawCircle(x, y, max(0.55f * density, size * 0.22f), paint)
    }

    private fun drawLaser(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, fade: Float, color: Int, width: Float) {
        val a = (fade * 255f).toInt().coerceIn(0, 255)
        if (a <= 0) return
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = max(width * 2.6f, density * 2.5f)
        paint.color = Color.argb((a * 0.18f).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        c.drawLine(x0, y0, x1, y1, paint)
        paint.strokeWidth = max(width * 0.65f, density * 0.8f)
        paint.color = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        c.drawLine(x0, y0, x1, y1, paint)
    }

    private fun drawAsteroid(c: Canvas, x: Float, y: Float, size: Float, fade: Float, seed: Int) {
        val a = (fade * 255f).toInt().coerceIn(0, 255)
        if (a <= 0) return
        val r = Random(seed)
        c.save()
        c.translate(x, y)
        c.rotate(r.nextFloat() * 360f)
        path.reset()
        repeat(8) { i ->
            val angle = i * PI.toFloat() / 4f
            val radius = size * (0.78f + r.nextFloat() * 0.38f)
            val px = cos(angle) * radius
            val py = sin(angle) * radius * 0.72f
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((a * 0.82f).toInt(), 79, 94, 111)
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(0.5f * density, size * 0.035f)
        paint.color = Color.argb((a * 0.64f).toInt(), 167, 187, 207)
        c.drawPath(path, paint)
        c.restore()
    }

    private fun cubic(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, t: Float): Pair<Float, Float> {
        val u = 1f - t
        val uu = u * u
        val tt = t * t
        val x = uu * u * x0 + 3f * uu * t * x1 + 3f * u * tt * x2 + tt * t * x3
        val y = uu * u * y0 + 3f * uu * t * y1 + 3f * u * tt * y2 + tt * t * y3
        return x to y
    }

    private fun angle(a: Pair<Float, Float>, b: Pair<Float, Float>): Float = Math.toDegrees(
        kotlin.math.atan2((b.second - a.second).toDouble(), (b.first - a.first).toDouble())
    ).toFloat()

    private fun edgeFade(t: Float, edge: Float): Float = min((t / edge).coerceIn(0f, 1f), ((1f - t) / edge).coerceIn(0f, 1f))
    private fun ease(value: Float): Float { val v = value.coerceIn(0f, 1f); return v * v * (3f - 2f * v) }
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun alphaColor(alpha: Float, red: Int, green: Int, blue: Int): Int = Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), red, green, blue)

    companion object {
        private const val FRAME_DELAY_MS = 33L
    }
}
