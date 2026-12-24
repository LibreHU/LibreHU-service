package org.librehu.core.platform

import org.librehu.core.mcu.McuProtocol
import org.librehu.core.mcu.SerialConfig

/** Where to find the MCU: one port, and the speeds to try there in this order (one = no listening needed). */
data class PortChoice(
    val port: String,
    val bauds: List<Int>,
) {
    val needsProbe: Boolean get() = bauds.size > 1

    fun config(baud: Int = bauds.first()) = SerialConfig(port, baud)
}

object McuPorts {
    /** A UART's name (`/dev/ttyS1`, `/dev/ttyMT1`…): no virtual console (`tty1`), no USB gadget (`ttyGS0`). */
    private val PORT = Regex("/dev/tty(?!GS)[A-Za-z]{1,8}[0-9]{1,3}")

    fun isPort(path: String): Boolean = PORT.matches(path)

    /** [auto] on the port the user chose ([manual]; null = automatic). The speeds to try stay the protocol's. */
    fun withManual(
        auto: PortChoice,
        manual: String?,
    ): PortChoice = if (manual != null && isPort(manual)) auto.copy(port = manual) else auto

    /**
     * Ports to offer, in name then number order: those [found] on the unit without the [taken] ones (CAN box), and the
     * one in use ([keep]) even when it is not found, so that the choice in force always shows.
     */
    fun offered(
        found: Collection<String>,
        keep: String?,
        taken: Set<String>,
    ): List<String> =
        (found.filter { isPort(it) && it !in taken } + listOfNotNull(keep?.takeIf(::isPort)))
            .distinct()
            .sortedWith(compareBy({ it.trimEnd { c -> c.isDigit() } }, { it.takeLastWhile { c -> c.isDigit() }.toInt() }))

    /**
     * An MCU silent since the start means "Android started with the ignition off" (standby), unless the port is one the
     * user chose and no MCU ever answered there: it is then more likely the wrong port, and a standby would turn the
     * screen off before another one can be chosen.
     */
    fun silenceIsIgnitionOff(
        manual: String?,
        answeredBefore: Boolean,
    ): Boolean = manual == null || answeredBefore

    /**
     * The MCU port of [platform] for [protocol]: the platform's first candidate port that exists (the first one when
     * none does), else the protocol's own choice from the unit's properties ([McuProtocol.serialFor]: QF picks its port
     * by `ro.qf.platform`). The speeds keep the protocol's choice first; several are left only when nothing on the unit
     * decided it (FYT without `ro.fyt.mcu_type`): the caller then listens at each one (McuScan) before writing anything.
     */
    fun choose(
        platform: PlatformProfile,
        protocol: McuProtocol,
        prop: (String) -> String?,
        exists: (String) -> Boolean,
    ): PortChoice {
        val own = protocol.serialFor(prop)
        if (platform.serial.isEmpty()) return PortChoice(own.port, listOf(own.baud))
        val candidate = platform.serial.firstOrNull { runCatching { exists(it.port) }.getOrDefault(false) } ?: platform.serial.first()
        if (protocol.serialDecided(prop)) return PortChoice(candidate.port, listOf(own.baud))
        val bauds = if (own.baud in candidate.bauds) listOf(own.baud) + (candidate.bauds - own.baud) else candidate.bauds
        return PortChoice(candidate.port, bauds)
    }
}
