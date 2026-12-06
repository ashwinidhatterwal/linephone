package com.bsnlvoip.dialer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ContactsAdapter(
    private val onCallClick: (ContactItem) -> Unit
) : RecyclerView.Adapter<ContactsAdapter.VH>() {

    private var allItems: List<ContactItem> = emptyList()
    private var visibleItems: List<ContactItem> = emptyList()

    fun submitList(items: List<ContactItem>) {
        allItems = items
        visibleItems = items
        notifyDataSetChanged()
    }

    fun filter(query: String) {
        val q = query.trim().lowercase()
        visibleItems = if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter {
                it.name.lowercase().contains(q) ||
                    it.number.replace(" ", "").contains(q)
            }
        }
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_contact, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = visibleItems[position]
        holder.avatar.text = item.name.firstOrNull()?.uppercase() ?: "#"
        holder.name.text = item.name
        holder.number.text = item.number
        holder.itemView.setOnClickListener { onCallClick(item) }
        holder.callBtn.setOnClickListener { onCallClick(item) }
    }

    override fun getItemCount(): Int = visibleItems.size

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.tvAvatar)
        val name: TextView = view.findViewById(R.id.tvContactName)
        val number: TextView = view.findViewById(R.id.tvContactNumber)
        val callBtn: ImageButton = view.findViewById(R.id.btnRowCall)
    }
}
