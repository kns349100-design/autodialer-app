package com.autodialer.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class SheetSummary(
    val dayKey: String,
    val title: String,
    val dateLabel: String,
    val calls: Int,
    val positive: Int
)

/** One card per day in the Call Sheets list. */
class SheetSummaryAdapter(
    private var items: List<SheetSummary>,
    private val onClick: (SheetSummary) -> Unit
) : RecyclerView.Adapter<SheetSummaryAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.tvSheetTitle)
        val subtitle: TextView = view.findViewById(R.id.tvSheetSubtitle)
        val calls: TextView = view.findViewById(R.id.tvSheetCalls)
        val positive: TextView = view.findViewById(R.id.tvSheetPositive)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_sheet_summary, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.title.text = item.title
        holder.subtitle.text = item.dateLabel
        holder.calls.text = "${item.calls} calls"
        holder.positive.text = "${item.positive} positive"
        holder.itemView.onTap { onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    fun setItems(newItems: List<SheetSummary>) {
        items = newItems
        notifyDataSetChanged()
    }
}
