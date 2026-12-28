package org.librehu.core.mcu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Junsun TS start-up and state, after iscle/MainUI's reimplementation of libts70xhw.so (jni/mcu.c). */
class TsProtocolTest {
    private val ts = McuProfiles.protocolFor(McuProfiles.builtIn("ts-junsun")) as TsProtocol

    private fun hex(s: String) = McuProfiles.parseHex(s).map { it.toByte() }.toByteArray()

    @Test
    fun portAsTheJunsunV1() {
        assertEquals(SerialConfig("/dev/ttyMT2", 38400), ts.serialFor { null })
        assertTrue(McuProfiles.builtIn("ts-junsun").vendorPackages.isEmpty()) // ignition bits unknown: MainUI not replaced
    }

    @Test
    fun handshakeAsMcuStateMachine() {
        val frames = ts.handshakeFrames(resume = false)
        assertEquals(listOf(0x53, 0x50, 0x4B), frames.map { it.cmd })
        assertEquals(listOf(9, 60, 46), frames.map { it.data.size })
        // mcu_init() defaults, muted, not running: 10 88 63 00 FF FF FF 4B 00.
        assertArrayEquals(hex("23 53 09 10 88 63 00 FF FF FF 4B 00 ") + byteArrayOf(xor(0x53, 0x09, 0x10, 0x88, 0x63, 0x00, 0xFF, 0xFF, 0xFF, 0x4B, 0x00)), ts.encode(frames[0]))
        assertNull(ts.beat())
        // Done once the MCU sent its state (bit 0 set), its version and its id, in any order.
        assertFalse(ts.endsHandshake(McuFrame.of(0x53, 0x00)))
        assertFalse(ts.endsHandshake(McuFrame.of(0x56, 0x01)))
        assertFalse(ts.endsHandshake(McuFrame.of(0x47, 0x01)))
        assertTrue(ts.endsHandshake(McuFrame.of(0x53, 0x01)))
        val running = ts.handshakeDone()
        assertEquals(0x0A or 0x10, running.u(0))
        assertEquals(running, ts.beat())
        assertEquals(700L, ts.beatMs)
    }

    @Test
    fun muteAndAmplifierTravelInTheState() {
        ts.handshakeFrames(false)
        ts.endsHandshake(McuFrame.of(0x53, 0x01))
        ts.endsHandshake(McuFrame.of(0x56, 0x01))
        ts.endsHandshake(McuFrame.of(0x47, 0x01))
        ts.handshakeDone()
        assertEquals(0x0A, ts.mute(false).u(0))
        assertEquals(0x08, ts.externalAmp(false).u(1))
        assertEquals(0x88, ts.externalAmp(true).u(1))
        assertEquals(0x1A, ts.mute(true).u(0))
    }

    @Test
    fun keysAndCanBox() {
        val key = ts.decode(McuFrame.of(0x4B, 0x01, 0x05, 0x00)) as McuEvent.Key
        assertEquals(0x01, key.channel)
        assertArrayEquals(intArrayOf(0x05, 0x00), key.values)
        assertTrue(ts.decode(McuFrame.of(0x43, 0x2E, 0x01)) is McuEvent.Can)
    }

    private fun xor(vararg v: Int): Byte = v.fold(0) { a, b -> a xor b }.toByte()
}
