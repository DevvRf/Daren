package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Hosts Minecraft helpers directly above the running game.
 * It is a TYPE_APPLICATION_OVERLAY window, not an Activity, so Minecraft remains foreground.
 */
internal class MinecraftInGameOverlay(
    private val context: Context,
    private val feature: String,
    private val onClosed: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: FrameLayout? = null
    private var attached = false
    private var closing = false

    fun show(): Boolean {
        if (attached) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            throw SecurityException("Izin tampil di atas aplikasi lain belum aktif.")
        }
        val screen = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(194, 3, 8, 6))
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss()
                    true
                } else false
            }
        }
        val surface = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(13).toFloat()
                setColor(Color.rgb(12, 20, 16))
                setStroke(dp(1), Color.rgb(67, 113, 72))
            }
            clipToOutline = true
            addView(
                createMinecraftFeatureContent(context, feature) { dismiss() },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        screen.addView(surface, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            setTitle("CubeReactor Minecraft Tool")
        }
        windowManager.addView(screen, params)
        root = screen
        attached = true
        screen.requestFocus()
        return true
    }

    fun dismiss(restore: Boolean = true) {
        if (closing) return
        closing = true
        val view = root
        root = null
        if (attached && view != null) runCatching { windowManager.removeView(view) }
        attached = false
        if (restore) onClosed()
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
