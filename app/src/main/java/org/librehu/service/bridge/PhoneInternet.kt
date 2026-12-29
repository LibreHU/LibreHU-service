package org.librehu.service.bridge

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import org.librehu.core.bridge.BridgeChannel
import org.librehu.core.bridge.BridgeRelay
import org.librehu.core.bridge.RelayProxy

/**
 * The Internet the connected phones offer ([BridgeRelay], request `relay.offer` of the bridge), for LibreHU Apps to
 * update the LibreHU apps when the head unit has none: no hotspot to turn on. LibreHU Apps asks for it through
 * [BridgePairProvider] and downloads through a proxy of this head unit ([RelayProxy]).
 */
class PhoneInternet private constructor(
    context: Context,
) {
    private class Phone(
        val name: String,
        val bluetooth: Boolean,
        val relay: BridgeRelay,
    )

    private val app = context.applicationContext
    private val phones = LinkedHashMap<BridgeChannel, Phone>()

    /** Opened with the first phone, then kept: LibreHU Apps goes on with it when the phone comes back. */
    private var proxy: RelayProxy? = null

    /** The phone at the other end of [ch] offers its Internet, or no longer does. */
    fun offer(
        ch: BridgeChannel,
        name: String,
        bluetooth: Boolean,
        on: Boolean,
    ) {
        if (!on) return gone(ch)
        synchronized(phones) {
            if (ch in phones) return
            phones[ch] = Phone(name, bluetooth, BridgeRelay(ch::sendBinary))
        }
        Log.i(TAG, "Internet offered by a phone over ${if (bluetooth) "Bluetooth" else "Wi-Fi"}")
        app.contentResolver.notifyChange(URI, null)
    }

    /** A binary frame of the phone. */
    fun receive(
        ch: BridgeChannel,
        frame: ByteArray,
    ) {
        synchronized(phones) { phones[ch] }?.relay?.receive(frame)
    }

    fun gone(ch: BridgeChannel) {
        val p = synchronized(phones) { phones.remove(ch) } ?: return
        p.relay.close()
        app.contentResolver.notifyChange(URI, null)
    }

    /** The fastest link, then the last phone that came. */
    private fun best(): Phone? = synchronized(phones) { phones.values.lastOrNull { !it.bluetooth } ?: phones.values.lastOrNull() }

    /** What LibreHU Apps needs to go through the phone; empty without a phone. */
    fun access(): Bundle {
        val p = best() ?: return Bundle.EMPTY
        val way = synchronized(phones) { proxy ?: RelayProxy { best()?.relay }.also { proxy = it } }
        return Bundle().apply {
            putInt("relay_port", way.port)
            putString("relay_key", way.key)
            putString("relay_phone", p.name)
        }
    }

    companion object {
        private const val TAG = "LibreHU-Bridge"

        /** Told to its observers when a phone offers its Internet or leaves. */
        val URI: Uri = Uri.parse("content://org.librehu.service.bridgepair/relay")

        @Volatile
        private var instance: PhoneInternet? = null

        fun get(context: Context): PhoneInternet = instance ?: synchronized(this) { instance ?: PhoneInternet(context).also { instance = it } }
    }
}
