package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min

/** Animation preference shared by Library visuals. */
object LibraryAnimationSettings {
    private const val PREFS = "library_visuals"
    private const val KEY = "quality"
    enum class Quality { HIGH, MEDIUM, LOW, OFF }
    fun get(context: Context): Quality = try {
        Quality.valueOf(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "MEDIUM") ?: "MEDIUM")
    } catch (_: Exception) { Quality.MEDIUM }
    fun set(context: Context, quality: Quality) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, quality.name).apply()
    }
}

/** Radar sweep is decorative; signal pulse is triggered only by a real sample. */
class PingRadarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var angle = 0f
    private var quality = PingMonitor.PingQuality.UNKNOWN
    private var pulse = 0f
    private var animator: ValueAnimator? = null

    fun setReading(reading: PingReading) {
        quality = reading.quality
        pulse = 1f
        invalidate()
    }
    fun start(qualitySetting: LibraryAnimationSettings.Quality) {
        stop()
        if (qualitySetting == LibraryAnimationSettings.Quality.OFF || !ValueAnimator.areAnimatorsEnabled()) {
            angle = 0f
            invalidate()
            return
        }
        val duration = when (qualitySetting) {
            LibraryAnimationSettings.Quality.HIGH -> 4200L
            LibraryAnimationSettings.Quality.MEDIUM -> 6400L
            LibraryAnimationSettings.Quality.LOW -> 9000L
            LibraryAnimationSettings.Quality.OFF -> return
        }
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            this.duration = duration; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { angle = it.animatedValue as Float; pulse = (pulse - 0.025f).coerceAtLeast(0f); invalidate() }
            start()
        }
    }
    fun stop() { animator?.cancel(); animator = null }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = min(width, height).toFloat(); if (s <= 0f) return
        val cx = width / 2f; val cy = height / 2f; val r = s * .43f
        val color = when (quality) { PingMonitor.PingQuality.GOOD -> Color.rgb(60,220,170); PingMonitor.PingQuality.OK -> Color.rgb(245,190,70); PingMonitor.PingQuality.BAD -> Color.rgb(255,45,75); else -> Color.GRAY }
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.2f; paint.color = 0x55777777
        for (f in floatArrayOf(.33f,.66f,1f)) canvas.drawCircle(cx, cy, r*f, paint)
        canvas.drawLine(cx-r,cy,cx+r,cy,paint); canvas.drawLine(cx,cy-r,cx,cy+r,paint)
        paint.color = color; paint.strokeWidth = 2f
        canvas.drawArc(cx-r,cy-r,cx+r,cy+r,angle,52f,false,paint)
        paint.style = Paint.Style.FILL; paint.alpha = (pulse*110).toInt().coerceIn(0,110)
        canvas.drawCircle(cx,cy,r*.92f,paint); paint.alpha = 255
        canvas.drawCircle(cx,cy,4f,paint)
    }
}

