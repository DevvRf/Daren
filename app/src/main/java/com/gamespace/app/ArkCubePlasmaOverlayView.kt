package com.gamespace.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator

/** Full-screen ArcCube industrial titanium scene with a shared first-boot charge sequence. */
internal object ArkCubeBootSequence {
    private const val DURATION_MS = 4_000L
    private var startedAt = 0L
    private var completed = false

    @Synchronized fun reset() {
        startedAt = 0L
        completed = false
    }

    @Synchronized fun progress(): Float {
        if (completed) return 1f
        val now = SystemClock.uptimeMillis()
        if (startedAt == 0L) startedAt = now
        val value = ((now - startedAt).toFloat() / DURATION_MS).coerceIn(0f, 1f)
        if (value >= 1f) completed = true
        return value
    }

    @Synchronized fun finish() { completed = true }
}

internal class ArkCubePlasmaOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val renderer = ArkCubeReactorRenderer(context)
    private var charge = 0f
    private var ignition = 0f
    private var phase = 0f
    private var bootAnimator: ValueAnimator? = null
    private var loopAnimator: ValueAnimator? = null
    private var lastFrameRequestAt = 0L

    // The shared background is decorative: redraw at 30 fps rather than spending
    // a full frame budget on every 60/90/120 Hz panel refresh.
    private fun requestDecorativeFrame() {
        val now = SystemClock.uptimeMillis()
        if (now - lastFrameRequestAt < FRAME_INTERVAL_MS) return
        lastFrameRequestAt = now
        postInvalidateOnAnimation()
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    fun resumeAnimation() {
        if (!animationsAreEnabled()) {
            ArkCubeBootSequence.finish()
            updateFromClock()
            phase = 0f
            invalidate()
            return
        }
        updateFromClock()
        if (ignition < 1f && bootAnimator == null) {
            val remaining = ((1f - ArkCubeBootSequence.progress()) * 4_000L).toLong().coerceAtLeast(1L)
            bootAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = remaining
                interpolator = LinearInterpolator()
                addUpdateListener { updateFromClock() }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        updateFromClock()
                        bootAnimator = null
                        ensureLoop()
                    }
                })
                start()
            }
        } else if (bootAnimator?.isPaused == true) {
            bootAnimator?.resume()
        }
        ensureLoop()
        if (loopAnimator?.isPaused == true) loopAnimator?.resume()
    }

    fun pauseAnimation() {
        if (bootAnimator?.isStarted == true && bootAnimator?.isPaused == false) bootAnimator?.pause()
        if (loopAnimator?.isStarted == true && loopAnimator?.isPaused == false) loopAnimator?.pause()
    }

    private fun animationsAreEnabled(): Boolean =
        Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()

    private fun updateFromClock() {
        val p = ArkCubeBootSequence.progress()
        charge = ((p - .12f) / .60f).coerceIn(0f, 1f)
        ignition = ((p - .72f) / .28f).coerceIn(0f, 1f)
        requestDecorativeFrame()
    }

    private fun ensureLoop() {
        if (charge < .995f || !animationsAreEnabled() || loopAnimator != null) return
        loopAnimator = ValueAnimator.ofFloat(phase, phase + 1f).apply {
            duration = 9_600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = (it.animatedValue as Float) % 1f
                requestDecorativeFrame()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resumeAnimation()
    }

    override fun onDetachedFromWindow() {
        bootAnimator?.cancel()
        bootAnimator = null
        loopAnimator?.cancel()
        loopAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val p = ArkCubeBootSequence.progress()
        if (p > 0f && (charge == 0f || p > .0f)) {
            charge = ((p - .12f) / .60f).coerceIn(0f, 1f)
            ignition = ((p - .72f) / .28f).coerceIn(0f, 1f)
        }
        renderer.draw(canvas, width.toFloat(), height.toFloat(), charge, ignition, phase)
    }

    companion object {
        private const val FRAME_INTERVAL_MS = 33L
    }
}
