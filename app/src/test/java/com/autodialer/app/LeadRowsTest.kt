package com.autodialer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LeadRowsTest {
    private fun lead(n: Int, s: CallSequencer.Status) = Lead("L$n", "90750347${40 + n}", s)

    @Test fun `flat keeps load order`() {
        assertEquals(listOf(ListRow.Item(0), ListRow.Item(1), ListRow.Item(2)), LeadRows.flat(3))
    }
    @Test fun `grouped shows up-next then done with the live call excluded`() {
        val leads = listOf(
            lead(0, CallSequencer.Status.COMPLETED),
            lead(1, CallSequencer.Status.COMPLETED),
            lead(2, CallSequencer.Status.CALLING),
            lead(3, CallSequencer.Status.PENDING),
            lead(4, CallSequencer.Status.PENDING)
        )
        val rows = LeadRows.grouped(leads)
        assertEquals(
            listOf(
                ListRow.Header("UP NEXT"), ListRow.Item(3, true), ListRow.Item(4, false),
                ListRow.Header("DONE"), ListRow.Item(1), ListRow.Item(0)
            ), rows
        )
    }
    @Test fun `grouped skips empty sections`() {
        assertEquals(listOf(ListRow.Header("DONE"), ListRow.Item(0)), LeadRows.grouped(listOf(lead(0, CallSequencer.Status.SKIPPED))))
        assertTrue(LeadRows.grouped(listOf(lead(0, CallSequencer.Status.CALLING))).isEmpty())
    }
}
