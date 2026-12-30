package org.librehu.service.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * Android's wired networks (USB adapters, USB tethering), followed from the first [watch] until the end of the
 * process: Android tells each one present at once, then every change. Read from any thread.
 */
object WiredNetworks {
    private const val TAG = "LibreHU-Wired"

    private val capabilities = ConcurrentHashMap<Network, NetworkCapabilities>()
    private val links = ConcurrentHashMap<Network, LinkProperties>()
    private var watching = false

    private val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                capabilities[network] = networkCapabilities
            }

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: LinkProperties,
            ) {
                links[network] = linkProperties
            }

            override fun onLost(network: Network) {
                capabilities -= network
                links -= network
            }
        }

    /** An Ethernet network is up. */
    val up: Boolean get() = capabilities.isNotEmpty()

    /** One of them reaches the Internet. */
    val validated: Boolean get() = capabilities.values.any { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }

    /** Starts following them; a refusal of Android (SecurityException) is tried again at the next call. */
    @Synchronized
    fun watch(context: Context) {
        if (watching) return
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        watching =
            runCatching { context.applicationContext.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, callback) }
                .onFailure { Log.w(TAG, "Not followed: $it") }
                .isSuccess
    }

    /** What Android uses on the interface [name] now, or null when it has no network there. */
    fun link(name: String): LinkProperties? = links.values.firstOrNull { it.interfaceName == name }
}
