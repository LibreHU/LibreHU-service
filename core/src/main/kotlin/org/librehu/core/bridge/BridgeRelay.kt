package org.librehu.core.bridge

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The only servers a phone reaches for the head unit: those LibreHU Apps updates from. Checked on the phone (it never
 * becomes a way out for anything else) and on the head unit.
 */
object RelayHosts {
    const val PORT = 443
    private val NAMES = setOf("github.com", "api.github.com", "librehu.github.io")

    /** Files of the releases and of the repositories: GitHub redirects to several names under this one. */
    private const val FILES = ".githubusercontent.com"

    fun allowed(
        host: String,
        port: Int,
    ): Boolean {
        if (port != PORT || host.length > 253) return false
        val h = host.lowercase(java.util.Locale.ROOT)
        if (h in NAMES) return true
        val name = h.removeSuffix(FILES)
        return name != h && name.isNotEmpty() && name.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
    }
}

/**
 * The phone's Internet for the head unit's updates, inside the bridge's encrypted channel: the head unit opens streams
 * ([open]), the phone connects each one to an allowed server ([onOpen]) and both copy bytes ([Stream.pump]). What passes
 * is HTTPS between the head unit and the server: the phone cannot read or change it. Same file in both apps.
 *
 * Binary frames ([BridgeChannel.sendBinary]) of 6 bytes, then the data: `R` (the shared screen's start with `C`, `K` or
 * `P`), the kind, the stream's number (4 bytes, big-endian).
 * - `O` head unit → phone: open, data = `host:port`;
 * - `A` phone → head unit: connected;
 * - `D` both ways: at most [CHUNK] bytes of the stream;
 * - `W` both ways: the reader took that many bytes (4 bytes), as many may follow. At most [WINDOW] are on their way: a
 *   slow reader never holds up the channel, which also carries the values and the touches;
 * - `C` both ways: closed, data = the reason, empty for a normal end.
 */
