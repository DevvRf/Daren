package com.gamespace.app

import android.app.Activity
import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.WeakHashMap

/** Shared graphite-first visual system for Library, settings and game controls. */
object GameSuiteTheme {
    private const val PREFS = "gamesuite_floating_panel"
    private const val KEY = "theme_accent"
    data class Accent(val name: String, val hex: String, val family: String = "SPECTRUM")
    val accents = listOf(
        Accent("CRIMSON", "#FF1744", "01 · RED / ENERGY"),
        Accent("SCARLET", "#FF3B30", "01 · RED / ENERGY"),
        Accent("RUBY", "#E11D48", "01 · RED / ENERGY"),
        Accent("ROSE", "#FF6B8A", "01 · RED / ENERGY"),
        Accent("AMBER", "#FFB020", "02 · GOLD / SOLAR"),
        Accent("GOLD", "#F2C85C", "02 · GOLD / SOLAR"),
        Accent("TANGERINE", "#FF8A3D", "02 · GOLD / SOLAR"),
        Accent("SOLAR", "#FFE45E", "02 · GOLD / SOLAR"),
        Accent("TOXIC", "#39FF6A", "03 · GREEN / BIO"),
        Accent("LIME", "#D5FF3F", "03 · GREEN / BIO"),
        Accent("EMERALD", "#00C985", "03 · GREEN / BIO"),
        Accent("JADE", "#00A88F", "03 · GREEN / BIO"),
        Accent("ICE BLUE", "#31C8FF", "04 · BLUE / ICE"),
        Accent("CYAN", "#00E5FF", "04 · BLUE / ICE"),
        Accent("AZURE", "#3A9BFF", "04 · BLUE / ICE"),
        Accent("SAPPHIRE", "#386BFF", "04 · BLUE / ICE"),
        Accent("VIOLET", "#B56CFF", "05 · VIOLET / PLASMA"),
        Accent("INDIGO", "#705CFF", "05 · VIOLET / PLASMA"),
        Accent("LAVENDER", "#C39BFF", "05 · VIOLET / PLASMA"),
        Accent("PLASMA", "#E052FF", "05 · VIOLET / PLASMA"),
        Accent("MAGENTA", "#FF4FD8", "06 · PINK / NEON"),
        Accent("FUCHSIA", "#F000B5", "06 · PINK / NEON"),
        Accent("PEARL", "#D9E2F0", "07 · CHROME / METAL"),
        Accent("TITANIUM", "#94A3B8", "07 · CHROME / METAL")
    )
    private val attachedGroups = WeakHashMap<ViewGroup, Boolean>()

