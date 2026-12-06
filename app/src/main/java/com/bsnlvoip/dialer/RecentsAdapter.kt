package com.bsnlvoip.dialer

import android.provider.CallLog
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class RecentsAdapter(
    private val onCallClick: (RecentCallItem) -> Unit
) : RecyclerView.Adapter<RecentsAdapter.VH>() {

    private var items: List<RecentCallItem> = emptyList()

    fun submitList(list: List<RecentCallItem>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_recent, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.title.text = item.name

        val relTime = DateUtils.getRelativeTimeSpanString(
            item.dateMillis,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        )
        val durText = if (item.durationSec > 0) {
            val mins = item.durationSec / 60
            val secs = item.durationSec % 60
            if (mins > 0) " • ${mins}m ${secs}s" else " • ${secs}s"
        } else {
            ""
        }
        holder.subtitle.text = "${item.number} • $relTime$durText"

        val iconRes = when (item.type) {
            CallLog.Calls.OUTGOING_TYPE -> R.drawable.ic_call_made
            CallLog.Calls.INCOMING_TYPE -> R.drawable.ic_call_received
            else -> R.drawable.ic_call_missed
        }
        holder.typeIcon.setImageResource(iconRes)

        holder.itemView.setOnClickListener { onCallClick(item) }
        holder.callBtn.setOnClickListener { onCallClick(item) }
    }

    override fun getItemCount(): Int = items.size

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val typeIcon: ImageView = view.findViewById(R.id.ivCallType)
        val title: TextView = view.findViewById(R.id.tvRecentTitle)
        val subtitle: TextView = view.findViewById(R.id.tvRecentSubtitle)
        val callBtn: ImageButton = view.findViewById(R.id.btnRecentCall)
    }
}
