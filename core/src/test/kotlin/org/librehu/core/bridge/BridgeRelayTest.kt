package org.librehu.core.bridge

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The phone's Internet for the head unit's updates, over the real encrypted channel, a local server as the Internet. */
class BridgeRelayTest {
    private val local = InetAddress.getByName("127.0.0.1")
    private val open = CopyOnWriteArrayList<Closeable>()

    @After fun end() = open.forEach { runCatching { it.close() } }

    /** Both ends of a link: what the head unit and the phone do in their read loops. */
    private inner class Link(
        dial: (BridgeRelay.Stream, String) -> Unit,
    ) {
        val json = LinkedBlockingQueue<JsonObject>()
        val used = CopyOnWriteArrayList<Boolean>()
        private val listen = ServerSocket(0, 1, local).also { open += it }
        private val static = BridgeCrypto.newKeyPair()
        private val phoneSocket: Socket
        val unit: BridgeChannel
        val phone: BridgeChannel
        val unitRelay: BridgeRelay
        val phoneRelay: BridgeRelay

        init {
            var server: BridgeChannel? = null
            val t =
                thread {
                    val s = listen.accept().also { open += it }
                    server = BridgeChannel.accept(s.getInputStream(), s.getOutputStream(), static)
                }
            phoneSocket = Socket(local, listen.localPort).also { open += it }
            phone = BridgeChannel.connect(phoneSocket.getInputStream(), phoneSocket.getOutputStream(), null)
            t.join(5_000)
            unit = server!!
            unitRelay = BridgeRelay(unit::sendBinary)
            phoneRelay = BridgeRelay(phone::sendBinary, { s, target -> thread { dial(s, target) } }) { used += it }
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val f = unit.receiveAny()
                        if (f is ByteArray) assertTrue(unitRelay.receive(f)) else json += f as JsonObject
                    }
                }
                unitRelay.close()
            }
            thread(isDaemon = true) {
                runCatching { while (true) phoneRelay.receive(phone.receiveAny() as ByteArray) }
                phoneRelay.close()
            }
        }

        fun cut() = phoneSocket.close()
    }

    /** A server that answers each connection with [body] after the first line it gets, then closes. */
    private fun internet(body: ByteArray): (BridgeRelay.Stream, String) -> Unit {
        val server = ServerSocket(0, 50, local).also { open += it }
        thread(isDaemon = true) {
            runCatching {
                while (true) {
                    val s = server.accept()
                    thread {
                        s.use {
                            it.getInputStream().bufferedReader().readLine()
                            it.getOutputStream().write(body)
                        }
                    }
                }
            }
        }
        return { stream, _ ->
            val s = Socket(local, server.localPort)
            stream.accept()
            stream.pump(s.getInputStream(), s.getOutputStream()) { s.close() }
        }
    }

    private fun proxy(relay: () -> BridgeRelay?) = RelayProxy(relay).also { open += it }

    private fun connect(
        p: RelayProxy,
        target: String,
        key: String?,
    ): Pair<Socket, String> {
        val s = Socket(local, p.port).also { open += it }
        s.soTimeout = 20_000
        val auth = key?.let { "Proxy-Authorization: Basic ${Base64.getEncoder().encodeToString("${RelayProxy.KEY_USER}:$it".toByteArray())}\r\n" }.orEmpty()
        s.getOutputStream().write("CONNECT $target HTTP/1.1\r\nHost: $target\r\n$auth\r\n".toByteArray())
        return s to head(s)
    }

    private fun head(s: Socket): String {
        val b = StringBuilder()
        while (!b.endsWith("\r\n\r\n")) b.append(s.getInputStream().read().also { check(it >= 0) { "closed after '$b'" } }.toChar())
        return b.toString()
    }

    @Test fun downloadsThroughThePhone() {
        val file = ByteArray(5_000_000) { (it * 31 + it / 7).toByte() }
        val link = Link(internet(file))
        val p = proxy { link.unitRelay }
        val got =
            (1..4)
                .map {
                    val out = arrayOf(ByteArray(0))
                    thread {
                        val (s, h) = connect(p, "github.com:443", p.key)
                        assertTrue(h, h.startsWith("HTTP/1.1 200 "))
                        s.getOutputStream().write("GET\n".toByteArray())
                        out[0] = s.getInputStream().readBytes()
                    } to out
                }.map { (t, out) ->
                    t.join(30_000)
                    out[0]
                }
        got.forEach { assertTrue("${it.size} bytes", it.contentEquals(file)) }
        // Released once the four are over, and only then.
        val t = System.currentTimeMillis()
        while (link.used.lastOrNull() != false && System.currentTimeMillis() - t < 5_000) Thread.sleep(10)
        assertEquals(false, link.used.last())
        assertTrue("${link.phoneRelay.passed}", link.phoneRelay.passed >= 4L * file.size)
    }

    /** Someone who reads nothing holds up neither the values nor the other downloads. */
    @Test fun aStoppedReaderDoesNotHoldUpTheLink() {
        val link = Link(internet(ByteArray(3_000_000)))
        val stopped = link.unitRelay.open("github.com:443")
        assertTrue(stopped.connected(5_000))
        stopped.write("GET\n".toByteArray())
        Thread.sleep(300)
        assertTrue("${link.phoneRelay.passed}", link.phoneRelay.passed <= BridgeRelay.WINDOW + 10L)
        link.phone.send(buildJsonObject { put("id", 1) })
        assertEquals(JsonPrimitive(1), link.json.poll(3, TimeUnit.SECONDS)?.get("id"))
        val other = link.unitRelay.open("github.com:443")
        assertTrue(other.connected(5_000))
        other.write("GET\n".toByteArray())
        var n = 0
        while (true) n += (other.read() ?: break).size
        assertEquals(3_000_000, n)
        stopped.close()
    }

    @Test fun theLocalProxyIsNotForEveryone() {
        val link = Link(internet("ok".toByteArray()))
        val p = proxy { link.unitRelay }
        assertTrue(connect(p, "github.com:443", null).second.startsWith("HTTP/1.1 407 "))
        assertTrue(connect(p, "github.com:443", "wrong").second.startsWith("HTTP/1.1 407 "))
        assertTrue(connect(p, "example.com:443", p.key).second.startsWith("HTTP/1.1 403 "))
        assertTrue(connect(p, "github.com:80", p.key).second.startsWith("HTTP/1.1 403 "))
        assertTrue(connect(proxy { null }, "github.com:443", null).second.startsWith("HTTP/1.1 407 "))
        val none = proxy { null }
        assertTrue(connect(none, "github.com:443", none.key).second.startsWith("HTTP/1.1 503 "))
        assertEquals(0L, link.phoneRelay.passed)
        // As Android's HTTP client does: the same connection again, with the key.
        val (s, _) = connect(p, "github.com:443", null)
        val auth = Base64.getEncoder().encodeToString("${RelayProxy.KEY_USER}:${p.key}".toByteArray())
        s.getOutputStream().write("CONNECT github.com:443 HTTP/1.1\r\nProxy-Authorization: Basic $auth\r\n\r\n".toByteArray())
        assertTrue(head(s).startsWith("HTTP/1.1 200 "))
    }

    @Test fun aServerOutOfReachIsAnAnswer() {
        val link = Link({ s, _ -> s.close("no route") })
        val p = proxy { link.unitRelay }
        assertTrue(connect(p, "github.com:443", p.key).second.startsWith("HTTP/1.1 502 "))
    }

    @Test fun aLostLinkEndsTheDownload() {
        val link = Link(internet(ByteArray(50_000_000)))
        val p = proxy { link.unitRelay }
        val (s, h) = connect(p, "github.com:443", p.key)
        assertTrue(h.startsWith("HTTP/1.1 200 "))
        s.getOutputStream().write("GET\n".toByteArray())
        s.getInputStream().read()
        link.cut()
        val n = runCatching { s.getInputStream().readBytes().size }.getOrDefault(0)
        assertTrue("$n", n < 50_000_000)
        assertTrue(runCatching { link.unitRelay.open("github.com:443") }.isFailure)
    }

    @Test fun aPeerThatSendsTooMuchIsCutOff() {
        val sent = CopyOnWriteArrayList<ByteArray>()
        val r = BridgeRelay({ sent += it })
        val s = r.open("github.com:443")
        val frame = byteArrayOf('R'.code.toByte(), 'D'.code.toByte(), 0, 0, 0, 1) + ByteArray(BridgeRelay.CHUNK)
        repeat(BridgeRelay.WINDOW / BridgeRelay.CHUNK + 1) { r.receive(frame) }
        assertNull(s.read())
        assertEquals('C'.code.toByte(), sent.last()[1])
        // Not a frame of the relay (video), or a broken one: no effect.
        assertFalse(r.receive(byteArrayOf('K'.code.toByte(), 1, 2)))
        assertTrue(r.receive(byteArrayOf('R'.code.toByte(), 'D'.code.toByte())))
        assertFalse(r.receive(ByteArray(0)))
    }

    @Test fun onlyTheServersOfTheUpdates() {
        for (h in listOf("github.com", "API.github.com", "raw.githubusercontent.com", "release-assets.githubusercontent.com", "librehu.github.io")) {
            assertTrue(h, RelayHosts.allowed(h, 443))
        }
        for (h in listOf("", ".githubusercontent.com", "a.b.githubusercontent.com", "evilgithubusercontent.com", "github.com.evil.net", "x.github.io", "127.0.0.1", "gist.github.com", "a\r\n.githubusercontent.com")) {
            assertFalse(h, RelayHosts.allowed(h, 443))
        }
        assertFalse(RelayHosts.allowed("github.com", 22))
    }
}