/** Lightweight animated metallic X emblem for the Library's visual column. */
/** Transparent GS monogram rendered as vector paths with a restrained holographic scan loop. */
class GsHologramView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val top = Path()
    private val left = Path()
    private val right = Path()
    private val core = Path()
    private var phase = 0f
    private var animator: ValueAnimator? = null

    fun start(quality: LibraryAnimationSettings.Quality) {
        stop()
        if (quality == LibraryAnimationSettings.Quality.OFF || !ValueAnimator.areAnimatorsEnabled()) {
            phase = 0.5f
            invalidate()
            return
        }
        val duration = when (quality) {
            LibraryAnimationSettings.Quality.HIGH -> 4200L
            LibraryAnimationSettings.Quality.MEDIUM -> 6200L
            LibraryAnimationSettings.Quality.LOW -> 9000L
            LibraryAnimationSettings.Quality.OFF -> return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    fun stop() { animator?.cancel(); animator = null }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (animator == null) start(LibraryAnimationSettings.get(context)) }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val save = canvas.save()
        val scale = min(w / 112f, h / 76f)
        canvas.translate((w - 112f * scale) / 2f, (h - 76f * scale) / 2f)
        canvas.scale(scale, scale)

        val pulse = 0.72f + 0.28f * kotlin.math.sin(phase * Math.PI * 2.0).toFloat().let { kotlin.math.abs(it) }
        val red = Color.rgb(255, 52, 72)
        val amber = Color.rgb(246, 193, 74)

        top.reset()
        top.moveTo(56f, 9f); top.lineTo(91f, 29f); top.lineTo(56f, 49f); top.lineTo(21f, 29f); top.close()
        left.reset()
        left.moveTo(21f, 29f); left.lineTo(56f, 49f); left.lineTo(56f, 69f); left.lineTo(21f, 49f); left.close()
        right.reset()
        right.moveTo(91f, 29f); right.lineTo(56f, 49f); right.lineTo(56f, 69f); right.lineTo(91f, 49f); right.close()
        core.reset()
        core.moveTo(56f, 33f); core.lineTo(72f, 42f); core.lineTo(56f, 51f); core.lineTo(40f, 42f); core.close()

        fun drawPath(path: Path, color: Int, stroke: Float, glow: Float, alpha: Int) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeCap = Paint.Cap.SQUARE
            paint.strokeJoin = Paint.Join.BEVEL
            paint.color = color
            paint.alpha = alpha.coerceIn(0, 255)
            paint.setShadowLayer(glow, 0f, 0f, color)
            canvas.drawPath(path, paint)
            paint.clearShadowLayer()
        }

        // Three red glass faces preserve the reference cube silhouette.
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(24, 255, 54, 75)
        canvas.drawPath(top, paint)
        paint.color = Color.argb(18, 255, 45, 70)
        canvas.drawPath(left, paint)
        paint.color = Color.argb(30, 188, 13, 38)
        canvas.drawPath(right, paint)

        drawPath(top, red, 7.5f, 6f, 70)
        drawPath(left, red, 7.5f, 6f, 70)
        drawPath(right, red, 7.5f, 6f, 70)
        drawPath(top, red, 2.5f, 3f, (220 * pulse).toInt())
        drawPath(left, red, 2.5f, 3f, (220 * pulse).toInt())
        drawPath(right, red, 2.5f, 3f, (220 * pulse).toInt())
        drawPath(core, Color.rgb(255, 75, 83), 1.8f, 3f, (190 * pulse).toInt())

        // Amber anchor points and restrained orbit ticks echo the ARKCUBE app mark.
        paint.style = Paint.Style.FILL
        paint.color = amber
        canvas.drawCircle(56f, 9f, 2.8f, paint)
        canvas.drawCircle(56f, 69f, 2.8f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f
        paint.color = Color.argb((145 * pulse).toInt(), Color.red(amber), Color.green(amber), Color.blue(amber))
        val sweep = 12f + phase * 360f
        canvas.drawArc(RectF(4f, 1f, 108f, 75f), sweep, 28f, false, paint)
        canvas.drawArc(RectF(4f, 1f, 108f, 75f), sweep + 180f, 18f, false, paint)

        val scanY = 8f + phase * 60f
        paint.color = Color.argb((70 * pulse).toInt(), 255, 210, 115)
        canvas.drawLine(13f, scanY, 99f, scanY, paint)
        canvas.restoreToCount(save)
    }
}

/** Graph plots only the samples supplied by successful TCP measurements. */
class PingHistoryGraph @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val values = mutableListOf<Long>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var accentColor: Int = Color.rgb(255, 23, 68)
    fun setAccentColor(color: Int) { accentColor = color; invalidate() }
    fun submit(samples: List<Long>) { values.clear(); values.addAll(samples.takeLast(30)); invalidate() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left=paddingLeft.toFloat()+8f; val right=width-paddingRight.toFloat()-8f
        val top=paddingTop.toFloat()+8f; val bottom=height-paddingBottom.toFloat()-8f
        paint.color=0x55333333; paint.strokeWidth=1f; paint.style=Paint.Style.STROKE
        for(i in 0..3){ val y=top+(bottom-top)*i/3f; canvas.drawLine(left,y,right,y,paint) }
        if(values.size<2){ paint.color=0xFF999999.toInt(); paint.textSize=12f; paint.style=Paint.Style.FILL; canvas.drawText("Waiting for successful samples",left, (top+bottom)/2f,paint); return }
        val max=values.maxOrNull()?.coerceAtLeast(1L)?.toFloat() ?: 1f
        val path=Path(); values.forEachIndexed { i,v -> val x=left+(right-left)*i/(values.size-1).toFloat(); val y=bottom-(bottom-top)*(v/max).coerceIn(0f,1f); if(i==0)path.moveTo(x,y) else path.lineTo(x,y) }
        paint.color=accentColor; paint.strokeWidth=2.5f; paint.style=Paint.Style.STROKE; canvas.drawPath(path,paint)
    }
}

/** Displays Android's thermal severity level; it never converts status into a fake temperature. */
class ThermalStatusGaugeView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var severity: Int? = null
    fun setThermalStatus(status: Int?) { severity=status; invalidate() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s=min(width,height).toFloat(); if(s<=0f)return
        val stroke=s*.12f; val rect=android.graphics.RectF(stroke,stroke,s-stroke,s-stroke)
        paint.style=Paint.Style.STROKE; paint.strokeWidth=stroke; paint.strokeCap=Paint.Cap.ROUND
        paint.color=0x44333333; canvas.drawArc(rect,135f,270f,false,paint)
        val value=severity
        if(value!=null) {
            paint.color=when(value){0->Color.rgb(65,210,165);1->Color.rgb(90,205,150);2->Color.rgb(235,195,75);3->Color.rgb(245,145,55);else->Color.rgb(255,55,75)}
            canvas.drawArc(rect,135f,270f*(value.coerceIn(0,6)/6f),false,paint)
        }
        paint.style=Paint.Style.FILL; paint.color=Color.WHITE; paint.textAlign=Paint.Align.CENTER; paint.textSize=s*.22f
        canvas.drawText(value?.let { "T$it" } ?: "N/A",s/2f,s/2f+s*.07f,paint)
    }
}
