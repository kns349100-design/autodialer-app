package android.app
import android.content.Intent
import android.telephony.TelephonyManager
open class Activity {
    companion object { const val TELEPHONY_SERVICE = "phone" }
    val telephony = TelephonyManager()
    /** Numbers as the leads were written (the canonical "+91" prefix the app adds is stripped back). */
    val dialed = java.util.Collections.synchronizedList(mutableListOf<String>())
    /** Exactly what was handed to the phone app. */
    val dialedUris = java.util.Collections.synchronizedList(mutableListOf<String>())
    var failDial: RuntimeException? = null
    fun getSystemService(name: String): Any? = telephony
    fun startActivity(i: Intent) { failDial?.let { throw it }; val raw = i.data.toString().removePrefix("tel:"); dialedUris.add(raw); dialed.add(if (raw.startsWith("+91") && raw.length == 13) raw.substring(3) else raw) }
}
