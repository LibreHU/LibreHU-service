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
