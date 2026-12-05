package com.autodialer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportAnalyzerTest {
    @Test fun `pdf example - reasons for skipped entries`() {
        val raw = "Rahul, 9075034748\n1234567890\n9999999999\n9075034748123456\nPriya 9822011223"
        val r = ImportAnalyzer.analyze(raw, emptySet())
        assertEquals(2, r.ready.size)
        assertEquals(3, r.skipped.size)
        assertEquals("Not a valid mobile number", r.skipped[0].reason)
        assertEquals("Repeated digits", r.skipped[1].reason)
        assertEquals("Reference number, not a phone", r.skipped[2].reason)
    }
    @Test fun `duplicates and already-called are counted separately`() {
        val raw = "9075034748\n+91 90750 34748\n9822011223\n7058044771"
        val r = ImportAnalyzer.analyze(raw, setOf(PhoneUtils.normalize("9822011223")))
        assertEquals(1, r.duplicates)
        assertEquals(1, r.alreadyCalled)
        assertEquals(2, r.ready.size)
    }
    @Test fun `short and text-only lines get clear reasons`() {
        assertEquals("Number is too short", ImportAnalyzer.explain("call 98765 now").reason)
        assertEquals("No phone number found", ImportAnalyzer.explain("Rahul Sharma").reason)
    }
    @Test fun `long skipped text is trimmed for display`() {
        assertTrue(ImportAnalyzer.explain("x".repeat(80)).text.length <= 26)
    }
    @Test fun `empty input gives an empty report`() {
        val r = ImportAnalyzer.analyze("  \n \n", emptySet())
        assertTrue(r.ready.isEmpty() && r.skipped.isEmpty())
    }
}

