package com.gamespace.app

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.animation.ObjectAnimator
import android.view.animation.LinearInterpolator

/** Reference-led confirmation surface shared by Game Lab and the Floating Panel. */
object RefreshRateConfirmDialog {
    fun show(
        context: Context,
        currentHz: Float,
        targetHz: Float,
        onApply: ((Boolean, Float?) -> Unit) -> Unit
    ) {
        val dialog = Dialog(context)
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()
        val accent = GameSuiteTheme.color(context)
        fun rounded(fill: Int, stroke: Int = 0, radius: Int = 15): GradientDrawable =
            GradientDrawable().apply {
                setColor(fill)
                cornerRadius = dp(radius).toFloat()
                if (stroke != 0) setStroke(dp(1), stroke)
            }
        fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(context).apply {
                text = value
                textSize = size
                setTextColor(color)
                includeFontPadding = false
                if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            background = rounded(Color.rgb(21, 24, 33), 0xFF292F3B.toInt(), 22)
        }
        root.addView(View(context).apply { background = rounded(accent, radius = 2) },
            LinearLayout.LayoutParams(-1, dp(3)).apply { bottomMargin = dp(18) })
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconFrame = FrameLayout(context).apply { background = rounded(0xFF2B111B.toInt(), radius = 13) }
        iconFrame.addView(label("▣", 26f, accent, true).apply { gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, -1))
        top.addView(iconFrame, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(12) })
        val heading = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(label("DISPLAY FREQUENCY", 9f, 0xFF9FA8B7.toInt(), true).apply { letterSpacing = 0.16f })
        heading.addView(label("Switch to ${targetHz.toInt()} Hz?", 23f, 0xFFF4F6FA.toInt(), true).apply {
            setPadding(0, dp(4), 0, 0)
        })
        top.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(top)
        root.addView(label(
            "Your whole screen will refresh ${targetHz.toInt()} times per second, so scrolling, menus and animations feel smoother across the device.",
            13f, 0xFFD0D5DE.toInt()
        ).apply { setLineSpacing(dp(3).toFloat(), 1f); setPadding(0, dp(15), 0, dp(16)) })

        val compare = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun rateCard(caption: String, rate: Float, selected: Boolean): View {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = rounded(if (selected) 0xFF21141C.toInt() else 0xFF171B24.toInt(),
                    if (selected) accent else 0xFF303744.toInt(), 12)
            }
            card.addView(label(caption, 9f, if (selected) 0xFFFF8199.toInt() else 0xFFA6AFBD.toInt(), true)
                .apply { letterSpacing = 0.12f })
            card.addView(label("${rate.toInt()} Hz", 20f, Color.WHITE, true).apply { setPadding(0, dp(4), 0, 0) })
            return card
        }
        compare.addView(rateCard("NOW", currentHz, false), LinearLayout.LayoutParams(0, dp(70), 1f))
        compare.addView(label("→", 24f, 0xFFA6B0BF.toInt(), true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(9), 0, dp(9), 0)
        })
        compare.addView(rateCard("AFTER", targetHz, true), LinearLayout.LayoutParams(0, dp(70), 1f))
        root.addView(compare)

        val note = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = rounded(0xFF202630.toInt(), radius = 11)
        }
        note.addView(label("ⓘ", 18f, 0xFFB3BCC9.toInt(), true).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(dp(25), -2))
        note.addView(label(
            "Games still pick their own frame rate — this won’t raise in-game FPS. It may use a bit more battery. Undo anytime with Reset Default.",
            11f, 0xFFB8C0CD.toInt()
        ).apply { setLineSpacing(dp(2).toFloat(), 1f) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
        root.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        val statusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        val gear = label("⚙", 22f, accent, true).apply { gravity = Gravity.CENTER }
        statusRow.addView(gear, LinearLayout.LayoutParams(dp(32), dp(32)))
        val statusText = label("APPLYING DISPLAY MODE…", 9f, 0xFFD7DCE6.toInt(), true)
        statusRow.addView(statusText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        root.addView(statusRow, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(9) })

        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        val keep = label("Keep ${currentHz.toInt()} Hz", 12f, 0xFFE5E9F0.toInt(), true).apply {
            gravity = Gravity.CENTER
            background = rounded(0xFF171B24.toInt(), 0xFF363E4C.toInt(), 11)
            isClickable = true
            isFocusable = true
        }
        val apply = label("Switch to ${targetHz.toInt()} Hz", 12f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(0xFFE51D4C.toInt(), radius = 11)
            isClickable = true
            isFocusable = true
        }
        actions.addView(keep, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(7) })
        actions.addView(apply, LinearLayout.LayoutParams(0, dp(44), 1.22f))
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(17) })

        dialog.setContentView(root)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.72f }
            setLayout((context.resources.displayMetrics.widthPixels * 0.78f).toInt().coerceAtMost(dp(720)),
                WindowManager.LayoutParams.WRAP_CONTENT)
        }
        fun dismissWithFade() {
            root.animate().cancel()
            root.animate().alpha(0f).scaleX(0.985f).scaleY(0.985f)
                .setDuration(190L)
                .withEndAction { if (dialog.isShowing) dialog.dismiss() }
                .start()
        }
        keep.setOnClickListener { dismissWithFade() }
        apply.setOnClickListener {
            apply.isEnabled = false
            keep.isEnabled = false
            apply.alpha = 0.55f
            statusRow.visibility = View.VISIBLE
            statusText.text = "APPLYING ${targetHz.toInt()} HZ  ·  VERIFYING"
            val spinner = ObjectAnimator.ofFloat(gear, View.ROTATION, 0f, 360f).apply {
                duration = 650L
                repeatCount = ObjectAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
            val tone = runCatching { ToneGenerator(AudioManager.STREAM_SYSTEM, 55) }.getOrNull()
            tone?.startTone(ToneGenerator.TONE_PROP_ACK, 180)
            val started = SystemClock.uptimeMillis()
            var result: Pair<Boolean, Float?>? = null
            var callbackReturned = false
            val finishHandler = Handler(Looper.getMainLooper())
            fun finishIfReady() {
                val res = result ?: return
                if (!callbackReturned) return
                val remaining = (3000L - (SystemClock.uptimeMillis() - started)).coerceAtLeast(0L)
                finishHandler.postDelayed({
                    spinner.cancel()
                    tone?.release()
                    apply.alpha = 1f
                    statusText.text = if (res.first) {
                        "PREFERENCE SAVED  ·  ${res.second?.let { "%.0f Hz".format(it) } ?: "MODE CHECK PENDING"}"
                    } else "REQUEST NOT CONFIRMED  ·  CURRENT MODE KEPT"
                    Handler(Looper.getMainLooper()).postDelayed({ if (dialog.isShowing) dismissWithFade() }, 650L)
                }, remaining)
            }
            try {
                onApply { success, actual ->
                    callbackReturned = true
                    result = success to actual
                    finishIfReady()
                }
            } catch (_: Throwable) {
                callbackReturned = true
                result = false to currentHz
                finishIfReady()
            }
        }
        dialog.show()
        dialog.window?.setLayout((context.resources.displayMetrics.widthPixels * 0.78f).toInt().coerceAtMost(dp(720)),
            WindowManager.LayoutParams.WRAP_CONTENT)
        root.alpha = 0f
        root.scaleX = 0.965f
        root.scaleY = 0.965f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(260L)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f))
            .start()
    }
}
