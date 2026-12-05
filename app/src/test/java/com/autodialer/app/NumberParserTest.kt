package com.autodialer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberParserTest {
    @Test fun `plain number found`() =
        assertEquals(setOf("9075034748"), NumberParser.extractPhoneNumbers("call 9075034748 now"))

    @Test fun `plus 91 with space reported once`() {
        val r = NumberParser.extractPhoneNumbers("+91 9075034748")
        assertEquals(1, r.size)
    }

    @Test fun `same number in two formats is deduped`() {
        val r = NumberParser.extractPhoneNumbers("9075034748, +91 9075034748")
        assertEquals(1, r.size)
    }

    @Test fun `hyphen and space separated`() {
        val r = NumberParser.extractPhoneNumbers("90750-34748 and 98765 43210")
        assertEquals(2, r.size)
    }

    @Test fun `short codes are ignored`() =
        assertTrue(NumberParser.extractPhoneNumbers("OTP 1234 and 567890").isEmpty())

    @Test fun `empty text`() = assertTrue(NumberParser.extractPhoneNumbers("").isEmpty())

    @Test fun `name before number becomes label`() {
        val l = NumberParser.extractLeadsFromLine("Rahul 9075034748", 1)
        assertEquals(1, l.size)
        assertEquals("Rahul", l[0].name)
        assertEquals("9075034748", l[0].phone)
    }

    @Test fun `name after number becomes label`() {
        val l = NumberParser.extractLeadsFromLine("9075034748, Priya", 1)
        assertEquals("Priya", l[0].name)
    }

    @Test fun `no name gets auto label`() {
        val l = NumberParser.extractLeadsFromLine("9075034748", 7)
        assertEquals("Lead 7", l[0].name)
    }

    @Test fun `two numbers one name get numbered labels`() {
        val l = NumberParser.extractLeadsFromLine("Amit 9075034748 9876543210", 1)
        assertEquals(2, l.size)
        assertEquals("Amit 1", l[0].name)
        assertEquals("Amit 2", l[1].name)
    }

    @Test fun `line without number returns empty`() =
        assertTrue(NumberParser.extractLeadsFromLine("just text", 1).isEmpty())
}

class NumberParserLabelTest {
    @Test fun `spaced number does not leak into the name`() {
        val l = NumberParser.extractLeadsFromLine("Priya +91 98765 43210", 1)
        assertEquals("Priya", l[0].name)
    }
    @Test fun `hyphen separated name and leading zero number`() {
        val l = NumberParser.extractLeadsFromLine("Amit - 090750 11111", 1)
        assertEquals("Amit", l[0].name)
    }
    @Test fun `bracketed number keeps name clean`() {
        val l = NumberParser.extractLeadsFromLine("Sunita (+91) 90750 34748", 1)
        assertEquals("Sunita", l[0].name)
    }
}

class NumberParserValidationTest {
    @Test fun `indian mobile starting 6 to 9 is valid`() {
        for (n in listOf("6000000001", "7075034748", "8075034748", "9075034748", "+919075034748", "09075034748"))
            assertTrue(n, NumberParser.isValidPhone(n))
    }

    @Test fun `numbers starting 0 to 5 are rejected`() {
        for (n in listOf("5075034748", "1234567890", "4075034748", "0075034748"))
            assertTrue(n, !NumberParser.isValidPhone(n))
    }

    @Test fun `repeated single digit is rejected`() {
        assertTrue(!NumberParser.isValidPhone("9999999999"))
        assertTrue(!NumberParser.isValidPhone("8888888888"))
    }

    @Test fun `long reference numbers are not cut into a phone number`() {
        // a 16-digit card / account style number must produce NOTHING (it used to yield its first 13 digits)
        assertTrue(NumberParser.extractPhoneNumbers("Ref 9075034748123456 end").isEmpty())
        assertTrue(NumberParser.extractPhoneNumbers("1234567890123456").isEmpty())
    }

    @Test fun `invalid numbers in a line are dropped but valid ones stay`() {
        val l = NumberParser.extractLeadsFromLine("Rahul 1234567890 9075034748", 1)
        assertEquals(1, l.size)
        assertEquals("9075034748", l[0].phone)
    }

    @Test fun `a line with only an invalid number yields no lead`() =
        assertTrue(NumberParser.extractLeadsFromLine("Sunil 5075034748", 1).isEmpty())

    @Test fun `explicit international number is accepted`() {
        val r = NumberParser.extractPhoneNumbers("call +1 415 555 2671 today")
        assertEquals(1, r.size)
        assertEquals("+14155552671", r.first())
    }

    @Test fun `plain 11 digit number without plus is not guessed as international`() =
        assertTrue(NumberParser.extractPhoneNumbers("14155552671").isEmpty())

    @Test fun `same real number in different formats is one lead`() {
        val r = NumberParser.extractPhoneNumbers("9075034748 +91 90750 34748 09075034748")
        assertEquals(1, r.size)
    }
}

class DialableTest {
    @Test fun `every indian format dials as plus 91`() {
        for (n in listOf("9075034748", "09075034748", "919075034748", "+919075034748", "0919075034748", "+91 90750 34748"))
            assertEquals(n, "+919075034748", PhoneUtils.toDialable(n))
    }
    @Test fun `international number keeps its plus`() =
        assertEquals("+14155552671", PhoneUtils.toDialable("+14155552671"))
    @Test fun `whatsapp id has country code and no plus`() {
        assertEquals("919075034748", PhoneUtils.toWhatsAppId("9075034748"))
        assertEquals("919075034748", PhoneUtils.toWhatsAppId("+919075034748"))
        assertEquals("14155552671", PhoneUtils.toWhatsAppId("+14155552671"))
    }
}

class PhoneDisplayTest {
    @Test fun `indian numbers are grouped for reading`() {
        assertEquals("+91 90750 34748", PhoneUtils.display("9075034748"))
        assertEquals("+91 90750 34748", PhoneUtils.display("+919075034748"))
        assertEquals("+91 90750 34748", PhoneUtils.display("09075034748"))
    }
    @Test fun `other numbers are left alone`() {
        assertEquals("+14155552671", PhoneUtils.display("+14155552671"))
    }
}
