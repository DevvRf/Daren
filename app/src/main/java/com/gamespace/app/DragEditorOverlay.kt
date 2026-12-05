package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** Dedicated editor shown while every normal Floating Panel window is hidden. */
class DragEditorOverlay(
    private val context: Context,
    initialSettings: DragSettings,
    private val onSettingsChanged: (DragSettings) -> Unit,
    private val onSaveAndQuit: (DragSettings) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private var settings = initialSettings
    private var root: LinearLayout? = null
    private var positionLabel: TextView? = null
    private var attached = false

    fun show(): Boolean {
        if (attached) return true
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(13))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(10, 25, 43), Color.rgb(17, 43, 64), Color.rgb(8, 18, 32))
            ).apply {
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), Color.rgb(49, 178, 221))
            }
            elevation = dp(16).toFloat()
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(8))
            background = rounded(Color.rgb(25, 58, 82), dp(11))
            isClickable = true
            isFocusable = true
        }
        header.addView(TextView(context).apply {
            text = "⠿  DRAG EDITOR"
            textSize = 13f
            setTextColor(Color.rgb(122, 222, 255))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        positionLabel = TextView(context).apply {
            textSize = 10f
            setTextColor(Color.LTGRAY)
            text = positionText(settings)
            setPadding(0, dp(4), 0, 0)
        }
        header.addView(positionLabel)
        header.addView(TextView(context).apply {
            text = "TAHAN + SWIPE DI AREA ATAS INI UNTUK MEMINDAHKAN BUBBLE"
            textSize = 8f
            setTextColor(Color.rgb(174, 195, 211))
            setPadding(0, dp(5), 0, 0)
        })
        installPositionHandle(header)
        panel.addView(header, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(78)))

        addSlider(panel, "BUBBLE SIZE", 48, 180, settings.bubbleSizeDp, " dp") { value ->
            settings = settings.copy(bubbleSizeDp = value)
            publishSettings()
        }
        addSlider(panel, "OPACITY", 0, 100, settings.opacityPercent, "%") { value ->
            settings = settings.copy(opacityPercent = value)
            publishSettings()
        }
        addSlider(panel, "DRAG SPEED", 5, 100, settings.dragSpeedPercent, "%") { value ->
            settings = settings.copy(dragSpeedPercent = value)
            publishSettings()
        }

        val saveButton = TextView(context).apply {
            text = "SAVE AND QUIT"
            gravity = Gravity.CENTER
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(7, 29, 44))
            background = rounded(Color.rgb(113, 218, 247), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onSaveAndQuit(settings) }
        }
        panel.addView(saveButton, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(43)).apply {
            topMargin = dp(8)
        })

        val params = WindowManager.LayoutParams(
            dp(318),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(12)
        }
        return try {
            windowManager.addView(panel, params)
            root = panel
            attached = true
            true
        } catch (_: Exception) {
            root = null
            attached = false
            false
        }
    }

    fun dismiss() {
        val view = root ?: return
        try { if (attached) windowManager.removeViewImmediate(view) } catch (_: Exception) { }
        root = null
        attached = false
    }

    private fun installPositionHandle(handle: View) {
        var downRawX = 0f
        var downRawY = 0f
        var originX = settings.centerXFraction
        var originY = settings.centerYFraction
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    originX = settings.centerXFraction
                    originY = settings.centerYFraction
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val metrics = context.resources.displayMetrics
                    val screenWidth = metrics.widthPixels.coerceAtLeast(1).toFloat()
                    val screenHeight = metrics.heightPixels.coerceAtLeast(1).toFloat()
                    val halfWidth = dp(settings.bubbleSizeDp) / 2f
                    val halfHeight = halfWidth
                    val centerX = (originX * screenWidth + event.rawX - downRawX)
                        .coerceIn(halfWidth, (screenWidth - halfWidth).coerceAtLeast(halfWidth))
                    val centerY = (originY * screenHeight + event.rawY - downRawY)
                        .coerceIn(halfHeight, (screenHeight - halfHeight).coerceAtLeast(halfHeight))
                    settings = settings.copy(
                        centerXFraction = (centerX / screenWidth).coerceIn(0.02f, 0.98f),
                        centerYFraction = (centerY / screenHeight).coerceIn(0.02f, 0.98f)
                    )
                    publishSettings()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun addSlider(
        parent: LinearLayout,
        title: String,
        minValue: Int,
        maxValue: Int,
        initialValue: Int,
        suffix: String,
        onChanged: (Int) -> Unit
    ) {
        val label = TextView(context).apply {
            text = "$title · $initialValue$suffix"
            textSize = 10f
            setTextColor(Color.WHITE)
            setPadding(dp(3), dp(7), dp(3), 0)
        }
        parent.addView(label)
        val seek = SeekBar(context).apply {
            max = maxValue - minValue
            progress = (initialValue - minValue).coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(104, 213, 246))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(49, 74, 92))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val value = minValue + progress
                        label.text = "$title · $value$suffix"
                        onChanged(value)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        parent.addView(seek, LinearLayout.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, dp(34)))
    }

    private fun publishSettings() {
        positionLabel?.text = positionText(settings)
        onSettingsChanged(settings)
    }

    private fun positionText(value: DragSettings): String =
        "POSITION · X ${(value.centerXFraction * 100).toInt()}% / Y ${(value.centerYFraction * 100).toInt()}%"

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()
}