    fun color(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY, null)
        // New installs use crimson unless the player has already chosen an accent.
        val hex = if (stored.isNullOrBlank()) {
            prefs.edit().putString(KEY, "#FF1744").apply()
            "#FF1744"
        } else stored
        return runCatching { Color.parseColor(hex) }.getOrDefault(Color.rgb(255, 23, 68))
    }

    fun buttonBackground(
        context: Context,
        radiusDp: Float = 10f,
        fillColor: Int = Color.argb(226, 12, 13, 18),
        emphasis: Float = 1f
    ): Drawable = GameSuiteLineDrawable(
        accentColor = color(context),
        cornerRadiusPx = radiusDp * context.resources.displayMetrics.density,
        fillColor = fillColor,
        emphasis = emphasis
    )

    fun showPicker(activity: Activity, onApplied: (() -> Unit)? = null) {
        if (!PublicFeatureAccess.requireAccess(activity, PublicLockedFeature.THEME_STUDIO)) return
        val dialog = Dialog(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getString(KEY, "#FF1744") ?: "#FF1744"
        val selectedAccent = accents.firstOrNull { it.hex.equals(current, true) } ?: accents.first()

        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.rgb(5, 6, 8))
        }
        val panel = ThemeStudioSurface(activity).apply {
            setPadding(dp(13), dp(13), dp(13), dp(12))
            clipChildren = true
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ThemeCubeMark(activity), LinearLayout.LayoutParams(dp(46), dp(46)))
        val heading = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        heading.addView(TextView(activity).apply {
            text = "ArkCube"
            textSize = 11f
            setTextColor(Color.rgb(166, 168, 181))
            includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        })
        heading.addView(TextView(activity).apply {
            text = "THEME STUDIO"
            textSize = 21f
            setTextColor(Color.rgb(248, 246, 249))
            includeFontPadding = false
            letterSpacing = -0.025f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
            setShadowLayer(dp(13).toFloat(), 0f, dp(1).toFloat(), Color.argb(190, 255, 28, 70))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(header, LinearLayout.LayoutParams(-1, dp(50)))

        content.addView(ThemeSpectrumBar(activity), LinearLayout.LayoutParams(-1, dp(5)).apply {
            topMargin = dp(10)
            bottomMargin = dp(12)
        })

        val scroll = ScrollView(activity).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setVerticalScrollBarEnabled(false)
        }
        val options = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val ordered = ArrayList<Accent>().apply {
            add(selectedAccent)
            accents.firstOrNull { it.name.equals("VIOLET", true) && it != selectedAccent }?.let { add(it) }
            accents.filterNot { it in this }.forEach { add(it) }
        }
        ordered.forEachIndexed { index, accent ->
            val active = accent.hex.equals(current, true)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    setColor(if (active) Color.rgb(29, 31, 40) else Color.rgb(24, 26, 33))
                    if (active) setStroke(dp(2), Color.rgb(255, 43, 82))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    prefs.edit().putString(KEY, accent.hex).apply()
                    dialog.dismiss()
                    onApplied?.invoke()
                }
            }
            row.addView(TextView(activity).apply {
                text = accent.name
                textSize = 15f
                setTextColor(if (active) Color.rgb(246, 246, 250) else Color.rgb(197, 200, 209))
                includeFontPadding = false
                letterSpacing = -0.015f
                typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            }, LinearLayout.LayoutParams(0, -1, 1f))
            if (active) {
                row.addView(TextView(activity).apply {
                    text = "Aktif"
                    textSize = 11f
                    setTextColor(Color.rgb(166, 168, 181))
                    includeFontPadding = false
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                })
            }
            options.addView(row, LinearLayout.LayoutParams(-1, dp(39)).apply {
                if (index > 0) topMargin = dp(5)
            })
        }
        scroll.addView(options, FrameLayout.LayoutParams(-1, -2))
        content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        panel.addView(content, FrameLayout.LayoutParams(-1, -1))
        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        dialog.setContentView(root)
        dialog.setCancelable(true)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.86f }
            val screenWidth = activity.resources.displayMetrics.widthPixels
            val screenHeight = activity.resources.displayMetrics.heightPixels
            val dialogWidth = minOf(dp(410), screenWidth - dp(32)).coerceAtLeast(dp(280))
            val dialogHeight = minOf(dp(590), screenHeight - dp(84)).coerceAtLeast(dp(320))
            setLayout(dialogWidth, dialogHeight)
            statusBarColor = Color.rgb(5, 6, 8)
            navigationBarColor = Color.rgb(5, 6, 8)
        }
    }

    private class ThemeStudioSurface(context: Context) : FrameLayout(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(17, 19, 24) }
        init { setWillNotDraw(false) }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cut = 14f * resources.displayMetrics.density
            val path = Path().apply {
                moveTo(cut, 0f)
                lineTo(width.toFloat(), 0f)
                lineTo(width.toFloat(), height - cut)
                lineTo(width - cut, height.toFloat())
                lineTo(0f, height.toFloat())
                lineTo(0f, cut)
                close()
            }
            canvas.drawPath(path, fill)
        }
    }

    private class ThemeCubeMark(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 43, 82)
            style = Paint.Style.STROKE
            strokeWidth = 2.7f * density
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.SQUARE
        }
        init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val path = Path().apply {
                moveTo(w * 0.50f, h * 0.06f)
                lineTo(w * 0.91f, h * 0.28f)
                lineTo(w * 0.91f, h * 0.73f)
                lineTo(w * 0.50f, h * 0.96f)
                lineTo(w * 0.09f, h * 0.73f)
                lineTo(w * 0.09f, h * 0.28f)
                close()
                moveTo(w * 0.09f, h * 0.28f)
                lineTo(w * 0.50f, h * 0.50f)
                lineTo(w * 0.91f, h * 0.28f)
                moveTo(w * 0.50f, h * 0.50f)
                lineTo(w * 0.50f, h * 0.96f)
            }
            paint.setShadowLayer(8f * density, 0f, 0f, Color.argb(95, 255, 35, 76))
            canvas.drawPath(path, paint)
            paint.clearShadowLayer()
        }
    }

    private class ThemeSpectrumBar(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val colors = intArrayOf(
            Color.rgb(255, 43, 82),
            Color.rgb(133, 79, 246),
            Color.rgb(248, 183, 37),
            Color.rgb(226, 45, 192),
            Color.rgb(20, 202, 226)
        )
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val gap = 5f * density
            val skew = 8f * density
            val weights = floatArrayOf(0.46f, 0.15f, 0.15f, 0.15f, 0.15f)
            val totalWeight = weights.sum()
            val usable = width - gap * (colors.size - 1)
            var x = 0f
            colors.forEachIndexed { index, color ->
                val segmentWidth = usable * weights[index] / totalWeight
                val path = Path().apply {
                    moveTo(x + skew, 0f)
                    lineTo(x + segmentWidth, 0f)
                    lineTo(x + segmentWidth - skew, height.toFloat())
                    lineTo(x, height.toFloat())
                    close()
                }
                paint.color = color
                if (index == 0) paint.setShadowLayer(12f * density, 0f, 0f, Color.argb(210, 255, 34, 75))
                else paint.clearShadowLayer()
                canvas.drawPath(path, paint)
                x += segmentWidth + gap
            }
            paint.clearShadowLayer()
        }
    }

    /** Install once per Activity root and style later-added dynamic controls too. */
    fun install(activity: Activity) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val accent = color(activity)
        applyTree(root, accent)
        attachDynamicStyler(root, accent)
    }

    fun applyTree(view: View, accent: Int) {
        when (view) {
            is Button -> styleButton(view, accent)
            is TextView -> {
                if (view.textSize >= 16f && view.tag != "hud-label") {
                    view.typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                    view.letterSpacing = maxOf(view.letterSpacing, 0.025f)
                }
                if (view.tag == "gs-accent") {
                    view.setTextColor(accent)
                    view.setShadowLayer(3f, 0f, 0f, withAlpha(accent, 72))
                }
                if (view.tag == "gs-line-button") {
                    view.background = GameSuiteLineDrawable(accent, 9f * view.resources.displayMetrics.density)
                    view.setTextColor(if (view.isEnabled) Color.WHITE else 0xFF777780.toInt())
                }
                if (view.tag == "gs-nav-button") {
                    view.background = GameSuiteLineDrawable(accent, 8f * view.resources.displayMetrics.density, Color.argb(112, 15, 17, 23), 0.58f)
                    view.setTextColor(if (view.isEnabled) 0xFFDCE1E9.toInt() else 0xFF777780.toInt())
                } else if (view.isClickable && view.tag != "gs-accent" && view.tag != "gs-line-button") {
                    // Custom TextView controls (tabs, option tiles, back actions) follow the same button language.
                    view.background = GameSuiteLineDrawable(
                        accent, 9f * view.resources.displayMetrics.density,
                        Color.argb(214, 14, 16, 22), if (view.isEnabled) 0.72f else 0.18f
                    )
                }
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyTree(view.getChildAt(i), accent)
        }
    }

    private fun attachDynamicStyler(group: ViewGroup, accent: Int) {
        synchronized(attachedGroups) {
            if (attachedGroups.containsKey(group)) return
            attachedGroups[group] = true
        }
        if (group is androidx.recyclerview.widget.RecyclerView) return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            applyTree(child, accent)
            if (child is ViewGroup) attachDynamicStyler(child, accent)
        }
        group.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                child ?: return
                applyTree(child, accent)
                if (child is ViewGroup) attachDynamicStyler(child, accent)
            }
            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })
    }

    private fun styleButton(button: Button, accent: Int) {
        val emphasis = when (button.tag) {
            "gs-primary-button" -> 1.12f
            "gs-quiet-button" -> 0.34f
            else -> 0.72f
        }
        button.background = GameSuiteLineDrawable(
            accent, 9f * button.resources.displayMetrics.density,
            Color.argb(226, 12, 13, 18), emphasis
        )
        button.backgroundTintList = null
        button.stateListAnimator = null
        button.elevation = 0f
        if (!button.isEnabled) button.setTextColor(0xFF777780.toInt())
        else if (button.currentTextColor != Color.WHITE && button.tag != "gs-keep-text-color") button.setTextColor(Color.WHITE)
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}
