package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * Compact, near-square in-game stopwatch. Visibility is controlled by Quick Toggle;
 * the HUD contains three direct actions and the active game's application icon.
 */
class StopwatchOverlay(
    private val context: Context,
    private val stopwatch: StopwatchManager,
    private val currentGame: () -> GameProfile?,
    private val onVisibilityChanged: () -> Unit = {}
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var timeLabel: TextView? = null
    private var playButton: TextView? = null

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (root == null) return
            refresh()
            handler.postDelayed(this, if (stopwatch.isRunning()) 100L else 650L)
        }
    }

    fun isShowing(): Boolean = root?.isAttachedToWindow == true

    fun show(): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        if (isShowing()) return true

        val game = currentGame()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(25, 34, 47), Color.rgb(7, 12, 20))).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.argb(165, 93, 133, 159))
            }
            elevation = dp(12).toFloat()
        }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val gameIcon = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = game?.displayName ?: "Current game"
            val drawable = game?.packageName?.let { packageName ->
                runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            }
            if (drawable != null) setImageDrawable(drawable)
            else setImageResource(context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.sym_def_app_icon)
        }
        top.addView(gameIcon, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(6) })

        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        info.addView(TextView(context).apply {
            text = (game?.displayName ?: "GAME SESSION").uppercase(Locale.getDefault())
            textSize = 7.2f
            letterSpacing = 0.10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(104, 211, 235))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(dp(98), dp(13)))
        val timerView = TextView(context).apply {
            text = stopwatch.formatted()
            textSize = 18f
            letterSpacing = 0.035f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setTextColor(Color.rgb(245, 249, 255))
            includeFontPadding = false
            contentDescription = "Stopwatch time. Tap to start or pause."
            setOnClickListener { toggleRunning() }
        }
        timeLabel = timerView
        info.addView(timerView, LinearLayout.LayoutParams(-1, dp(24)))
        top.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(top, LinearLayout.LayoutParams(-1, 0, 1f))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val playControl = actionChip(if (stopwatch.isRunning()) "Ⅱ" else "▶", Color.rgb(87, 220, 239)) { toggleRunning() }
        playButton = playControl
        actions.addView(playControl, actionParams())
        actions.addView(actionChip("↻", Color.rgb(192, 205, 221)) {
            stopwatch.reset()
            refresh()
        }, actionParams())
        actions.addView(actionChip("×", Color.rgb(255, 112, 129)) { hide(); onVisibilityChanged() }, actionParams())
        card.addView(actions, LinearLayout.LayoutParams(-1, dp(29)).apply { topMargin = dp(5) })

        val lp = WindowManager.LayoutParams(
            dp(150), dp(112),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(92)
        }
        return try {
            windowManager.addView(card, lp)
            root = card
            handler.removeCallbacks(refreshRunnable)
            handler.post(refreshRunnable)
            true
        } catch (_: Throwable) {
            root = null
            timeLabel = null
            playButton = null
            false
        }
    }

    fun hide() {
        handler.removeCallbacks(refreshRunnable)
        root?.let { runCatching { windowManager.removeView(it) } }
        root = null
        timeLabel = null
        playButton = null
    }

    fun refresh() {
        timeLabel?.text = stopwatch.formatted()
        playButton?.text = if (stopwatch.isRunning()) "Ⅱ" else "▶"
    }

    private fun toggleRunning() {
        if (stopwatch.isRunning()) stopwatch.pause() else stopwatch.start()
        refresh()
    }

    private fun actionChip(label: String, color: Int, action: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(color)
        isClickable = true
        isFocusable = true
        contentDescription = when (label) {
            "▶", "Ⅱ" -> "Start or pause stopwatch"
            "↻" -> "Reset stopwatch"
            "×" -> "Hide stopwatch overlay"
            else -> label
        }
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(Color.argb(100, 54, 70, 88))
            setStroke(dp(1), Color.argb(80, Color.red(color), Color.green(color), Color.blue(color)))
        }
        setOnClickListener { action() }
    }

    private fun actionParams() = LinearLayout.LayoutParams(0, dp(28), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
