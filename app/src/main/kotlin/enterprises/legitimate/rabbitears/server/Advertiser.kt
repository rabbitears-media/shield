package enterprises.legitimate.rabbitears.server

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

/**
 * Advertises the server over DNS-SD as _rabbit-ears._tcp with TXT id=<server id>, as the server
 * itself does through dns-sd or Avahi, neither of which Android has.
 */
class Advertiser(private val nsd: NsdManager) {
    private var advertised: Pair<String, String?>? = null
    private var listener: NsdManager.RegistrationListener? = null

    /**
     * Registers [name] and [id], replacing a registration of others. A registration that fails is
     * forgotten, so the next call registers again.
     */
    @Synchronized
    fun advertise(name: String, id: String?) {
        if (advertised == name to id) return
        stop()
        val info =
            NsdServiceInfo().apply {
                serviceName = name
                serviceType = "_rabbit-ears._tcp"
                port = PORT
                if (id != null) setAttribute("id", id)
            }
        val l =
            object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {
                    Log.i(TAG, "Advertised as ${info.serviceName}")
                }

                override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) {
                    Log.w(TAG, "LAN discovery registration failed: $error")
                    synchronized(this@Advertiser) {
                        if (listener === this) {
                            listener = null
                            advertised = null
                        }
                    }
                }

                override fun onServiceUnregistered(info: NsdServiceInfo) {}

                override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) {}
            }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
        listener = l
        advertised = name to id
    }

    @Synchronized
    fun stop() {
        listener?.let { runCatching { nsd.unregisterService(it) } }
        listener = null
        advertised = null
    }
}
