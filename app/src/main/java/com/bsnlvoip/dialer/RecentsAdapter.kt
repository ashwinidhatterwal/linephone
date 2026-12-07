package com.bsnlvoip.dialer

import android.provider.CallLog
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecentsAdapter(
    private val onCallClick: (RecentCallItem) -> Unit,
    private val onEditClick: (RecentCallItem) -> Unit,
    private val onCopyClick: (RecentCallItem) -> Unit
) : ListAdapter<RecentCallItem, RecentsAdapter.VH>(DIFF) {

    private var expandedId: String? = null
    private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("MMM dd", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_recent, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val isExpanded = item.id == expandedId

        holder.title.text = item.name
        holder.subtitle.text = item.number
        holder.time.text = if (DateUtils.isToday(item.dateMillis)) {
            timeFmt.format(Date(item.dateMillis))
        } else {
            dateFmt.format(Date(item.dateMillis))
        }

        val iconRes = when (item.type) {
            CallLog.Calls.OUTGOING_TYPE -> R.drawable.ic_call_made
            CallLog.Calls.INCOMING_TYPE -> R.drawable.ic_call_received
            else -> R.drawable.ic_call_missed
        }
        holder.typeIcon.setImageResource(iconRes)
        holder.actionDrawer.visibility = if (isExpanded) View.VISIBLE else View.GONE

        // Safe expand-before-call prevents accidental dials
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
        holder.btnCopy.setOnClickListener { onCopyClick(item) }
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val rowHeader: View = view.findViewById(R.id.rowHeader)
        val actionDrawer: View = view.findViewById(R.id.actionDrawer)
        val typeIcon: ImageView = view.findViewById(R.id.ivCallType)
        val title: TextView = view.findViewById(R.id.tvRecentTitle)
        val subtitle: TextView = view.findViewById(R.id.tvRecentSubtitle)
        val time: TextView = view.findViewById(R.id.tvRecentTime)
        val btnCall: Button = view.findViewById(R.id.btnActionCall)
        val btnEdit: Button = view.findViewById(R.id.btnActionEdit)
        val btnCopy: Button = view.findViewById(R.id.btnActionCopy)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<RecentCallItem>() {
            override fun areItemsTheSame(a: RecentCallItem, b: RecentCallItem) = a.id == b.id
            override fun areContentsTheSame(a: RecentCallItem, b: RecentCallItem) = a == b
        }
    }
}
