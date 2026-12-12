package com.gamespace.app

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import java.util.WeakHashMap

/** Shared graphite-first visual system for Library, settings and game controls. */
object GameSuiteTheme {
    private const val PREFS = "gamesuite_floating_panel"
    private const val KEY = "theme_accent"
    data class Accent(val name: String, val hex: String)
    val accents = listOf(
        Accent("CRIMSON", "#FF1744"), Accent("ICE BLUE", "#31C8FF"),
        Accent("TOXIC", "#39FF6A"), Accent("VIOLET", "#B56CFF"), Accent("GOLD", "#F2C85C"),
        Accent("MAGENTA", "#FF4FD8"), Accent("CYAN", "#00E5FF"),
        Accent("ORANGE", "#FF8A3D"), Accent("LIME", "#D5FF3F")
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
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getString(KEY, "#FF1744")
        val selected = accents.indexOfFirst { it.hex.equals(current, true) }.coerceAtLeast(0)
        AlertDialog.Builder(activity)
            .setTitle("CubeReactor  /  THEME STUDIO")
            .setSingleChoiceItems(accents.map { "●  ${it.name}" }.toTypedArray(), selected) { dialog, which ->
                prefs.edit().putString(KEY, accents[which].hex).apply()
                dialog.dismiss()
                onApplied?.invoke()
            }
            .setNegativeButton("CLOSE", null)
            .show()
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
