package org.librehu.service.bt

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.core.bt.PhoneInternetPlan
import org.librehu.core.bt.PhoneInternetPlan.Link
import org.librehu.core.bt.PhoneInternetPlan.Step
import org.librehu.service.LibreHuService
import org.librehu.service.net.cable.CableInternet

/**
 * The phone's Internet over Bluetooth (network profile, PAN): connected by itself once the phone has its calls and
 * music ([PhoneInternetPlan] says why and when), with what happens in [status] for the Bluetooth page. Main thread.
 */
class PhoneInternet internal constructor(
    private val context: Context,
    private val main: Handler,
    /** False while the maker's Bluetooth service drives the connections: nothing by itself then. */
    private val automatic: () -> Boolean,
) {
    enum class Phase {
        NO_PHONE,
        OFF,
        CONNECTING,

        /** The phone took the link and dropped it, or did not answer: its Bluetooth sharing is off. */
        REFUSED,

        /** Linked, but no Internet comes through. */
        NO_INTERNET,
        CONNECTED,

        /** Another network gives Internet: Bluetooth is not needed. */
        OTHER_NETWORK,
    }

    data class Status(
        /** This ROM has the network profile, and Bluetooth is on. */
        val available: Boolean = false,
        val phase: Phase = Phase.NO_PHONE,
        val phone: String = "",
    )

    private val plan = PhoneInternetPlan(SystemClock::elapsedRealtime)
    private val networks = HashMap<Network, NetworkCapabilities>()
    private var profiles: CarProfiles? = null
    private var phone: BluetoothDevice? = null
    private var shown: Link = Link.OFF
    private val again = Runnable { run() }

    private val network =
        object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) {
                val before = internet()
                networks[network] = capabilities
                if (internet() != before) run()
            }

            override fun onLost(network: Network) {
                networks -= network
                run()
            }
        }

    internal fun start() {
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching { connectivity()?.registerNetworkCallback(request, network, main) }.onFailure { Log.w(TAG, "Networks: $it") }
        current = this
    }

    internal fun stop() {
        current = null
        main.removeCallbacks(again)
        runCatching { connectivity()?.unregisterNetworkCallback(network) }
        networks.clear()
        _status.value = Status()
    }

    private fun connectivity() = context.getSystemService(ConnectivityManager::class.java)

    /** The profiles or the phone linked for calls or music changed. */
    internal fun update(
        profiles: CarProfiles?,
        phone: BluetoothDevice?,
    ) {
        if (profiles === this.profiles && profiles?.pan === pan && phone == this.phone) return
        this.profiles = profiles
        this.phone = phone
        pan = profiles?.pan
        run()
    }

    private var pan: BluetoothProfile? = null

    /** The network link of a device changed (Android's broadcast). */
    internal fun onLink(
        device: BluetoothDevice?,
        state: Int,
    ) {
        if (device == null || device != phone) return
        Log.i(TAG, "Phone Internet: link ${stateName(state)}")
        run()
    }

    /** Asked by the user, whatever the setting. */
    fun connect() {
        main.post {
            val device = phone ?: return@post
            if (link() != Link.OFF) return@post
            plan.connecting(byUser = true)
            ask(device)
        }
    }

    private fun ask(device: BluetoothDevice) {
        Log.i(TAG, "Phone Internet: asked")
        if (profiles?.connect(pan, device) != true) Log.w(TAG, "Phone Internet: Android refused to connect")
        // No answer at all is an answer too.
        main.removeCallbacks(again)
        main.postDelayed(again, CHECK_MS)
        publish()
    }

    private fun link(): Link {
        val device = phone ?: return Link.OFF
        return when (profiles?.state(pan, device)) {
            BluetoothProfile.STATE_CONNECTED -> Link.ON
            BluetoothProfile.STATE_CONNECTING, BluetoothProfile.STATE_DISCONNECTING -> Link.CONNECTING
            else -> Link.OFF
        }
    }

    /** Through Bluetooth, through anything else. */
    private fun internet(): Pair<Boolean, Boolean> {
        val valid = networks.values.filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        // A VPN runs over one of the others; the cable's is Internet of its own.
        val cable = CableInternet.status.value.phase == CableInternet.Phase.CONNECTED
        return valid.any { it.bluetooth() } to
            (cable || valid.any { !it.bluetooth() && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) })
    }

    private fun NetworkCapabilities.bluetooth() = hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) && !hasTransport(NetworkCapabilities.TRANSPORT_VPN)

    private fun run() {
        main.removeCallbacks(again)
        val link = link()
        if (link != shown) {
            shown = link
            plan.onLink(link)
        }
        val device = phone
        when (val step = plan.next(pan != null && enabled(context) && automatic(), device?.address, link, internet().second)) {
            Step.Connect -> {
                plan.connecting()
                device?.let(::ask)
                return
            }
            Step.Disconnect -> {
                Log.i(TAG, "Phone Internet: no longer needed, link off")
                device?.let { profiles?.disconnect(pan, it) }
            }
            is Step.Wait -> main.postDelayed(again, step.ms)
            Step.Nothing -> Unit
        }
        publish()
    }

    private fun publish() {
        val (bluetooth, other) = internet()
        val phase =
            when {
                phone == null -> Phase.NO_PHONE
                link() == Link.ON -> if (bluetooth) Phase.CONNECTED else Phase.NO_INTERNET
                link() == Link.CONNECTING -> Phase.CONNECTING
                other -> Phase.OTHER_NETWORK
                plan.refused -> Phase.REFUSED
                else -> Phase.OFF
            }
        _status.value = Status(pan != null, phase, runCatching { phone?.name }.getOrNull().orEmpty())
    }

    companion object {
        private const val TAG = "LibreHU-BT"
        private const val KEY = "bt_phone_internet"
        private const val CHECK_MS = 3_000L

        const val ACTION_CONNECTION = "android.bluetooth.pan.profile.action.CONNECTION_STATE_CHANGED"

        private val _status = MutableStateFlow(Status())
        val status: StateFlow<Status> = _status.asStateFlow()

        /** While the service runs. */
        var current: PhoneInternet? = null
            private set

        fun enabled(context: Context) = LibreHuService.prefs(context).getBoolean(KEY, true)

        fun setEnabled(
            context: Context,
            on: Boolean,
        ) {
            LibreHuService.prefs(context).edit().putBoolean(KEY, on).apply()
            current?.let { it.main.post(it.again) }
        }

        private fun stateName(state: Int) =
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> "on"
                BluetoothProfile.STATE_CONNECTING -> "connecting"
                BluetoothProfile.STATE_DISCONNECTING -> "disconnecting"
                else -> "off"
            }
    }
}
