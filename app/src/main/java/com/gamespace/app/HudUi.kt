package com.gamespace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.sin

/** Palet warna Game Suite HUD. */
object HudTheme {
    val BG_DEEP = Color.parseColor("#08090D")
    val PANEL = Color.parseColor("#E615151D")
    val ACCENT = Color.parseColor("#FF174F")
    val ACCENT_DIM = Color.parseColor("#A70D32")
    val TEXT = Color.WHITE
    val TEXT_DIM = Color.parseColor("#92929D")
    val OFF_TRACK = Color.parseColor("#3A3A46")
    val TILE = Color.parseColor("#CC1E1E28")
    val DIVIDER = Color.parseColor("#26FFFFFF")
}

/** Bingkai panel: sudut terpotong (chamfer) + garis neon merah + glow tipis. */
class HudFrameDrawable(
    private val cutPx: Float,
    private val strokePx: Float,
    fillColor: Int = HudTheme.PANEL
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = fillColor }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = strokePx; color = HudTheme.ACCENT
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = strokePx * 3f; color = Color.argb(48, 255, 23, 79)
    }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val i = strokePx * 1.5f
        val l = b.left + i
        val t = b.top + i
        val r = b.right - i
        val bt = b.bottom - i
        val c = cutPx
        path.reset()
        path.moveTo(l + c, t)
        path.lineTo(r, t)
        path.lineTo(r, bt - c)
        path.lineTo(r - c, bt)
        path.lineTo(l, bt)
        path.lineTo(l, t + c)
        path.close()
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, glowPaint)
        canvas.drawPath(path, linePaint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

enum class HudIcon {
    SUN, CROSSHAIR, BARS, DND, AWAKE, ROTATE, SPEAKER, CAMERA, RECORD, MIC, STOPWATCH, GAMEPAD, NOTE,
    FPS, THERMO, CPU, RAM, SCREEN, GEAR, CHEV_UP, CHEV_DOWN, DCHEV_RIGHT, DCHEV_LEFT
}

/** Ikon garis geometris yang digambar lewat Canvas (tanpa file aset). */
class HudIconView(context: Context, icon: HudIcon, tint: Int = HudTheme.ACCENT) : View(context) {
    var icon: HudIcon = icon
        set(value) { field = value; invalidate() }
    var tint: Int = tint
        set(value) { field = value; invalidate() }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 2f
    }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        stroke.color = tint
        fillP.color = tint
        canvas.save()
        canvas.translate((width - s) / 2f, (height - s) / 2f)
        canvas.scale(s / 24f, s / 24f)
        when (icon) {
            HudIcon.SUN -> {
                canvas.drawCircle(12f, 12f, 4f, stroke)
                for (i in 0 until 8) {
                    val a = Math.PI / 4 * i
                    val c = cos(a).toFloat()
                    val sn = sin(a).toFloat()
                    canvas.drawLine(12f + 7f * c, 12f + 7f * sn, 12f + 10f * c, 12f + 10f * sn, stroke)
                }
            }
            HudIcon.CROSSHAIR -> {
                canvas.drawCircle(12f, 12f, 6f, stroke)
                canvas.drawLine(12f, 2f, 12f, 8f, stroke)
                canvas.drawLine(12f, 16f, 12f, 22f, stroke)
                canvas.drawLine(2f, 12f, 8f, 12f, stroke)
                canvas.drawLine(16f, 12f, 22f, 12f, stroke)
            }
            HudIcon.BARS -> {
                rect.set(4f, 13f, 8f, 21f); canvas.drawRoundRect(rect, 1f, 1f, fillP)
                rect.set(10f, 8f, 14f, 21f); canvas.drawRoundRect(rect, 1f, 1f, fillP)
                rect.set(16f, 3f, 20f, 21f); canvas.drawRoundRect(rect, 1f, 1f, fillP)
            }
            HudIcon.DND -> {
                canvas.drawCircle(12f, 12f, 8f, stroke)
                canvas.drawLine(6.5f, 17.5f, 17.5f, 6.5f, stroke)
            }
            HudIcon.AWAKE -> {
                rect.set(2f, 7f, 22f, 17f); canvas.drawOval(rect, stroke)
                canvas.drawCircle(12f, 12f, 3f, fillP)
            }
            HudIcon.ROTATE -> {
                rect.set(4f, 4f, 20f, 20f); canvas.drawArc(rect, -60f, 270f, false, stroke)
                canvas.drawLine(5f, 8f, 5f, 3f, stroke)
                canvas.drawLine(5f, 8f, 10f, 8f, stroke)
            }
            HudIcon.SPEAKER -> {
                path.reset()
                path.moveTo(4f, 9f); path.lineTo(8f, 9f); path.lineTo(13f, 5f)
                path.lineTo(13f, 19f); path.lineTo(8f, 15f); path.lineTo(4f, 15f); path.close()
                canvas.drawPath(path, stroke)
                rect.set(11f, 8f, 19f, 16f); canvas.drawArc(rect, -45f, 90f, false, stroke)
                rect.set(9f, 4f, 23f, 20f); canvas.drawArc(rect, -45f, 90f, false, stroke)
            }
            HudIcon.CAMERA -> {
                rect.set(3f, 7f, 21f, 19f); canvas.drawRoundRect(rect, 2f, 2f, stroke)
                canvas.drawCircle(12f, 13f, 3.5f, stroke)
                path.reset()
                path.moveTo(9f, 7f); path.lineTo(10.5f, 4.5f); path.lineTo(13.5f, 4.5f); path.lineTo(15f, 7f)
                canvas.drawPath(path, stroke)
            }
            HudIcon.RECORD -> {
                canvas.drawCircle(12f, 12f, 8f, stroke)
                canvas.drawCircle(12f, 12f, 4f, fillP)
            }
            HudIcon.MIC -> {
                rect.set(9f, 3f, 15f, 13f); canvas.drawRoundRect(rect, 3f, 3f, stroke)
                rect.set(6f, 7f, 18f, 18f); canvas.drawArc(rect, 0f, 180f, false, stroke)
                canvas.drawLine(12f, 18f, 12f, 21f, stroke)
                canvas.drawLine(9f, 21f, 15f, 21f, stroke)
            }
            HudIcon.STOPWATCH -> {
                canvas.drawCircle(12f, 13.5f, 7.5f, stroke)
                canvas.drawLine(12f, 13.5f, 12f, 9.5f, stroke)
                canvas.drawLine(10f, 3f, 14f, 3f, stroke)
                canvas.drawLine(12f, 3f, 12f, 6f, stroke)
                canvas.drawLine(18.5f, 6.5f, 19.8f, 5.2f, stroke)
            }
            HudIcon.GAMEPAD -> {
                rect.set(2f, 8f, 22f, 18f); canvas.drawRoundRect(rect, 5f, 5f, stroke)
                canvas.drawLine(6f, 13f, 10f, 13f, stroke)
                canvas.drawLine(8f, 11f, 8f, 15f, stroke)
                canvas.drawCircle(15.5f, 12.5f, 1f, fillP)
                canvas.drawCircle(18.5f, 14.5f, 1f, fillP)
            }
            HudIcon.NOTE -> {
                rect.set(5f, 3f, 19f, 21f); canvas.drawRoundRect(rect, 2f, 2f, stroke)
                canvas.drawLine(8f, 9f, 16f, 9f, stroke)
                canvas.drawLine(8f, 13f, 16f, 13f, stroke)
                canvas.drawLine(8f, 17f, 13f, 17f, stroke)
            }
            HudIcon.FPS -> {
                rect.set(3f, 5f, 21f, 23f); canvas.drawArc(rect, 180f, 180f, false, stroke)
                canvas.drawLine(12f, 14f, 17f, 9f, stroke)
                canvas.drawCircle(12f, 14f, 1.2f, fillP)
            }
            HudIcon.THERMO -> {
                rect.set(10f, 3f, 14f, 14f); canvas.drawRoundRect(rect, 2f, 2f, stroke)
                canvas.drawCircle(12f, 17.5f, 3.5f, fillP)
            }
            HudIcon.CPU -> {
                rect.set(6f, 6f, 18f, 18f); canvas.drawRoundRect(rect, 2f, 2f, stroke)
                rect.set(10f, 10f, 14f, 14f); canvas.drawRoundRect(rect, 0.5f, 0.5f, stroke)
                for (p in floatArrayOf(9f, 15f)) {
                    canvas.drawLine(p, 3f, p, 6f, stroke)
                    canvas.drawLine(p, 18f, p, 21f, stroke)
                    canvas.drawLine(3f, p, 6f, p, stroke)
                    canvas.drawLine(18f, p, 21f, p, stroke)
                }
            }
            HudIcon.RAM -> {
                rect.set(3f, 7f, 21f, 15f); canvas.drawRoundRect(rect, 1.5f, 1.5f, stroke)
                for (x in floatArrayOf(6f, 10f, 14f, 18f)) canvas.drawLine(x, 15f, x, 18f, stroke)
            }
            HudIcon.SCREEN -> {
                rect.set(4f, 5f, 20f, 17f); canvas.drawRoundRect(rect, 2f, 2f, stroke)
                canvas.drawLine(9f, 20f, 15f, 20f, stroke)
                canvas.drawLine(12f, 17f, 12f, 20f, stroke)
            }
            HudIcon.GEAR -> {
                canvas.drawCircle(12f, 12f, 3f, stroke)
                canvas.drawCircle(12f, 12f, 7f, stroke)
                for (i in 0 until 8) {
                    val a = Math.PI / 4 * i
                    val c = cos(a).toFloat()
                    val sn = sin(a).toFloat()
                    canvas.drawLine(12f + 7f * c, 12f + 7f * sn, 12f + 10f * c, 12f + 10f * sn, stroke)
                }
            }
            HudIcon.CHEV_UP -> poly(canvas, 6f, 15f, 12f, 9f, 18f, 15f)
            HudIcon.CHEV_DOWN -> poly(canvas, 6f, 9f, 12f, 15f, 18f, 9f)
            HudIcon.DCHEV_RIGHT -> {
                poly(canvas, 4f, 6f, 10f, 12f, 4f, 18f)
                poly(canvas, 12f, 6f, 18f, 12f, 12f, 18f)
            }
            HudIcon.DCHEV_LEFT -> {
                poly(canvas, 20f, 6f, 14f, 12f, 20f, 18f)
                poly(canvas, 12f, 6f, 6f, 12f, 12f, 18f)
            }
        }
        canvas.restore()
    }

    private fun poly(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        path.reset()
        path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3)
        c.drawPath(path, stroke)
    }
}

