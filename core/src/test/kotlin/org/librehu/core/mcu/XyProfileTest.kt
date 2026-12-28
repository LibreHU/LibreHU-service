package org.librehu.core.mcu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * XY Auto framing (read in NewkeypadMonitor and the MCU firmware): `5A A5 LEN D0..Dn CHK`,
 * LEN = n + 2, CHK = (−sum D) & FF. The version request `23` is `5A A5 02 23 DD` in the maker's service.
 */
class XyProfileTest {
    private val xy = McuProfiles.protocolFor(McuProfiles.builtIn("xy-auto"))

    private fun hex(s: String) = McuProfiles.parseHex(s).map { it.toByte() }.toByteArray()

    @Test
    fun versionRequestMatchesTheMakersFrame() {
        assertArrayEquals(hex("5A A5 02 23 DD"), xy.encode(McuFrame.of(0x23)))
    }

    @Test
    fun stateFramesParseBothWays() {
        val bytes = xy.encode(McuFrame.of(0x12, 4)) + xy.encode(McuFrame.of(0x31, 0x01, 0x30, 0x15, 0x08))
        val got = mutableListOf<McuFrame>()
        val p = xy.newParser { got += it }
        p.feed(bytes)
        assertEquals(listOf(McuFrame.of(0x12, 4), McuFrame.of(0x31, 0x01, 0x30, 0x15, 0x08)), got)
        assertEquals(0, p.errors)
        // 5A A5 03 12 04 EA: −(0x12 + 0x04) & FF = EA
        assertArrayEquals(hex("5A A5 03 12 04 EA"), xy.encode(McuFrame.of(0x12, 4)))
    }

    @Test
    fun stateMessageGivesTheSignals() {
        assertEquals(McuEvent.Headlight(false), xy.decode(McuFrame.of(0x12, 1)))
        assertEquals(McuEvent.Headlight(true), xy.decode(McuFrame.of(0x12, 2)))
        assertEquals(McuEvent.Acc(false), xy.decode(McuFrame.of(0x12, 3)))
        assertEquals(McuEvent.Acc(true), xy.decode(McuFrame.of(0x12, 4)))
        assertEquals(McuEvent.Handbrake(false), xy.decode(McuFrame.of(0x12, 5)))
        assertEquals(McuEvent.Handbrake(true), xy.decode(McuFrame.of(0x12, 6)))
        assertEquals(McuEvent.Reverse(false), xy.decode(McuFrame.of(0x12, 7)))
        assertEquals(McuEvent.Reverse(true), xy.decode(McuFrame.of(0x12, 8)))
    }

    @Test
    fun listenOnlyProfileSendsNothing() {
        assertTrue(McuProfiles.builtIn("xy-auto").outputs.isEmpty())
        assertTrue(McuProfiles.builtIn("xy-auto").commands.isEmpty())
        assertNull(xy.pcReady())
    }

    @Test
    fun scanTellsTheRightSpeedFromNoise() {
        val good = (1..20).fold(ByteArray(0)) { acc, i -> acc + xy.encode(McuFrame.of(0x12, 1 + i % 8)) }
        val noise = Random(7).nextBytes(good.size)
        val right = McuScan.score(xy, good)
        val wrong = McuScan.score(xy, noise)
        assertTrue(right.convincing)
        assertFalse(wrong.convincing)
        assertEquals(115200, McuScan.best(mapOf(38400 to wrong, 115200 to right)))
        assertNull(McuScan.best(mapOf(38400 to wrong)))
    }
}
