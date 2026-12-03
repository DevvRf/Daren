package com.gamespace.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.max
import kotlin.math.min

/** Premium swipe-to-launch control. Completion is emitted once per successful gesture. */
class SwipeLaunchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onSwipeStarted()
        fun onSwipeProgress(progress: Float)
        fun onSwipeCancelled()
        fun onSwipeCompleted()
    }

    var listener: Listener? = null
    var isEnabledForLaunch: Boolean = true
        set(value) {
            field = value
            if (!value) animateProgress(0f)
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val track = RectF()
    private val handle = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        color = Color.rgb(255, 23, 68)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.rgb(255, 75, 105)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 12f * density
        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(185, 185, 195)
        textAlign = Paint.Align.CENTER
        textSize = 8f * density
    }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val boltGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 20, 65)
        style = Paint.Style.STROKE
        strokeWidth = 7f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        alpha = 150
    }
    private val boltPath = Path()

    private var progress = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var completed = false
    private var animator: ValueAnimator? = null
    private val threshold = 0.92f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = (62f * density).toInt()
        val h = resolveSize(desiredH, heightMeasureSpec)
        val w = resolveSize(420, widthMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 3f * density
        track.set(inset, inset, width - inset, height - inset)
        val radius = height / 2f

        trackPaint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(Color.rgb(24, 8, 15), Color.rgb(12, 12, 17), Color.rgb(26, 5, 12)),
            null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(track, radius, radius, trackPaint)
        trackPaint.shader = null
        borderPaint.alpha = if (isEnabledForLaunch) 230 else 65
        canvas.drawRoundRect(track, radius, radius, borderPaint)

        val pad = 5f * density
        val handleSize = height - pad * 2f
        val travel = max(0f, width - pad * 2f - handleSize)
        val handleLeft = pad + travel * progress
        val fillRect = RectF(track.left + 2f, track.top + 2f, handleLeft + handleSize * .62f, track.bottom - 2f)
        if (progress > 0.005f) {
            fillPaint.shader = LinearGradient(fillRect.left, 0f, fillRect.right.coerceAtLeast(fillRect.left + 1f), 0f,
                intArrayOf(Color.argb(35, 255, 23, 68), Color.argb(145, 255, 23, 68)), null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(fillRect, radius, radius, fillPaint)
            fillPaint.shader = null
            val boltX = handleLeft + handleSize * .52f
            boltPath.reset()
            boltPath.moveTo(boltX - 4f * density, height * .25f)
            boltPath.lineTo(boltX + 1f * density, height * .43f)
            boltPath.lineTo(boltX - 3f * density, height * .43f)
            boltPath.lineTo(boltX + 5f * density, height * .72f)
            canvas.drawPath(boltPath, boltGlow)
            canvas.drawPath(boltPath, boltPaint)
        }

        handle.set(handleLeft, pad, handleLeft + handleSize, height - pad)
        val alpha = if (isEnabledForLaunch) 255 else 100
        glowPaint.alpha = (80 + 130 * progress).toInt().coerceIn(0, 220) * alpha / 255
        glowPaint.setShadowLayer((5f + 9f * progress) * density, 0f, 0f, Color.rgb(255, 20, 65))
        canvas.drawRoundRect(handle, handleSize * .42f, handleSize * .42f, glowPaint)
        glowPaint.clearShadowLayer()
        val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isEnabledForLaunch) Color.rgb(255, 23, 68) else Color.DKGRAY
        }
        canvas.drawRoundRect(handle, handleSize * .42f, handleSize * .42f, handlePaint)

        val centerX = width / 2f
        val labelAlpha = ((1f - progress * 1.3f).coerceIn(.12f, 1f) * alpha).toInt()
        textPaint.alpha = labelAlpha
        subPaint.alpha = labelAlpha
        val label = if (!isEnabledForLaunch) "GAME TIDAK TERSEDIA" else if (completed) "LAUNCHING..." else "SWIPE TO LAUNCH"
        canvas.drawText(label, centerX, height * .43f, textPaint)
        canvas.drawText("GESER KE KANAN UNTUK MEMULAI", centerX, height * .68f, subPaint)

        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val cx = handle.centerX()
        val cy = handle.centerY()
        val arrow = Path().apply {
            moveTo(cx - 3f * density, cy - 7f * density)
            lineTo(cx + 4f * density, cy)
            lineTo(cx - 3f * density, cy + 7f * density)
        }
        canvas.drawPath(arrow, arrowPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabledForLaunch) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animator?.cancel()
                downX = event.x
                downY = event.y
                val handleSize = height - 10f * density
                val travel = max(1f, width - 10f * density - handleSize)
                val handleLeft = 5f * density + travel * progress
                if (event.x < handleLeft - 4f * density || event.x > handleLeft + handleSize + 12f * density) return false
                dragging = true
                completed = false
                listener?.onSwipeStarted()
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val dx = event.x - downX
                val handleSize = height - 10f * density
                val travel = max(1f, width - 10f * density - handleSize)
                val next = (progress + dx / travel).coerceIn(0f, 1f)
                setProgressInternal(next)
                downX = event.x
                downY = event.y
                listener?.onSwipeProgress(progress)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                val wasCancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!wasCancelled && progress >= threshold && !completed) {
                    completed = true
                    animateProgress(1f) {
                        listener?.onSwipeCompleted()
                    }
                } else {
                    listener?.onSwipeCancelled()
                    animateProgress(0f)
                }
                performClick()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun reset() {
        completed = false
        animateProgress(0f)
    }

    private fun setProgressInternal(value: Float) {
        progress = value.coerceIn(0f, 1f)
        invalidate()
    }

    private fun animateProgress(target: Float, end: (() -> Unit)? = null) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = (160L + 260L * kotlin.math.abs(target - progress)).toLong()
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                setProgressInternal(it.animatedValue as Float)
                listener?.onSwipeProgress(progress)
            }
            if (end != null) addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (animator === animation) end()
                }
            })
            start()
        }
    }
}