/** Toggle neon. Tidak clickable sendiri; baris induk yang menangani ketukan. */
class NeonToggleView(context: Context) : View(context) {
    var checked: Boolean = false
        set(value) { field = value; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density
        setMeasuredDimension((38 * d).toInt(), (20 * d).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        p.style = Paint.Style.FILL
        p.color = if (checked) HudTheme.ACCENT else HudTheme.OFF_TRACK
        r.set(0f, 0f, w, h)
        canvas.drawRoundRect(r, h / 2f, h / 2f, p)
        p.color = if (checked) Color.WHITE else Color.parseColor("#B8B8C2")
        val cx = if (checked) w - h / 2f else h / 2f
        canvas.drawCircle(cx, h / 2f, h / 2f - 3f * d, p)
    }
}

class ToggleRow(val root: LinearLayout, val toggle: NeonToggleView)

class ToolButton(val root: LinearLayout, val icon: HudIconView, val label: TextView, val value: TextView)

/** Pembuat komponen HUD supaya gaya konsisten. */
class HudKit(private val ctx: Context) {
    private val d = ctx.resources.displayMetrics.density

    fun dp(v: Float): Int = (v * d + 0.5f).toInt()

    fun text(sp: Float, color: Int = HudTheme.TEXT, bold: Boolean = false): TextView = TextView(ctx).apply {
        textSize = sp
        setTextColor(color)
        includeFontPadding = false
        maxLines = 1
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    fun icon(i: HudIcon, sizeDp: Float, tint: Int = HudTheme.ACCENT): HudIconView =
        HudIconView(ctx, i, tint).apply { layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)) }

