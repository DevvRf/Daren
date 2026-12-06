package com.gamespace.app

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.CompoundButton
import android.widget.SeekBar
import androidx.recyclerview.widget.RecyclerView

/** Subtle, consistent press feedback; returns false so click/scroll handling remains untouched. */
object SmoothMotionFeedback {
    private val interpolator = DecelerateInterpolator(1.7f)

    fun bindTree(root: View) {
        // Avoid taking over touch streams owned by text editors, switches, sliders or lists.
        val safeControl = root is android.widget.TextView || root is android.widget.ImageView
        if (safeControl && root !is EditText && root !is CompoundButton && root !is SeekBar && root.isClickable) bind(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) bindTree(root.getChildAt(index))
        }
    }

    fun bind(view: View) {
        if (view.getTag(R.id.gs_smooth_motion_bound) == true || view is EditText || view is CompoundButton || view is SeekBar || view is RecyclerView) return
        view.setTag(R.id.gs_smooth_motion_bound, true)
        view.setOnTouchListener { target, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    target.animate().cancel()
                    target.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE).alpha(PRESS_ALPHA)
                        .setDuration(PRESS_IN_MS).setInterpolator(interpolator).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_OUTSIDE -> {
                    target.animate().cancel()
                    target.animate().scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(PRESS_OUT_MS).setInterpolator(interpolator).start()
                }
            }
            false
        }
    }

    private const val PRESS_SCALE = 0.982f
    private const val PRESS_ALPHA = 0.94f
    private const val PRESS_IN_MS = 95L
    private const val PRESS_OUT_MS = 210L
}
