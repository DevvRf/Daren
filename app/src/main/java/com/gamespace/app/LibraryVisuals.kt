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
        if (qualitySetting == LibraryAnimationSettings.Quality.OFF || qualitySetting == LibraryAnimationSettings.Quality.LOW) return
        val duration = if (qualitySetting == LibraryAnimationSettings.Quality.HIGH) 3200L else 5200L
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
class NeonXView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var animator: ValueAnimator? = null
    fun start(quality: LibraryAnimationSettings.Quality) {
        stop(); if (quality == LibraryAnimationSettings.Quality.OFF || quality == LibraryAnimationSettings.Quality.LOW) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (quality == LibraryAnimationSettings.Quality.HIGH) 2600L else 4200L
            repeatCount = ValueAnimator.INFINITE; addUpdateListener { phase = it.animatedValue as Float; invalidate() }; start()
        }
    }
    fun stop() { animator?.cancel(); animator = null }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w=width.toFloat(); val h=height.toFloat(); if(w<=0||h<=0)return
        val cx=w/2; val cy=h/2; val size=min(w,h)*.34f
        paint.style=Paint.Style.STROKE; paint.strokeWidth=size*.20f; paint.strokeCap=Paint.Cap.SQUARE
        paint.color=Color.rgb(55,55,62); canvas.drawLine(cx-size,cy-size,cx+size,cy+size,paint); canvas.drawLine(cx+size,cy-size,cx-size,cy+size,paint)
        paint.color=Color.rgb(125,20,38); paint.strokeWidth=size*.075f
        canvas.drawLine(cx-size,cy-size,cx+size,cy+size,paint); canvas.drawLine(cx+size,cy-size,cx-size,cy+size,paint)
        paint.color=Color.rgb(255,23,68); paint.strokeWidth=size*.035f
        val t=phase
        val path=Path().apply { moveTo(cx-size+(2*size*t),cy-size+(2*size*t)); lineTo(cx-size+(2*size*t)+size*.13f,cy-size+(2*size*t)+size*.13f) }
        canvas.drawPath(path,paint)
    }
}

/** Graph plots only the samples supplied by successful TCP measurements. */
class PingHistoryGraph @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val values = mutableListOf<Long>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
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
        paint.color=0xFFFF1744.toInt(); paint.strokeWidth=2.5f; paint.style=Paint.Style.STROKE; canvas.drawPath(path,paint)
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
