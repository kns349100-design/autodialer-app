package com.autodialer.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * The number list. Flat (load order) before and between calls; grouped into "UP NEXT" and "DONE"
 * while a session is running (see [LeadRows]).
 */
class NumberAdapter(
    private val leads: MutableList<Lead>,
    private val outcomeStore: OutcomeStore
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var grouped = false
    private var rows: List<ListRow> = LeadRows.flat(leads.size)

    class LeadHolder(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.tvAvatar)
        val name: TextView = view.findViewById(R.id.tvLeadName)
        val phone: TextView = view.findViewById(R.id.tvLeadPhone)
        val badge: TextView = view.findViewById(R.id.tvBadge)
    }

    class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.tvSectionTitle)
    }

    override fun getItemViewType(position: Int): Int = if (rows[position] is ListRow.Header) TYPE_HEADER else TYPE_LEAD

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) HeaderHolder(inflater.inflate(R.layout.item_section_header, parent, false))
        else LeadHolder(inflater.inflate(R.layout.item_number, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is ListRow.Header -> (holder as HeaderHolder).title.text = row.title
            is ListRow.Item -> bindLead(holder as LeadHolder, row)
        }
    }

    private fun bindLead(holder: LeadHolder, row: ListRow.Item) {
        val lead = leads.getOrNull(row.leadIndex) ?: return
        val hasName = !lead.name.isNullOrBlank()
        val title = if (hasName) lead.name!! else PhoneUtils.display(lead.phone)
        holder.avatar.text = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "#"
        holder.name.text = title
        holder.phone.visibility = if (hasName) View.VISIBLE else View.GONE
        holder.phone.text = PhoneUtils.display(lead.phone)

        val outcome = outcomeStore.findById(lead.outcome)
        holder.badge.visibility = View.VISIBLE
        if (outcome != null) {
            holder.badge.text = outcome.label
            holder.badge.softChip(outcome.color())
        } else {
            val (label, color) = when (lead.status) {
                CallSequencer.Status.PENDING -> if (row.isNext) "Next" to BLUE else "Pending" to AMBER
                CallSequencer.Status.CALLING -> "Calling" to BLUE
                CallSequencer.Status.COMPLETED -> "Completed" to GREEN
                CallSequencer.Status.SKIPPED -> "Skipped" to GREY
            }
            holder.badge.text = label
            holder.badge.softChip(color)
        }
    }

    override fun getItemCount(): Int = rows.size

    /** Call after a lead's status or outcome changed. */
    fun refreshRow(leadIndex: Int) {
        if (grouped) rebuild()
        else if (leadIndex in leads.indices) notifyItemChanged(leadIndex)
    }

    fun setLeads(newLeads: List<Lead>) {
        leads.clear()
        leads.addAll(newLeads)
        rebuild()
    }

    /** Group into UP NEXT / DONE (while calling) or show the plain list. */
    fun setGrouped(value: Boolean) {
        if (grouped != value) {
            grouped = value
            rebuild()
        }
    }

    private fun rebuild() {
        rows = if (grouped) LeadRows.grouped(leads) else LeadRows.flat(leads.size)
        notifyDataSetChanged()
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_LEAD = 1
        const val BLUE = 0xFF4B6FFF.toInt()
        const val AMBER = 0xFFFFB020.toInt()
        const val GREEN = 0xFF2ED47A.toInt()
        const val GREY = 0xFF7B82A8.toInt()
    }
}
