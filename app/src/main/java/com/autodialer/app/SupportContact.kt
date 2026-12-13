package com.autodialer.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Support is reached by e-mail. The customer's own mail app opens with the subject and the details
 * support needs already filled in, so nothing personal of the app owner is ever shown.
 */
object SupportContact {
    fun emailForPaymentHelp(context: Context, accountEmail: String, orderId: String?, paymentId: String?, deviceId: String) {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:") // only e-mail apps respond to this
            putExtra(Intent.EXTRA_EMAIL, arrayOf(SupportInfo.SUPPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, "Payment issue - plan not active")
            putExtra(Intent.EXTRA_TEXT, SupportInfo.buildBody(accountEmail, orderId, paymentId, deviceId))
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "No email app found. Please write to ${SupportInfo.SUPPORT_EMAIL}", Toast.LENGTH_LONG).show()
        }
    }
}
