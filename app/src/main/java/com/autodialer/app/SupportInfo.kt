package com.autodialer.app

/** Who to write to and what the prepared message says (plain logic - unit-tested). */
object SupportInfo {
    /** The dedicated support mailbox. The app owner's personal contact is never used. */
    const val SUPPORT_EMAIL = "autodialer.support@gmail.com"

    fun buildBody(accountEmail: String, orderId: String?, paymentId: String?, deviceId: String): String =
        "Hello AutoDialer Support,\n\n" +
            "I have paid, but my plan is not active yet. Please check.\n\n" +
            "Account email: ${accountEmail.ifBlank { "-" }}\n" +
            "Order ID: ${orderId ?: "-"}\n" +
            "Payment ID: ${paymentId ?: "-"}\n" +
            "Device ID: $deviceId\n"
}
