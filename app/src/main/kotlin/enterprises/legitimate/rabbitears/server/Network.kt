package enterprises.legitimate.rabbitears.server

import android.content.Context
import android.net.ConnectivityManager
import java.net.Inet4Address

/** The server's address on the default network, or null without one. */
fun address(context: Context): String? {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val ip =
        cm.getLinkProperties(cm.activeNetwork)
            ?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress ?: return null
    return "http://$ip:$PORT"
}
