package org.librehu.core.mcu

/**
 * LibreHU holding the MCU in place of the maker's service (QF `com.qf.framework`, FYT `com.syu.ms`, KSW
 * `com.wits.pms`), as it does with ivi-services on Jancar. The maker's packages are disabled on the user's request;
 * a driver that never gets the MCU's answer must give the MCU back, or the unit loses its power management (start-up
 * handshake, standby). Rules:
 * - each boot with the takeover active counts as a failed start until the MCU answers ([onHandshake]);
 * - [maxFailedStarts] failed starts in a row: the next start gives the MCU back ([Decision.ROLL_BACK]) before
 *   opening the port;
 * - the MCU silent after every try of a start ([onMcuSilent]): back at once.
 * The store must write synchronously (the unit may lose power right after a start).
 */
class TakeoverGuard(
    private val store: Store,
    private val maxFailedStarts: Int = 2,
) {
    interface Store {
        /** Maker's packages LibreHU disabled; empty = no takeover. */
        var disabled: List<String>

        /** Boots since the MCU's last answer. */
        var failedStarts: Int

        /** Boot that was counted last (several link restarts in one boot count once). */
        var lastBoot: String
    }

    enum class Decision { NONE, PROCEED, ROLL_BACK }

    val active: Boolean get() = store.disabled.isNotEmpty()

    val packages: List<String> get() = store.disabled

    val failedStarts: Int get() = store.failedStarts

    /** [packages] were disabled: LibreHU holds the MCU from now on. */
    fun tookOver(
        packages: List<String>,
        boot: String,
    ) {
        require(packages.isNotEmpty())
        store.disabled = packages
        store.failedStarts = 0
        store.lastBoot = boot
    }

    /** Before the port is opened, at each start of the link during [boot]. */
    fun onStart(boot: String): Decision {
        if (!active) return Decision.NONE
        if (boot == store.lastBoot) return Decision.PROCEED
        if (store.failedStarts >= maxFailedStarts) return Decision.ROLL_BACK
        store.failedStarts = store.failedStarts + 1
        store.lastBoot = boot
        return Decision.PROCEED
    }

    /** The MCU answered: this boot is a good one. */
    fun onHandshake() {
        if (active && store.failedStarts != 0) store.failedStarts = 0
    }

    /** No answer after every try of the start-up message. */
    fun onMcuSilent(): Decision = if (active) Decision.ROLL_BACK else Decision.NONE

    /** The packages to enable again; the takeover is forgotten. */
    fun rolledBack(): List<String> {
        val p = store.disabled
        store.disabled = emptyList()
        store.failedStarts = 0
        return p
    }

    companion object {
        /**
         * Proof that the profile's port is the one the maker's service uses: [holders] are the command lines of the
         * processes that have [port] open. Null = proven, else why not.
         */
        fun portProof(
            port: String,
            packages: List<String>,
            holders: List<String>,
        ): String? {
            val names = holders.map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isEmpty()) return "no process has $port open: wrong port for this unit?"
            val vendor = names.filter { n -> packages.any { n == it || n.startsWith("$it:") } }
            return if (vendor.isNotEmpty()) null else "$port is held by ${names.distinct().joinToString()}, not by ${packages.joinToString()}"
        }
    }
}
