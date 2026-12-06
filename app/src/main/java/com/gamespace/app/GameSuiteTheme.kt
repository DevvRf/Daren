package com.gamespace.app

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/** Shared accent palette for Floating Panel, Library and per-game settings. */
object GameSuiteTheme {
    private const val PREFS = "gamesuite_floating_panel"
    private const val KEY = "theme_accent"
    data class Accent(val name: String, val hex: String)
    val accents = listOf(
        Accent("CRIMSON", "#FF1744"), Accent("ICE BLUE", "#31C8FF"),
        Accent("TOXIC", "#39FF6A"), Accent("VIOLET", "#B56CFF"), Accent("GOLD", "#F2C85C")
    )
    fun color(context: Context): Int {
        val hex = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "#FF1744") ?: "#FF1744"
        return runCatching { Color.parseColor(hex) }.getOrDefault(Color.rgb(255, 23, 68))
    }
    fun showPicker(activity: Activity, onApplied: (() -> Unit)? = null) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getString(KEY, "#FF1744")
        val selected = accents.indexOfFirst { it.hex.equals(current, true) }.coerceAtLeast(0)
        AlertDialog.Builder(activity)
            .setTitle("LIBRARY & GAME ACCENT")
            .setSingleChoiceItems(accents.map { "●  ${it.name}" }.toTypedArray(), selected) { dialog, which ->
                prefs.edit().putString(KEY, accents[which].hex).apply()
                dialog.dismiss()
                onApplied?.invoke()
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }
    fun applyTree(view: View, accent: Int) {
        when (view) {
            is Button -> {
                view.backgroundTintList = ColorStateList.valueOf(accent)
                view.setTextColor(Color.WHITE)
            }
            is TextView -> if (view.tag == "gs-accent") {
                view.setTextColor(accent)
                view.setShadowLayer(8f, 0f, 0f, accent)
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) applyTree(view.getChildAt(i), accent)
    }
}
