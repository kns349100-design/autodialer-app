package com.autodialer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportInfoTest {
    @Test fun `support is the dedicated mailbox, never a personal contact`() {
        assertEquals("autodialer.support@gmail.com", SupportInfo.SUPPORT_EMAIL)
    }
    @Test fun `prepared message carries the ids support needs`() {
        val body = SupportInfo.buildBody("user@example.com", "order_1", "pay_9", "dev-77")
        for (part in listOf("user@example.com", "order_1", "pay_9", "dev-77")) assertTrue(part, body.contains(part))
    }
    @Test fun `missing ids show a dash instead of null`() {
        val body = SupportInfo.buildBody("", null, null, "dev-1")
        assertFalse(body.contains("null"))
        assertTrue(body.contains("Account email: -"))
    }
}
