package org.librehu.core.bridge

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Semaphore

/**
 * HTTP proxy of the head unit itself (127.0.0.1) in front of the phone's Internet ([BridgeRelay]): LibreHU Apps
 * downloads through it as through any proxy, `CONNECT` only, towards [RelayHosts] only. Any app can reach a local port:
 * without [KEY_USER] and the [key], which only the LibreHU apps can ask for, the answer is 407.
 */
class RelayProxy(
    private val relay: () -> BridgeRelay?,
) : Closeable {
    val key: String = BridgeCrypto.b64(BridgeCrypto.randomBytes(24))
    private val expected = "Basic " + Base64.getEncoder().encodeToString("$KEY_USER:$key".toByteArray())
    private val server = ServerSocket(0, 50, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val places = Semaphore(BridgeRelay.MAX_STREAMS)
    val port: Int get() = server.localPort

    init {
        Thread({
            try {
                while (true) {
                    places.acquire()
                    val s =
                        try {
                            server.accept()
                        } catch (e: Exception) {
                            places.release()
                            throw e
                        }
                    Thread({
                        try {
                            s.use(::serve)
                        } catch (_: Exception) {
                        } finally {
                            places.release()
                        }
                    }, "bridge-proxy-client").apply { isDaemon = true }.start()
                }
            } catch (_: Exception) {
                // Closed.
            }
        }, "bridge-proxy").apply { isDaemon = true }.start()
    }

    override fun close() = server.close()

    private fun serve(s: Socket) {
        s.soTimeout = REQUEST_MS
        s.tcpNoDelay = true
        val input = BufferedInputStream(s.getInputStream())
        val output = s.getOutputStream()

        fun answer(
            status: String,
            more: String = "",
        ) {
            output.write("HTTP/1.1 $status\r\n${more}Content-Length: 0\r\n\r\n".toByteArray())
            output.flush()
        }
        // Asked again with the key on the same connection after a 407.
        repeat(ATTEMPTS) {
            val lines = head(input) ?: return
            val request = lines.first().split(' ')
            val target = request.getOrNull(1).orEmpty()
            if (request.size != 3 || request[0] != "CONNECT") return answer("405 Method Not Allowed", "Allow: CONNECT\r\n")
            val given =
                lines
                    .drop(1)
                    .firstOrNull { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
                    ?.substringAfter(':')
                    ?.trim()
                    .orEmpty()
            if (!BridgeCrypto.same(given.toByteArray(), expected.toByteArray())) {
                answer("407 Proxy Authentication Required", "Proxy-Authenticate: Basic realm=\"LibreHU\"\r\n")
                return@repeat
            }
            if (!RelayHosts.allowed(target.substringBeforeLast(':'), target.substringAfterLast(':').toIntOrNull() ?: 0)) return answer("403 Forbidden")
            val r = relay() ?: return answer("503 No phone")
            val stream = r.open(target)
            if (!stream.connected(CONNECT_MS)) {
                stream.close()
                return answer("502 Bad Gateway")
            }
            output.write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
            output.flush()
            s.soTimeout = 0
            stream.pump(input, output) { s.close() }
            return
        }
    }

    /** The lines of a request, up to its empty line; null when the client left or sends something else. */
    private fun head(input: InputStream): List<String>? {
        val b = StringBuilder()
        while (!b.endsWith("\r\n\r\n")) {
            val c = input.read()
            if (c < 0 || b.length >= MAX_HEAD) return null
            b.append(c.toChar())
        }
        return b.trimEnd().split("\r\n").takeIf { it.first().isNotEmpty() }
    }

    companion object {
        const val KEY_USER = "librehu"
        private const val ATTEMPTS = 3
        private const val MAX_HEAD = 8 * 1024
        private const val REQUEST_MS = 15_000

        /** Name found and server reached by the phone, its mobile data woken up included. */
        private const val CONNECT_MS = 14_000L
    }
}
