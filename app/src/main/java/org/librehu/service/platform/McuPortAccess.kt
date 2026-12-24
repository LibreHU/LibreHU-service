package org.librehu.service.platform

import android.os.Process
import android.system.Os
import android.system.OsConstants
import org.librehu.core.platform.Fingerprints
import org.librehu.core.platform.McuPorts
import org.librehu.service.root.RootShell
import java.io.File

/** The serial ports of this unit, and the right to open the one the user chose for the MCU. */
object McuPortAccess {
    /**
     * Ports to choose from. Android hides `/dev` from most apps: listed as root then, else the ports an MCU was seen on
     * among the known head units (those that show, or all of them). Off the main thread.
     */
    fun list(): List<String> {
        val names = File("/dev").list()?.toList() ?: RootShell.run("ls /dev", timeoutS = 5)?.split(Regex("\\s+")).orEmpty()
        return names.map { "/dev/$it" }.filter(McuPorts::isPort).ifEmpty {
            Fingerprints.SERIAL_PORTS.filter { File(it).exists() }.ifEmpty { Fingerprints.SERIAL_PORTS }
        }
    }

    /**
     * Lets this app open [port] when the ROM keeps it for another user: root makes this app its owner, the group (the
     * maker's or the system's programs) keeps its access and no other app gets any. Until the next boot. Nothing to do
     * when the port already opens; without root the link then says that the port is refused.
     */
    fun ensure(
        port: String,
        log: (String) -> Unit,
    ) {
        if (!McuPorts.isPort(port) || opens(port)) return
        val q = RootShell.quote(port)
        val done = RootShell.run("[ -c $q ] && chown ${Process.myUid()} $q && chmod 660 $q", timeoutS = 4) != null
        log("MCU port $port is not open to this app: " + if (done) "opened by root until the next boot" else "no such port, or no root to open it")
    }

    private fun opens(port: String): Boolean = runCatching { Os.access(port, OsConstants.R_OK or OsConstants.W_OK) }.getOrDefault(false)
}