class BridgeRelay(
    private val send: (ByteArray) -> Unit,
    /** Phone: a stream to connect to `host:port`, on the thread that reads the channel. Null on the head unit. */
    private val onOpen: ((stream: Stream, target: String) -> Unit)? = null,
    /** The first stream opened (true), or the last one closed (false). */
    private val onUse: (Boolean) -> Unit = {},
) {
    private val streams = HashMap<Int, Stream>()
    private val numbers = AtomicInteger(1)
    private var ended = false

    private val bytes = AtomicLong()

    /** Bytes of the streams since the link is up, both ways. */
    val passed: Long get() = bytes.get()

    /** Head unit: a new stream to [target] (`host:port`); [Stream.connected] tells when the phone reached it. */
    fun open(target: String): Stream {
        val s = add(numbers.getAndIncrement()) ?: throw IOException("too many connections through the phone")
        try {
            send(frame(OPEN, s.id, target.toByteArray()))
        } catch (e: Exception) {
            s.close()
            throw e
        }
        return s
    }

    /** A binary frame of the channel; false when it is not one of the relay. Never waits. */
    fun receive(frame: ByteArray): Boolean {
        if (!isRelay(frame)) return false
        if (frame.size < HEADER) return true
        val id = ByteBuffer.wrap(frame, 2, 4).int
        if (frame[1] == OPEN) {
            if (onOpen == null) return true
            val s = add(id)
            if (s == null) tell(CLOSE, id, "busy".toByteArray()) else onOpen.invoke(s, String(frame, HEADER, frame.size - HEADER))
            return true
        }
        val s = synchronized(streams) { streams[id] } ?: return true
        when (frame[1]) {
            ACCEPT -> s.accepted()
            DATA -> s.arrived(frame.copyOfRange(HEADER, frame.size))
            WINDOW_MORE -> if (frame.size == HEADER + 4) s.granted(ByteBuffer.wrap(frame, HEADER, 4).int)
            CLOSE -> s.over(String(frame, HEADER, frame.size - HEADER))
        }
        return true
    }

    /** The link is lost: every stream ends. */
    fun close() {
        val all =
            synchronized(streams) {
                ended = true
                streams.values.toList()
            }
        all.forEach { it.over("the phone is no longer connected") }
    }

    private fun add(id: Int): Stream? {
        val s = Stream(id)
        val first =
            synchronized(streams) {
                if (ended || streams.size >= MAX_STREAMS || id in streams) return null
                streams[id] = s
                streams.size == 1
            }
        if (first) onUse(true)
        return s
    }

    private fun remove(id: Int) {
        val last = synchronized(streams) { streams.remove(id) != null && streams.isEmpty() }
        if (last) onUse(false)
    }

    private fun tell(
        kind: Byte,
        id: Int,
        data: ByteArray = ByteArray(0),
    ) {
        runCatching { send(frame(kind, id, data)) }
    }

    inner class Stream internal constructor(
        internal val id: Int,
    ) {
        private val lock = ReentrantLock()
        private val changed = lock.newCondition()
        private val waiting = ArrayDeque<ByteArray>()
        private var held = 0
        private var credit = WINDOW
        private var taken = 0
        private var up = false

        /** The other side sends nothing more; what arrived before can still be read. */
        private var over = false
        private var closed = false

        /** Why the other side closed; empty for a normal end. */
        var reason = ""
            private set

        /** Head unit: waits until the phone reached the server; false when it could not, or not in time. */
        fun connected(timeoutMs: Long): Boolean =
            lock.withLock {
                var left = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
                while (!up && !over && left > 0) left = changed.awaitNanos(left)
                up && !closed
            }

        /** Phone: the server is reached. */
        fun accept() = send(frame(ACCEPT, id))

        /** The next bytes of the other side, waited for; null at the end. */
        fun read(): ByteArray? {
            var more = 0
            val data =
                lock.withLock {
                    while (waiting.isEmpty() && !over) changed.await()
                    val b = waiting.removeFirstOrNull() ?: return null
                    held -= b.size
                    taken += b.size
                    // Told by quarters of the window, not at each piece.
                    if (taken >= WINDOW / 4 && !over) {
                        more = taken
                        taken = 0
                    }
                    b
                }
            if (more > 0) tell(WINDOW_MORE, id, ByteBuffer.allocate(4).putInt(more).array())
            return data
        }

        /** Sends [length] bytes, waiting while the other side has not read enough. */
        fun write(
            data: ByteArray,
            length: Int = data.size,
        ) {
            var at = 0
            while (at < length) {
                val n =
                    lock.withLock {
                        while (credit == 0 && !over) changed.await()
                        if (over) throw IOException("stream closed")
                        minOf(credit, CHUNK, length - at).also { credit -= it }
                    }
                send(frame(DATA, id, data, at, n))
                bytes.addAndGet(n.toLong())
                at += n
            }
        }

        fun close(why: String = "") {
            val told =
                lock.withLock {
                    if (closed) return
                    closed = true
                    val o = over
                    over = true
                    waiting.clear()
                    changed.signalAll()
                    o
                }
            // Out of the list first: an answer to this frame finds nothing more here.
            remove(id)
            if (!told) tell(CLOSE, id, why.toByteArray())
        }

        /**
         * Copies both ways between the stream and a socket's [input] and [output] until one of them ends, then closes
         * the stream and the socket ([shut]).
         */
        fun pump(
            input: InputStream,
            output: OutputStream,
            shut: () -> Unit,
        ) {
            val writer =
                Thread({
                    try {
                        while (true) {
                            output.write(read() ?: break)
                            output.flush()
                        }
                    } catch (_: Exception) {
                    } finally {
                        close()
                        runCatching(shut)
                    }
                }, "bridge-relay-$id").apply {
                    isDaemon = true
                    start()
                }
            try {
                val buf = ByteArray(CHUNK)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    write(buf, n)
                }
            } catch (_: Exception) {
            } finally {
                close()
                runCatching(shut)
                writer.join()
            }
        }

        internal fun accepted() =
            lock.withLock {
                up = true
                changed.signalAll()
            }

        internal fun arrived(data: ByteArray) {
            val tooMuch =
                lock.withLock {
                    if (over) return
                    held += data.size
                    if (held <= WINDOW) {
                        waiting += data
                        changed.signalAll()
                    }
                    held > WINDOW
                }
            if (tooMuch) close("window exceeded") else bytes.addAndGet(data.size.toLong())
        }

        internal fun granted(n: Int) =
            lock.withLock {
                credit = (credit + n.coerceIn(0, WINDOW)).coerceAtMost(WINDOW)
                changed.signalAll()
            }

        internal fun over(why: String) {
            lock.withLock {
                if (over) return
                over = true
                reason = why
                changed.signalAll()
            }
            remove(id)
        }
    }

    companion object {
        /** `R`: a binary frame of the relay. */
        private const val MARK: Byte = 0x52
        private const val OPEN: Byte = 0x4F
        private const val ACCEPT: Byte = 0x41
        private const val DATA: Byte = 0x44
        private const val WINDOW_MORE: Byte = 0x57
        private const val CLOSE: Byte = 0x43
        private const val HEADER = 6

        /** One frame holds Bluetooth for about a tenth of a second: values and touches pass in between. */
        const val CHUNK = 16 * 1024
        const val WINDOW = 256 * 1024
        const val MAX_STREAMS = 24

        fun isRelay(frame: ByteArray) = frame.isNotEmpty() && frame[0] == MARK

        private fun frame(
            kind: Byte,
            id: Int,
            data: ByteArray = ByteArray(0),
            at: Int = 0,
            length: Int = data.size,
        ): ByteArray =
            ByteBuffer
                .allocate(HEADER + length)
                .put(MARK)
                .put(kind)
                .putInt(id)
                .put(data, at, length)
                .array()
    }
}
