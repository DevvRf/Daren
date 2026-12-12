package com.gamespace.app

import android.content.pm.PackageManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.graphics.Color
import androidx.recyclerview.widget.RecyclerView
import android.view.animation.DecelerateInterpolator

class GameListAdapter(
    private var items: List<GameProfile>,
    private val packageManager: PackageManager,
    private val onCardTap: () -> Unit = {},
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
        holder.selectorHint.text = if (selected) "OPEN GAME PROFILE  ›" else "SWIPE TO SELECT"
        holder.selectorHint.setTextColor(if (selected) accentColor else Color.rgb(132, 142, 156))
        val density = holder.itemView.resources.displayMetrics.density
        val cardFill = if (selected) Color.argb(244, 20, 23, 31) else Color.argb(226, 13, 16, 22)
        holder.itemView.background = GameSuiteLineDrawable(
            accentColor = accentColor,
            cornerRadiusPx = 20f * density,
            fillColor = cardFill,
            emphasis = if (selected) 0.92f else 0.20f
        )
        holder.selectorLeft.background = GameSuiteLineDrawable(accentColor, 9f * density, Color.argb(232, 13, 16, 22), if (selected) 0.68f else 0.16f)
        holder.selectorRight.background = GameSuiteLineDrawable(accentColor, 9f * density, Color.argb(232, 13, 16, 22), if (selected) 0.68f else 0.16f)
        val targetAlpha = if (selected) 1f else 0.74f
        val targetScale = if (selected) 1f else 0.94f
        holder.itemView.animate().cancel()
        if (holder.itemView.isLaidOut) {
            holder.itemView.animate()
                .alpha(targetAlpha).scaleX(targetScale).scaleY(targetScale)
                .setDuration(230L)
                .setInterpolator(DecelerateInterpolator(1.45f))
                .start()
        } else {
            holder.itemView.alpha = targetAlpha
            holder.itemView.scaleX = targetScale
            holder.itemView.scaleY = targetScale
        }
        holder.itemView.isClickable = selected
        holder.itemView.isFocusable = selected
        holder.itemView.setOnClickListener(if (selected) View.OnClickListener { onCardTap(); onClick(profile) } else null)
        SmoothMotionFeedback.bind(holder.itemView)

        val pkg = profile.packageName
        val realIcon = if (pkg != null) runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull() else null
        if (realIcon != null) holder.icon.setImageDrawable(realIcon)
        else holder.icon.setImageResource(R.drawable.cube_reactor_profile)
    }

    override fun getItemCount(): Int = items.size
}
