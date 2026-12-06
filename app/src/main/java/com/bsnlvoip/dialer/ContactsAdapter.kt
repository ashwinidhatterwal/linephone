package com.bsnlvoip.dialer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

class ContactsAdapter(
    private val isFavCheck: (ContactItem) -> Boolean,
    private val onCallClick: (ContactItem) -> Unit,
    private val onEditClick: (ContactItem) -> Unit,
    private val onFavClick: (ContactItem) -> Unit,
    private val onSpeedDialClick: (ContactItem) -> Unit
) : ListAdapter<ContactItem, ContactsAdapter.VH>(DIFF) {

    private var allItems: List<ContactItem> = emptyList()
    private var expandedId: String? = null

    fun setFullList(items: List<ContactItem>, currentQuery: String = "") {
        allItems = items
        filter(currentQuery)
    }

    fun filter(query: String) {
        val q = query.trim().lowercase()
        val qDigits = q.filter { c -> c.isDigit() }
        val filtered = if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter {
                it.name.lowercase().contains(q) ||
                    (qDigits.isNotEmpty() && it.digitsOnly.contains(qDigits))
            }
        }
        submitList(filtered)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_contact, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val isExpanded = item.id == expandedId
        val fav = isFavCheck(item)

        holder.avatar.text = item.name.firstOrNull()?.uppercase() ?: "#"
        holder.name.text = item.name
        holder.number.text = item.number
        holder.favStar.visibility = if (fav) View.VISIBLE else View.GONE
        holder.btnFav.text = if (fav) "Unpin" else "Pin"
        holder.actionDrawer.visibility = if (isExpanded) View.VISIBLE else View.GONE

        holder.rowHeader.setOnClickListener {
            val prevId = expandedId
            expandedId = if (isExpanded) null else item.id
            if (prevId != null) {
                val prevIdx = currentList.indexOfFirst { it.id == prevId }
                if (prevIdx >= 0) notifyItemChanged(prevIdx)
            }
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos)
        }

        holder.btnCall.setOnClickListener { onCallClick(item) }
        holder.btnEdit.setOnClickListener { onEditClick(item) }
        holder.btnFav.setOnClickListener {
            onFavClick(item)
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos)
        }
        holder.btnSpeed.setOnClickListener { onSpeedDialClick(item) }
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val rowHeader: View = view.findViewById(R.id.rowHeader)
        val actionDrawer: View = view.findViewById(R.id.actionDrawer)
        val avatar: TextView = view.findViewById(R.id.tvAvatar)
        val name: TextView = view.findViewById(R.id.tvContactName)
        val number: TextView = view.findViewById(R.id.tvContactNumber)
        val favStar: ImageView = view.findViewById(R.id.ivFavStar)
        val btnCall: Button = view.findViewById(R.id.btnActionCall)
        val btnEdit: Button = view.findViewById(R.id.btnActionEdit)
        val btnFav: Button = view.findViewById(R.id.btnActionFav)
        val btnSpeed: Button = view.findViewById(R.id.btnActionSpeed)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ContactItem>() {
            override fun areItemsTheSame(a: ContactItem, b: ContactItem) = a.id == b.id
            override fun areContentsTheSame(a: ContactItem, b: ContactItem) = a == b
        }
    }
}
