package com.autodialer.app

object PhoneUtils {
    /**
     * Normalizes a phone number to a canonical "91XXXXXXXXXX" digits-only form so the SAME
     * number typed/scanned in different formats (9075034748, +919075034748, 09075034748,
     * 91-9075034748, etc) is always recognized as the same number. This is the single source
     * of truth used everywhere a number needs to be compared - duplicate detection inside a
     * pasted list, "already called in last N days" checks, and the final safety check right
     * before dialing. Never used for what's actually dialed - the original phone string is
     * still what gets passed to ACTION_CALL.
     */
    fun normalize(phone: String): String {
        val digits = phone.filter { it.isDigit() }
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91${digits.substring(1)}"
            digits.length == 12 && digits.startsWith("91") -> digits
            digits.length == 13 && digits.startsWith("091") -> "91${digits.substring(3)}"
            digits.length == 14 && digits.startsWith("0091") -> "91${digits.substring(4)}"
            else -> digits
        }
    }

    /**
     * The exact string handed to the phone app. An Indian number in ANY written form
     * (9075034748, 09075034748, 919075034748, +91 90750 34748) becomes "+919075034748" so the
     * network can never read a bare "91..." as a local number and ring a wrong person.
     * An explicit international number keeps its "+"; anything else falls back to plain digits.
     */
    fun toDialable(phone: String): String {
        val raw = phone.trim()
        val normalized = normalize(raw)
        return when {
            normalized.length == 12 && normalized.startsWith("91") -> "+$normalized"
            raw.startsWith("+") -> "+" + raw.filter { it.isDigit() }
            else -> normalized
        }
    }

    /** Digits-only international form for wa.me links (country code first, no "+"). */
    fun toWhatsAppId(phone: String): String = toDialable(phone).filter { it.isDigit() }

    /** Friendly form for screens: "+91 90750 34748". Anything that is not an Indian mobile is shown as typed. */
    fun display(phone: String): String {
        val n = normalize(phone.trim())
        return if (n.length == 12 && n.startsWith("91")) "+91 ${n.substring(2, 7)} ${n.substring(7)}" else phone.trim()
    }
}
