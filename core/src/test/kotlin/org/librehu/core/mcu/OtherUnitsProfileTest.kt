package org.librehu.core.mcu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Built-in profiles of head units other than Jancar, against the frames their sources give:
 * - QF UIS7862: mason-coks/qf-headunit-notes, docs/06-mcu-protocol.md (two frames checked on a Roco K706);
 * - Junsun TS: ebjerk01/android-headunit-re, models/ff5000-ac8227l/can-protocol.md (framing of libts50xhw.so).
 * Also the frame options they need (header per direction, fixed bytes, end bytes), through JSON.
 */
class OtherUnitsProfileTest {
    private val qf = McuProfiles.protocolFor(McuProfiles.QF_UIS7862) as ProfileProtocol
    private val ts = McuProfiles.protocolFor(McuProfiles.TS_JUNSUN) as ProfileProtocol

    private fun hex(s: String) = McuProfiles.parseHex(s).map { it.toByte() }.toByteArray()

    private fun parse(
        p: ProfileProtocol,
        bytes: ByteArray,
    ): Pair<List<McuFrame>, Int> {
        val got = mutableListOf<McuFrame>()
        val parser = p.newParser { got += it }
        parser.feed(bytes)
        return got to parser.errors
    }

    @Test
    fun qfReadsTheBatteryFrameOfTheK706() {
        // MCU2ARM_BATTERY_VOLTAGE (41), raw 0x78: checksum 01 ^ 29 ^ 78 = 50, end byte FF.
        val (frames, errors) = parse(qf, hex("FF FE FD 03 01 29 78 50 FF"))
        assertEquals(listOf(McuFrame.of(0x29, 0x78)), frames)
        assertEquals(0, errors)
    }

    @Test
    fun qfWritesTheHiworldRequestOfTheK706() {
        // ARM2MCU_CANBUS (64) carrying the Hiworld request 5A A5 03 60 05 01 32 9A, as captured.
        val frame = McuFrame(0x40, hex("5A A5 03 60 05 01 32 9A"))
        assertArrayEquals(hex("FF FD FE 0A 01 40 5A A5 03 60 05 01 32 9A 71 FF"), qf.encode(frame))
        assertArrayEquals(qf.encode(frame), qf.encode(qf.canData(hex("5A A5 03 60 05 01 32 9A"))!!))
    }

    @Test
    fun qfRejectsABadEndByteOrChecksumAndResyncs() {
        val stream = hex("00 FF") + hex("FF FE FD 03 01 29 78 50 00") + hex("FF FE FD 03 01 29 78 51 FF") + hex("FF FE FD 03 01 29 78 50 FF")
        val (frames, errors) = parse(qf, stream)
        assertEquals(listOf(McuFrame.of(0x29, 0x78)), frames)
        assertEquals(2, errors)
    }

    @Test
    fun qfDecodesItsSignalsAndForwardsTheCanBox() {
        assertEquals(McuEvent.Acc(true), qf.decode(McuFrame.of(0x24, 0x01)))
        assertEquals(McuEvent.Acc(false), qf.decode(McuFrame.of(0x24, 0x00)))
        assertTrue(qf.decode(McuFrame.of(0x41, 0x5A, 0xA5, 0x01)) is McuEvent.Can)
        assertNull(qf.pcReady())
    }

    @Test
    fun tsFramesAsLibts50xhw() {
        // 23 43 03 01 02 03, XOR of 43 03 01 02 03 = 40.
        val bytes = ts.encode(McuFrame.of(0x43, 0x01, 0x02, 0x03))
        assertArrayEquals(hex("23 43 03 01 02 03 40"), bytes)
        // Noise before the frame, then the frame with a wrong checksum, then the good one.
        val (frames, errors) = parse(ts, hex("00 11") + hex("23 43 03 01 02 03 41") + bytes)
        assertEquals(listOf(McuFrame.of(0x43, 0x01, 0x02, 0x03)), frames)
        assertEquals(1, errors)
    }

    @Test
    fun newFrameOptionsSurviveJson() {
        for (p in listOf(McuProfiles.QF_UIS7862, McuProfiles.TS_JUNSUN)) {
            val back = McuProfiles.fromJson(McuProfiles.toJson(p))
            assertEquals(p.frame, back.frame)
            assertArrayEquals(
                McuProfiles.protocolFor(p).encode(McuFrame.of(0x40, 1, 2)),
                McuProfiles.protocolFor(back).encode(McuFrame.of(0x40, 1, 2)),
            )
        }
    }

    @Test(expected = ProfileException::class)
    fun txHeaderMustMatchTheHeaderSize() {
        val json = McuProfiles.toJson(McuProfiles.QF_UIS7862).replace("\"txHeader\": \"FF FD FE\"", "\"txHeader\": \"FF FD\"")
        McuProfiles.fromJson(json)
    }

    @Test(expected = ProfileException::class)
    fun fixedBytesCannotOverwriteTheCommand() {
        val json = McuProfiles.toJson(McuProfiles.QF_UIS7862).replace("\"4\": \"01\"", "\"5\": \"01\"")
        McuProfiles.fromJson(json)
    }
}
