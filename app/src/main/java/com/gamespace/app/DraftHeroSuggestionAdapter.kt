package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Autocomplete rows pair a hero's name with its portrait and role/lane profile. */
class DraftHeroSuggestionAdapter(
    private val appContext: Context,
    values: List<String>
) : ArrayAdapter<String>(appContext, 0, values.toMutableList()) {
    private data class Row(val portrait: ImageView, val title: TextView, val subtitle: TextView)

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        bindRow(position, convertView, parent)

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
        bindRow(position, convertView, parent)

    private fun bindRow(position: Int, convertView: View?, parent: ViewGroup): View {
        val row: Row
        val root: LinearLayout
        if (convertView?.tag is Row) {
            root = convertView as LinearLayout
            row = root.tag as Row
        } else {
            root = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(5), dp(10), dp(5))
                setBackgroundColor(0xFF0D121D.toInt())
            }
            val portrait = ImageView(appContext).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "Hero portrait"
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xFF192438.toInt())
                    cornerRadius = dp(7).toFloat()
                }
                clipToOutline = true
            }
            root.addView(portrait, LinearLayout.LayoutParams(dp(38), dp(52)))
            val textColumn = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), 0, 0, 0)
            }
            val title = TextView(appContext).apply {
                textSize = 12f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                includeFontPadding = false
            }
            val subtitle = TextView(appContext).apply {
                textSize = 9f
                setTextColor(0xFFA8B8CB.toInt())
                includeFontPadding = false
                maxLines = 2
            }
            textColumn.addView(title)
            textColumn.addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            root.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
            row = Row(portrait, title, subtitle)
            root.tag = row
        }

        val name = getItem(position).orEmpty()
        val profile = DraftHeroProfiles.find(appContext, name)
        row.title.text = if (profile == null) name else "${profile.name}  ·  ${profile.title}"
        row.subtitle.text = if (profile == null) "Kosongkan slot draft" else
            "${profile.roles.joinToString(" / ").uppercase()}  ·  ${profile.lanes.joinToString(" / ")}\n${profile.specialties.joinToString(" · ")}  ·  ${profile.damageType}"
        if (profile == null) {
            row.portrait.setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            row.portrait.tag = null
        } else {
            DraftHeroPortraitRepository.load(appContext, name, row.portrait)
        }
        return root
    }

    private fun dp(value: Int): Int = (value * appContext.resources.displayMetrics.density).toInt()
}
