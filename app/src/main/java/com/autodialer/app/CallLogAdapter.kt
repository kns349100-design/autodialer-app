package com.autodialer.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** One row per call in a day's sheet. Long-press a row to delete that record. */
class CallLogAdapter(
    private val entries: MutableList<CallLogEntry>,
    private val outcomeStore: OutcomeStore,
    private val onDelete: (Int) -> Unit,
    private val onToggleCollected: (Int) -> Unit,
    private val onCall: (Int) -> Unit,
    private val onWhatsApp: (Int) -> Unit
) : RecyclerView.Adapter<CallLogAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.tvLogAvatar)
        val name: TextView = view.findViewById(R.id.tvLogName)
        val subtitle: TextView = view.findViewById(R.id.tvLogStatus)
        val outcome: TextView = view.findViewById(R.id.tvLogOutcome)
        val collected: TextView = view.findViewById(R.id.tvCollected)
        val call: View = view.findViewById(R.id.btnLogCall)
        val whatsApp: View = view.findViewById(R.id.btnLogWhatsApp)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_call_log, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val entry = entries[position]
        val title = entry.name?.takeIf { it.isNotBlank() } ?: entry.phone
        holder.avatar.text = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "#"
        holder.name.text = title
        holder.subtitle.text = "${entry.phone}  |  ${entry.time}"

        val tag = outcomeStore.findById(entry.outcome)
        holder.outcome.visibility = View.VISIBLE
        if (tag != null) {
            holder.outcome.text = tag.label
            holder.outcome.softChip(tag.color())
        } else {
            holder.outcome.text = entry.status
            holder.outcome.softChip(0xFF7B82A8.toInt())
        }

        // Manual "Collected" mark - only for Resume-tagged entries (the ones followed up on WhatsApp).
        if (tag?.id == Outcome.RESUME.id) {
            holder.collected.visibility = View.VISIBLE
            if (entry.collected) {
                holder.collected.text = "Collected"
                holder.collected.softChip(0xFF2ED47A.toInt())
            } else {
                holder.collected.text = "Collect"
                holder.collected.softChip(0xFF7B82A8.toInt())
            }
            holder.collected.onTap { onToggleCollected(holder.bindingAdapterPosition) }
        } else {
            holder.collected.visibility = View.GONE
        }

        holder.call.onTap { onCall(holder.bindingAdapterPosition) }
        holder.whatsApp.onTap { onWhatsApp(holder.bindingAdapterPosition) }
        holder.itemView.setOnLongClickListener {
            onDelete(holder.bindingAdapterPosition)
            true
        }
    }

    override fun getItemCount(): Int = entries.size

    fun setEntries(newEntries: List<CallLogEntry>) {
        entries.clear()
        entries.addAll(newEntries)
        notifyDataSetChanged()
    }
}