    fun frame(cutDp: Float = 9f): Drawable = HudFrameDrawable(dp(cutDp).toFloat(), maxOf(1f, d))

    fun divider(): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, dp(1f))).apply {
            topMargin = dp(4f); bottomMargin = dp(4f)
        }
        setBackgroundColor(HudTheme.DIVIDER)
    }

    fun slider(max: Int, progress: Int, onUser: (Int) -> Unit): SeekBar {
        val track = GradientDrawable().apply {
            cornerRadius = dp(2f).toFloat(); setColor(Color.parseColor("#33FFFFFF")); setSize(-1, dp(4f))
        }
        val fill = GradientDrawable().apply {
            cornerRadius = dp(2f).toFloat(); setColor(HudTheme.ACCENT); setSize(-1, dp(4f))
        }
        val layers = LayerDrawable(arrayOf<Drawable>(track, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)))
        layers.setId(0, android.R.id.background)
        layers.setId(1, android.R.id.progress)
        val thumbDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(dp(2f), HudTheme.ACCENT)
            setSize(dp(15f), dp(15f))
        }
        return SeekBar(ctx).apply {
            this.max = max
            this.progress = progress.coerceIn(0, max)
            progressDrawable = layers
            thumb = thumbDrawable
            splitTrack = false
            setPadding(dp(8f), 0, dp(8f), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) onUser(p)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    sb?.parent?.requestDisallowInterceptTouchEvent(true)
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
    }

    fun toggleRow(icon: HudIcon?, label: String, onClick: () -> Unit, onGear: (() -> Unit)? = null): ToggleRow {
        val toggle = NeonToggleView(ctx)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(34f)
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            setOnClickListener { onClick() }
        }
        if (icon != null) {
            row.addView(icon(icon, 16f).also {
                (it.layoutParams as LinearLayout.LayoutParams).rightMargin = dp(8f)
            })
        }
        row.addView(text(12f).apply { text = label }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (onGear != null) {
            val gear = icon(HudIcon.GEAR, 15f, HudTheme.TEXT_DIM)
            (gear.layoutParams as LinearLayout.LayoutParams).rightMargin = dp(8f)
            gear.setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            gear.setOnClickListener { onGear() }
            row.addView(gear)
        }
        row.addView(toggle)
        return ToggleRow(row, toggle)
    }

    fun toolButton(icon: HudIcon, label: String, onClick: () -> Unit, onLong: (() -> Unit)? = null, dim: Boolean = false): ToolButton {
        val bg = GradientDrawable().apply {
            cornerRadius = dp(10f).toFloat()
            setColor(HudTheme.TILE)
            setStroke(maxOf(1, dp(1f)), if (dim) HudTheme.OFF_TRACK else HudTheme.ACCENT_DIM)
        }
        val tint = if (dim) HudTheme.TEXT_DIM else HudTheme.ACCENT
        val iconView = icon(icon, 22f, tint)
        val labelView = text(10f, if (dim) HudTheme.TEXT_DIM else HudTheme.TEXT).apply { text = label; gravity = Gravity.CENTER }
        val valueView = text(10f, HudTheme.ACCENT, true).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = bg
            minimumHeight = dp(62f)
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }
        (iconView.layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(4f)
        root.addView(iconView)
        root.addView(labelView)
        root.addView(valueView)
        return ToolButton(root, iconView, labelView, valueView)
    }
}
