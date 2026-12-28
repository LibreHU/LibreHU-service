package org.librehu.core.mcu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FYT / Joying framing and power dialogue. Sources: cssbruno/cabin (public domain; `JoyingSerialConfig`,
 * `PowerSequence`, the framing test vectors) and FYT's `com.syu.ms` (decompiled: `z/k.b` builds
 * `88 55 LEN_HI LEN_LO payload XOR`, `z/i.j` answers the MCU's system messages).
 */
class FytProtocolTest {
    private var now = 0L
    private val fyt = FytProtocol(McuProfiles.builtIn("fyt-uis7862"), nowMs = { now })

    private fun hex(s: String) = McuProfiles.parseHex(s).map { it.toByte() }.toByteArray()

    private fun parse(bytes: ByteArray): Pair<List<McuFrame>, Int> {
        val got = mutableListOf<McuFrame>()
        val parser = fyt.newParser { got += it }
        parser.feed(bytes)
        return got to parser.errors
    }

    private fun sys(vararg v: Int) = McuFrame.of(0x01, 0x00, *v)

    @Test
    fun cabinVectorsParse() {
        val (frames, errors) = parse(hex("88 55 00 02 C1 04 C7") + hex("88 55 00 03 80 FF 00 7C"))
        assertEquals(listOf(McuFrame.of(0xC1, 0x04), McuFrame.of(0x80, 0xFF, 0x00)), frames)
        assertEquals(0, errors)
    }

    @Test
    fun cabinVectorsEncode() {
        assertArrayEquals(hex("88 55 00 02 C1 04 C7"), fyt.encode(McuFrame.of(0xC1, 0x04)))
        assertArrayEquals(hex("88 55 00 03 80 FF 00 7C"), fyt.encode(McuFrame.of(0x80, 0xFF, 0x00)))
    }

    @Test
    fun longFramesUseBothLengthBytes() {
        val data = ByteArray(300) { it.toByte() }
        val bytes = fyt.encode(McuFrame(0xE3, data))
        assertEquals(0x01, bytes[2].toInt() and 0xFF) // 301 = 0x012D: E3 + 300 bytes
        assertEquals(0x2D, bytes[3].toInt() and 0xFF)
        val (frames, errors) = parse(bytes)
        assertEquals(1, frames.size)
        assertArrayEquals(data, frames[0].data)
        assertEquals(0, errors)
    }

    @Test
    fun badChecksumIsRejectedAndTheNextFrameKept() {
        val (frames, errors) = parse(hex("88 55 00 02 C1 04 C8") + hex("88 55 00 02 C1 04 C7"))
        assertEquals(listOf(McuFrame.of(0xC1, 0x04)), frames)
        assertEquals(1, errors)
    }

    @Test
    fun startUpAsComSyuMs() {
        assertArrayEquals(hex("88 55 00 03 01 AA 55 FD"), fyt.encode(fyt.pcReady()))
        assertArrayEquals(hex("88 55 00 03 01 AA 55 FD"), fyt.encode(fyt.resumeReady()))
        assertArrayEquals(hex("88 55 00 03 01 AA 56 FE"), fyt.encode(fyt.handshakeDone()))
        assertTrue(fyt.endsHandshake(sys(0x00, 0x01)))
    }

    @Test
    fun standbyDialogueAsComSyuMs() {
        val (frames, _) = parse(hex("88 55 00 04 01 00 89 53 DF"))
        assertEquals(listOf(sys(0x89, 0x53)), frames)
        // 89 53 four times: "not ready"; from the fifth: 01 AA 5F.
        repeat(4) { assertEquals(McuFrame.of(0x01, 0xAA, 0x55), fyt.reply(sys(0x89, 0x53))) }
        assertArrayEquals(hex("88 55 00 03 01 AA 5F F7"), fyt.encode(fyt.reply(sys(0x89, 0x53))!!))
        assertArrayEquals(hex("88 55 00 03 01 AA 61 C9"), fyt.encode(fyt.reply(sys(0x89, 0x54))!!))
        // The counter starts again after 89 54.
        assertEquals(McuFrame.of(0x01, 0xAA, 0x55), fyt.reply(sys(0x89, 0x53)))
        assertArrayEquals(hex("88 55 00 03 01 AA 62 CA"), fyt.encode(fyt.reply(sys(0x89, 0x55))!!))
        assertNull(fyt.sleepTimer(420))
    }

