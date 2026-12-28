package org.librehu.core.unit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.mcu.BoardSpec

class BoardProfileTest {
    private fun ac8257(id: String?) = AudioTables.byId("jancar-ac8257")!!.resolve(id) { _, _ -> throw AssertionError("bus asked for $id") }

    private fun ac8227l(
        id: String?,
        answers: () -> Boolean,
    ) = AudioTables.byId("jancar-ac8227l")!!.resolve(id) { chip, bus ->
        assertEquals(AudioChip.TM2313 to 3, chip to bus)
        answers()
    }

    @Test
    fun a0WithBd37534() {
        val p = ac8257("A0_AN")
        assertEquals(AudioChip.BD37534, p.chip)
        assertEquals("Platform_AutoChips_8257_37534", p.platform)
        assertEquals(11, p.androidInput)
        assertEquals(4, p.androidGainDb)
        assertEquals(-10, p.subBaseDb)
        assertEquals("Audio_A0_AN", p.iviConfigSection)
        assertNull(p.tuner)
        assertTrue(p.known)
    }

    @Test
    fun a1Boards() {
        val bd = ac8257("A1_AN")
        assertEquals(AudioChip.BD37534, bd.chip)
        assertEquals(5, bd.androidGainDb)
        assertEquals(13, bd.radioGainDb)
        assertEquals(-5, bd.subBaseDb)
        assertEquals("Audio_A1", bd.iviConfigSection)
        val ak = ac8257("A1_CW")
        assertEquals(AudioChip.AK7604, ak.chip)
        assertEquals(5, ak.i2cBus)
        assertEquals(16, ak.androidInput)
        assertEquals("W", ak.tuner)
        assertNull(ac8257("A1_BN").chip)
        assertFalse(ac8257("A1_BN").driven)
    }

    @Test
    fun otherBoards() {
        assertEquals(AudioChip.BU32107, ac8257("B0_BT").chip)
        assertEquals("T", ac8257("B0_BT").tuner)
        assertEquals(AudioChip.BU32107, ac8257("C0_BN").chip)
        assertEquals(AudioChip.BD37534, ac8257("C1_AN").chip)
        assertEquals("Platform_Ac8257D_37534", ac8257("D0_AT").platform)
        assertEquals("Platform_Ac8257D_32107", ac8257("D0_BN").platform)
        assertEquals(-18, ac8257("D0_BN").subBaseDb)
    }

    @Test
    fun unknownIsA0() {
        for (raw in listOf(null, "", "NULL", "A0")) {
            val p = ac8257(raw)
            assertEquals(AudioChip.BD37534, p.chip)
            assertEquals(4, p.androidGainDb)
            assertFalse(p.known)
        }
    }

    /** Every group of ids of the AC8227L table; the bus is asked only when the id does not name the chip. */
    @Test
    fun ac8227lBoardsByTheirId() {
        fun chip(id: String) = ac8227l(id) { throw AssertionError("bus asked for $id") }
        for (id in listOf("E0_DDCN", "E1_DDCN", "D1_CDAW", "AA_XXXX")) {
            val p = chip(id)
            assertEquals(id, AudioChip.BD37534, p.chip)
            assertEquals(id, 3, p.i2cBus)
            assertEquals(id, 11, p.androidInput)
            assertTrue(id, p.driven)
        }
        assertEquals(1, chip("E1_DDCN").auxInput)
        assertEquals(0, chip("D1_CDAW").auxInput)
        assertEquals(-5, chip("E0_DDCN").subBaseDb)
        for (id in listOf("D0_CDCN", "30_CDAW", "M1_CDAN", "M4_CDAN")) {
            val p = chip(id)
            assertEquals(id, AudioChip.TM2313, p.chip)
            assertEquals(id, listOf(3, 0, 2), listOf(p.i2cBus, p.androidInput, p.auxInput))
            assertTrue(id, p.driven)
        }
    }

    @Test
    fun ac8227lChipsKnownButNotDriven() {
        val bu = ac8227l("E0_EDCN") { true }
        assertEquals(AudioChip.BU32107, bu.chip)
        assertFalse(bu.driven)
        val ak = ac8227l("E0_FDAT") { true }
        assertEquals(AudioChip.AK7604, ak.chip)
        assertEquals(1, ak.i2cBus)
        assertFalse(ak.driven)
    }

    /** B1_CDAN, ids missing from Jancar's switch (M5, 32, G0), no id at all: the bus decides. */
    @Test
    fun ac8227lOtherBoardsAskTheBus() {
        for (id in listOf("B1_CDAN", "M5_CDAW", "32_CDCN", "G0_ADCU", "00_NULL", "NULL", "", null)) {
            val with = ac8227l(id) { true }
            assertEquals("$id", AudioChip.TM2313, with.chip)
            assertTrue("$id", with.driven)
            val without = ac8227l(id) { false }
            assertNull("$id", without.chip)
            assertFalse("$id", without.driven)
        }
        assertNull(ac8227l("00_NULL") { true }.boardId)
    }

    /** Head units of other makers: no chip to drive, so the volume keys go to Android. */
    @Test
    fun aHeadUnitWithoutSoundProcessorDrivesNone() {
        assertNull(BoardProfile.NONE.chip)
        assertFalse(BoardProfile.NONE.driven)
        // The default of an unread Jancar board stays the most common one.
        assertTrue(ac8257(null).driven)
    }

    /** What an MCU profile says of the wiring wins over the table. */
    @Test
    fun theMcuProfileMayMoveTheChip() {
        val table = BoardSpec(audioTable = "jancar-ac8257")
        val usual = AudioTables.resolve(table, "A0_AN") { _, _ -> false }
        assertEquals(6 to 0x40, usual.i2cBus to usual.address)
        val moved = AudioTables.resolve(table.copy(audioBus = 2, audioAddress = 0x41), "A0_AN") { _, _ -> false }
        assertEquals(usual.copy(i2cBus = 2, address = 0x41), moved)
    }

    /** A profile written before the tables: it names the chip, and nothing else. */
    @Test
    fun aChipWithoutATable() {
        val tm = AudioTables.resolve(BoardSpec(audioChip = "tm2313", audioAuxInput = 1), "A0_AN") { _, _ -> false }
        assertEquals(listOf(AudioChip.TM2313, 3, 0x44, 0, 1), listOf(tm.chip, tm.i2cBus, tm.address, tm.androidInput, tm.auxInput))
        val none = AudioTables.resolve(BoardSpec(), "A0_AN") { _, _ -> true }
        assertEquals(BoardProfile.NONE, none)
    }

    @Test
    fun everyTableIsReadAndEndsWithALineForAnyBoard() {
        assertTrue(AudioTables.ALL.size >= 2)
        for (t in AudioTables.ALL) assertNull(t.id, t.resolve(null) { _, _ -> false }.boardId)
    }
}
