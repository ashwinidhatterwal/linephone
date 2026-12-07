package com.bsnlvoip.dialer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

class FavoritesAdapter(
    private val onFavTap: (ContactItem) -> Unit
) : ListAdapter<ContactItem, FavoritesAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_favorite, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        holder.avatar.text = item.name.firstOrNull()?.uppercase() ?: "#"
        holder.name.text = item.name
        holder.number.text = item.number
        holder.itemView.setOnClickListener { onFavTap(item) }
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.tvFavAvatar)
        val name: TextView = view.findViewById(R.id.tvFavName)
        val number: TextView = view.findViewById(R.id.tvFavNumber)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ContactItem>() {
            override fun areItemsTheSame(a: ContactItem, b: ContactItem) = a.id == b.id
            override fun areContentsTheSame(a: ContactItem, b: ContactItem) = a == b
        }
    }
}