    @Test
    fun state21IsAnsweredOncePerTwoSeconds() {
        assertArrayEquals(hex("88 55 00 03 01 AA 60 C8"), fyt.encode(fyt.reply(sys(0x00, 0x21))!!))
        now += 1500
        assertNull(fyt.reply(sys(0x00, 0x21)))
        now += 600
        assertEquals(McuFrame.of(0x01, 0xAA, 0x60), fyt.reply(sys(0x00, 0x21)))
        assertNull(fyt.reply(sys(0x00, 0x31)))
        assertNull(fyt.reply(McuFrame.of(0xE3, 0x5A)))
    }

    @Test
    fun signalsAsFinalMainCodes() {
        assertEquals(McuEvent.Acc(true), fyt.decode(sys(0x00, 0x31)))
        assertEquals(McuEvent.Acc(false), fyt.decode(sys(0x00, 0x32)))
        assertEquals(McuEvent.Acc(false), fyt.decode(sys(0x00, 0x22)))
        assertEquals(McuEvent.Headlight(true), fyt.decode(sys(0x00, 0x13)))
        assertEquals(McuEvent.Headlight(false), fyt.decode(sys(0x00, 0x12)))
        assertEquals(McuEvent.Handbrake(true), fyt.decode(sys(0x06, 0x01)))
        assertTrue(fyt.decode(McuFrame.of(0xE3, 0x5A, 0xA5)) is McuEvent.Can)
        assertTrue(fyt.decode(sys(0x00, 0x01)) is McuEvent.Other)
        assertArrayEquals(hex("88 55 00 03 E3 5A A5 1F"), fyt.encode(fyt.canData(hex("5A A5"))!!))
    }

    @Test
    fun portAndSpeedByPlatform() {
        assertEquals(SerialConfig("/dev/ttyS2", 115200), fyt.serialFor { if (it == "ro.fyt.mcu_type") "1" else null })
        assertEquals(SerialConfig("/dev/ttyS2", 38400), fyt.serialFor { null })
        assertEquals(SerialConfig("/dev/ttyS2", 38400), fyt.serialFor { if (it == "ro.fyt.mcu_type") "0" else null })
        val qf = McuProfiles.protocolFor(McuProfiles.builtIn("qf-uis7862"))
        assertEquals("/dev/ttyHS3", qf.serialFor { if (it == "ro.qf.platform") "6125" else null }.port)
        assertEquals("/dev/ttySPRD0", qf.serialFor { if (it == "ro.qf.platform") "786212yk" else null }.port)
        assertEquals("/dev/ttyS0", qf.serialFor { null }.port)
        assertEquals("/dev/ttyS1", McuProfiles.protocolFor(McuProfiles.builtIn("jancar-jac-v1")).serialFor { "6125" }.port)
    }

    @Test
    fun twoByteLengthSurvivesJson() {
        val p = McuProfiles.fromJson(McuProfiles.toJson(McuProfiles.builtIn("fyt-uis7862")))
        assertEquals(McuProfiles.builtIn("fyt-uis7862").frame, p.frame)
        assertTrue(McuProfiles.protocolFor(p) is FytProtocol)
    }

    @Test(expected = ProfileException::class)
    fun commandCannotSitInTheLengthField() {
        val json = McuProfiles.toJson(McuProfiles.builtIn("fyt-uis7862")).replace("\"cmdOffset\": 4", "\"cmdOffset\": 3")
        McuProfiles.fromJson(json)
    }
}
