package org.librehu.service.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.librehu.core.platform.McuPorts
import org.librehu.service.R
import org.librehu.service.ServiceState
import org.librehu.service.can.CanBoxPorts
import org.librehu.service.platform.McuPortAccess
import org.librehu.service.platform.PlatformStore

/**
 * The MCU's serial port: found by LibreHU (Automatic), or chosen by hand among this unit's ports. Says whether the MCU
 * really answers there. [onChanged] restarts the link on the new port.
 */
@Composable
internal fun McuPortCard(onChanged: () -> Unit) {
    val store = PlatformStore.get(LocalContext.current)
    val manual by store.mcuPort.collectAsStateWithLifecycle()
    val port by ServiceState.mcuPort.collectAsStateWithLifecycle()
    val canBox by CanBoxPorts.settings.collectAsStateWithLifecycle()
    val found by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { McuPortAccess.list() } }
    McuPortContent(
        manual = manual,
        port = port,
        // One reader per port: the CAN box's own port is not offered.
        ports = McuPorts.offered(found, manual, if (canBox.kind == CanBoxPorts.Kind.SERIAL) setOf(canBox.serialPath) else emptySet()),
    ) {
        store.setMcuPort(it)
        onChanged()
    }
}

@Composable
internal fun McuPortContent(
    manual: String?,
    port: ServiceState.McuPort,
    ports: List<String>,
    onSelect: (String?) -> Unit,
) {
    val auto = port.auto
    val automatic = if (auto != null) stringResource(R.string.mcu_port_auto_is, auto) else stringResource(R.string.mcu_port_auto)
    val used = port.used.orEmpty()
    // No title: the field's own label says it.
    Card {
        Hint(stringResource(R.string.mcu_port_hint))
        CarDropdown(stringResource(R.string.mcu_port), listOf<Pair<String?, String>>(null to automatic) + ports.map { it to it }, manual, onSelect = onSelect)
        when (port.state) {
            ServiceState.PortState.ANSWERS -> StatusLine(stringResource(R.string.mcu_port_answers, used), true)
            ServiceState.PortState.SILENT -> StatusLine(stringResource(R.string.mcu_port_silent, used), false)
            ServiceState.PortState.REFUSED -> StatusLine(stringResource(R.string.mcu_port_refused, used), false)
            ServiceState.PortState.DEAD -> StatusLine(stringResource(R.string.mcu_port_dead, used), false)
            ServiceState.PortState.WAITING -> BodyText(stringResource(R.string.mcu_port_waiting, used))
            ServiceState.PortState.CLOSED -> if (manual != null) BodyText(stringResource(R.string.mcu_port_later))
        }
    }
}
