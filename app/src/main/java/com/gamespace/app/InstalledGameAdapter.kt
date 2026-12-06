package com.gamespace.app

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

internal data class InstalledGameApp(val label: String, val packageName: String, val icon: Drawable)

internal class InstalledGameAdapter(
    private var items: List<InstalledGameApp>,
    private val onSelect: (InstalledGameApp) -> Unit,
) : RecyclerView.Adapter<InstalledGameAdapter.Holder>() {
    private var selectedPackage: String? = null
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.imgInstalledIcon)
        val name: TextView = view.findViewById(R.id.txtInstalledName)
        val pkg: TextView = view.findViewById(R.id.txtInstalledPackage)
        val marker: TextView = view.findViewById(R.id.txtInstalledSelected)
    }
    fun submitList(list: List<InstalledGameApp>) { items = list; if (selectedPackage !in items.map { it.packageName }) selectedPackage = null; notifyDataSetChanged() }
    fun select(app: InstalledGameApp) { val old = items.indexOfFirst { it.packageName == selectedPackage }; selectedPackage = app.packageName; if (old >= 0) notifyItemChanged(old); val next = items.indexOfFirst { it.packageName == selectedPackage }; if (next >= 0) notifyItemChanged(next); onSelect(app) }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_installed_game, parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val app = items[position]; val selected = app.packageName == selectedPackage
        holder.icon.setImageDrawable(app.icon); holder.name.text = app.label; holder.pkg.text = app.packageName
        holder.marker.text = if (selected) "✓ SELECTED" else "SELECT"
        holder.itemView.background = androidx.core.content.ContextCompat.getDrawable(holder.itemView.context, if (selected) R.drawable.bg_game_selector_active else R.drawable.bg_game_selector_idle)
        holder.itemView.alpha = if (selected) 1f else 0.82f
        holder.itemView.setOnClickListener { select(app) }
        SmoothMotionFeedback.bind(holder.itemView)
    }
    override fun getItemCount() = items.size
}
