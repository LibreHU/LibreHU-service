package org.librehu.service.platform

import org.librehu.core.mcu.McuProtocol
import org.librehu.core.mcu.McuScan
import org.librehu.core.mcu.SerialConfig
import org.librehu.core.platform.PortChoice
import org.librehu.service.hw.TtySerialChannel
import java.io.IOException

/**
 * Tells the MCU's speed apart by listening: the port is opened at each candidate speed in turn and read for
 * [LISTEN_MS], nothing is written. The speed where valid frames of the protocol came out wins; when none convinces
 * (a quiet MCU), the first candidate (the protocol's own choice) is kept. Runs on the service's start-up thread.
 */
object BaudProbe {
    private const val LISTEN_MS = 1200L

    fun probe(
        choice: PortChoice,
        protocol: McuProtocol,
        log: (String) -> Unit,
    ): SerialConfig {
        val results = linkedMapOf<Int, McuScan.Result>()
        for (baud in choice.bauds) results[baud] = listen(choice.port, baud, protocol) ?: continue
        val best = McuScan.best(results)
        log(
            "MCU speed on ${choice.port}: " + results.entries.joinToString { "${it.key} = ${it.value.frames} frames / ${it.value.errors} errors" } +
                " -> ${best ?: "${choice.bauds.first()} (default, nothing convincing)"}",
        )
        return choice.config(best ?: choice.bauds.first())
    }

    /** Bytes read at [baud] during [ms], scored; null when the port does not open. */
    fun listen(
        port: String,
        baud: Int,
        protocol: McuProtocol,
        ms: Long = LISTEN_MS,
    ): McuScan.Result? {
        val channel =
            try {
                TtySerialChannel.open(port, baud)
            } catch (_: IOException) {
                return null
            }
        val out = java.io.ByteArrayOutputStream()
        channel.use { ch ->
            val buf = ByteArray(512)
            val end = System.nanoTime() + ms * 1_000_000
            while (System.nanoTime() < end && out.size() < 64 * 1024) {
                val left = ((end - System.nanoTime()) / 1_000_000).toInt().coerceAtLeast(1)
                val n = ch.read(buf, minOf(left, 200))
                if (n < 0) break
                if (n > 0) out.write(buf, 0, n)
            }
        }
        return McuScan.score(protocol, out.toByteArray())
    }
}
