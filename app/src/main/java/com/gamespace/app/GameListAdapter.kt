package com.gamespace.app

import android.content.pm.PackageManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.recyclerview.widget.RecyclerView

class GameListAdapter(
    private var items: List<GameProfile>,
    private val packageManager: PackageManager,
    private val onClick: (GameProfile) -> Unit,
) : RecyclerView.Adapter<GameListAdapter.ViewHolder>() {

    private var selectedPosition = if (items.isEmpty()) RecyclerView.NO_POSITION else 0
    private var accentColor: Int = 0xFFFF1744.toInt()
    fun setAccentColor(color: Int) { accentColor = color; notifyDataSetChanged() }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.imgGameIcon)
        val name: TextView = view.findViewById(R.id.txtGameName)
        val summary: TextView = view.findViewById(R.id.txtGameSummary)
        val selectorState: TextView = view.findViewById(R.id.txtSelectorState)
        val selectorLeft: TextView = view.findViewById(R.id.txtSelectorLeft)
        val selectorRight: TextView = view.findViewById(R.id.txtSelectorRight)
        val selectorHint: TextView = view.findViewById(R.id.txtSelectorHint)
    }

    fun submitList(newItems: List<GameProfile>) {
        items = newItems
        selectedPosition = if (items.isEmpty()) RecyclerView.NO_POSITION else selectedPosition.coerceIn(0, items.lastIndex)
        notifyDataSetChanged()
    }

    fun setSelectedPosition(position: Int) {
        val next = if (position in items.indices) position else RecyclerView.NO_POSITION
        if (next == selectedPosition) return
        val previous = selectedPosition
        selectedPosition = next
        if (previous in items.indices) notifyItemChanged(previous)
        if (next in items.indices) notifyItemChanged(next)
    }

    fun selectedPosition(): Int = selectedPosition

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_game, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val profile = items[position]
        val selected = position == selectedPosition
        holder.name.text = profile.displayName
        val presetLabel = profile.colorPreset.replaceFirstChar { it.uppercase() }
        holder.summary.text = "$presetLabel  ·  ${profile.downscalePercent}% SCALE"
        holder.selectorState.setTextColor(accentColor)
        holder.selectorHint.setTextColor(accentColor)
        holder.selectorLeft.setTextColor(accentColor)
        holder.selectorRight.setTextColor(accentColor)
        holder.selectorState.visibility = if (selected) View.VISIBLE else View.INVISIBLE
        holder.selectorLeft.visibility = if (selected) View.VISIBLE else View.INVISIBLE
        holder.selectorRight.visibility = if (selected) View.VISIBLE else View.INVISIBLE
        holder.selectorHint.text = if (selected) "TAP TO OPEN PROFILE" else "SWIPE TO SELECT"
        val density = holder.itemView.resources.displayMetrics.density
        val cardBackground = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (selected) intArrayOf(0xE8172B43.toInt(), 0xD40B182B.toInt(), 0xE808111F.toInt())
            else intArrayOf(0xAA182435.toInt(), 0xAA080E18.toInt())
        ).apply {
            cornerRadius = 20f * density
            val edge = if (selected) accentColor else Color.argb(78, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            setStroke((if (selected) 1.7f else 1f).let { (it * density).toInt().coerceAtLeast(1) }, edge)
        }
        holder.itemView.background = cardBackground
        holder.itemView.alpha = if (selected) 1f else 0.50f
        holder.itemView.scaleX = if (selected) 1f else 0.91f
        holder.itemView.scaleY = if (selected) 1f else 0.91f
        holder.itemView.isClickable = selected
        holder.itemView.isFocusable = selected
        holder.itemView.setOnClickListener(if (selected) View.OnClickListener { onClick(profile) } else null)
        SmoothMotionFeedback.bind(holder.itemView)

        val pkg = profile.packageName
        val realIcon = if (pkg != null) runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull() else null
        if (realIcon != null) holder.icon.setImageDrawable(realIcon)
        else holder.icon.setImageResource(R.drawable.ic_logo_z)
    }

    override fun getItemCount(): Int = items.size
}
