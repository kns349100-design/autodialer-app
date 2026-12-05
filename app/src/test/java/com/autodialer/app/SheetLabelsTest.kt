package com.autodialer.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetLabelsTest {
    @Test fun `today and yesterday`() {
        assertEquals("Today", SheetLabels.title("2026-12-01", "2026-12-01"))
        assertEquals("Yesterday", SheetLabels.title("2026-11-30", "2026-12-01"))
    }
    @Test fun `older days use the weekday`() {
        assertEquals("Sunday", SheetLabels.title("2026-11-29", "2026-12-01"))
        assertEquals("Saturday", SheetLabels.title("2026-11-28", "2026-12-01"))
    }
    @Test fun `date label is short and clear`() {
        assertEquals("1 Dec 2026", SheetLabels.dateLabel("2026-12-01"))
        assertEquals("29 Nov 2026", SheetLabels.dateLabel("2026-11-29"))
    }
    @Test fun `bad input never crashes`() {
        assertEquals("oops", SheetLabels.dateLabel("oops"))
        assertEquals("oops", SheetLabels.title("oops", "2026-12-01"))
    }
}
