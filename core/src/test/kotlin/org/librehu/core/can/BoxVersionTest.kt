package org.librehu.core.can

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxVersionTest {
    private fun frame(
        data: ByteArray,
        cmd: Int = BoxVersion.CMD,
        ok: Boolean = true,
    ) = CanboxFrame(cmd, data, ok)

    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)

    @Test
    fun versionFromTheBoxMessageOfBothHiworldFramings() {
        val version = "H1N4JPF20A-220524"
        // `AA 55 11 F0 <17 chars> CS` and `5A A5 11 F0 <17 chars> CS`, through the parsers.
        val aa55 = mutableListOf<CanboxFrame>()
        HiworldParser(0xAA, 0x55) { aa55 += it }.feed(HiworldParser.encode(0xF0, ascii(version), 0xAA, 0x55))
        assertEquals(17, aa55.single().data.size)
        assertEquals(version, BoxVersion.of(CanBoxFamilies.HIWORLD_AA55, aa55.single()))

        val a5 = mutableListOf<CanboxFrame>()
        HiworldParser { a5 += it }.feed(HiworldParser.encode(0xF0, ascii(version)))
        assertEquals(version, BoxVersion.of(CanBoxFamilies.HIWORLD, a5.single()))
    }

    @Test
    fun raiseBoxesDoNotReportAVersionInF0() {
        val f = frame(ascii("H1N4JPF20A-220524"))
        assertNull(BoxVersion.of(CanBoxFamilies.RAISE, f))
        assertNull(BoxVersion.of(CanBoxFamilies.RAISE_FD, f))
        assertNull(BoxVersion.of(CanBoxFamilies.RAISE_FD2, f))
        assertTrue(BoxVersion.isHiworld(CanBoxFamilies.HIWORLD))
        assertTrue(BoxVersion.isHiworld(CanBoxFamilies.HIWORLD_AA55))
        assertFalse(BoxVersion.isHiworld(CanBoxFamilies.RAISE))
    }

    @Test
    fun otherMessagesAndBadChecksumsAreIgnored() {
        val data = ascii("H1N4JPF20A-220524")
        assertNull(BoxVersion.of(CanBoxFamilies.HIWORLD, frame(data, cmd = 0x12)))
        assertNull(BoxVersion.of(CanBoxFamilies.HIWORLD, frame(data, ok = false)))
    }

    @Test
    fun parseTrimsPaddingAndRefusesWhatIsNotText() {
        assertEquals("H1N5", BoxVersion.parse(ascii("H1N5")))
        assertEquals("H1N5", BoxVersion.parse(ascii("H1N5") + byteArrayOf(0, 0, 0)))
        assertEquals("H1N5", BoxVersion.parse(ascii("  H1N5 ")))
        assertNull(BoxVersion.parse(ByteArray(0)))
        assertNull(BoxVersion.parse(byteArrayOf(0, 0x41)))
        assertNull(BoxVersion.parse(ascii("--- ")))
        assertNull(BoxVersion.parse(byteArrayOf(0x48, 0x31, 0x07, 0x4E)))
        assertNull(BoxVersion.parse(byteArrayOf(0x48, 0xC3.toByte(), 0x4E)))
        assertNull(BoxVersion.parse(ByteArray(33) { 0x41 }))
        assertEquals(32, BoxVersion.parse(ByteArray(32) { 0x41 })!!.length)
    }
}
