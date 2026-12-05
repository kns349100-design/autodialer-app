package com.autodialer.app

/** A row of the number list: a section title or a lead. */
sealed class ListRow {
    data class Header(val title: String) : ListRow()
    /** [isNext] marks the first lead still waiting to be called. */
    data class Item(val leadIndex: Int, val isNext: Boolean = false) : ListRow()
}

/** Decides how the list is laid out. Pure logic, so it is unit-tested. */
object LeadRows {

    /** Plain list in the order the numbers were loaded. */
    fun flat(count: Int): List<ListRow> = List(count) { ListRow.Item(it) }

    /**
     * While calling: "UP NEXT" (not called yet, in order) then "DONE" (most recent first).
     * The lead being dialed right now is shown in the call card, so it appears in neither list.
     */
    fun grouped(leads: List<Lead>): List<ListRow> {
        val upcoming = leads.indices.filter { leads[it].status == CallSequencer.Status.PENDING }
        val done = leads.indices.filter {
            leads[it].status == CallSequencer.Status.COMPLETED || leads[it].status == CallSequencer.Status.SKIPPED
        }.reversed()
        val rows = mutableListOf<ListRow>()
        if (upcoming.isNotEmpty()) {
            rows.add(ListRow.Header("UP NEXT"))
            upcoming.forEachIndexed { i, idx -> rows.add(ListRow.Item(idx, isNext = i == 0)) }
        }
        if (done.isNotEmpty()) {
            rows.add(ListRow.Header("DONE"))
            done.forEach { rows.add(ListRow.Item(it)) }
        }
        return rows
    }
}
