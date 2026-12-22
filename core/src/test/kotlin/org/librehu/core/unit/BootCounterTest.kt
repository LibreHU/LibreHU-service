package org.librehu.core.unit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.platform.Capability
import org.librehu.core.platform.PlatformMatch
import org.librehu.core.platform.PlatformProfile
import org.librehu.core.platform.PlatformProfiles
import org.librehu.core.platform.Support

class BootCounterTest {
    private fun profile(id: String): PlatformProfile = PlatformProfiles.BUILT_IN.first { it.id == id }

    private val ujc = profile("jancar-ujc201")
    private val jcac = profile("jancar-jcac10003")

    @Test
    fun onlyTheTwoJancarUnitsHaveIt() {
        val with = (PlatformProfiles.BUILT_IN + PlatformProfiles.GENERIC).filter { it.support(Capability.BOOT_COUNTER) != Support.ABSENT }
        assertEquals(setOf("jancar-ujc201", "jancar-jcac10003"), with.map { it.id }.toSet())
    }

    @Test
    fun everyOtherHeadUnitIsNotSupportedEvenChosenByHand() {
        for (p in PlatformProfiles.BUILT_IN + PlatformProfiles.GENERIC) {
            if (p.id == ujc.id || p.id == jcac.id) continue
            assertNull(p.id, BootCounter.unit(p))
            assertFalse(p.id, BootCounter.allowed(PlatformMatch.Manual(p), setupDone = true))
            assertFalse(p.id, BootCounter.allowed(PlatformMatch.Detected(p), setupDone = true))
        }
        assertFalse(BootCounter.allowed(PlatformMatch.Fallback("nothing recognised"), setupDone = true))
    }

    /** Same SoC, another maker: the MetaZone index may hold something else there. */
    @Test
    fun anotherMakersUnitWithTheSameSocIsNotSupported() {
        for (id in listOf("xy-ac8257", "xy-ac8227l")) assertNull(id, BootCounter.unit(profile(id)))
    }

    @Test
    fun aDetectionAloneWaitsForTheSetup() {
        for (p in listOf(ujc, jcac)) {
            assertFalse(BootCounter.allowed(PlatformMatch.Detected(p), setupDone = false))
            assertTrue(BootCounter.allowed(PlatformMatch.Detected(p), setupDone = true))
            // Chosen by the user, or declared by the ROM built for this unit: no guess to confirm.
            assertTrue(BootCounter.allowed(PlatformMatch.Manual(p), setupDone = false))
            assertTrue(BootCounter.allowed(PlatformMatch.Declared(p, "ro.librehu.platform"), setupDone = false))
        }
    }

    @Test
    fun eachSocHasItsOwnAccess() {
        assertEquals(BootCounter.JancarUnit.UJC201, BootCounter.unit(ujc))
        assertEquals(BootCounter.JancarUnit.JCAC10003, BootCounter.unit(jcac))
        assertEquals(setOf("framework", "ioctl"), BootCounter.JancarUnit.entries.map { it.access }.toSet())
    }

    /** An imported profile naming the capability on a SoC without a known access: nothing is tried. */
    @Test
    fun theCapabilityOnAnotherSocIsNotEnough() {
        assertNull(BootCounter.unit(ujc.copy(id = "mine", soc = "unisoc-uis7862")))
        assertNull(BootCounter.unit(ujc.copy(id = "mine", vendor = "xyauto")))
    }

    @Test
    fun onlyACountFromOneToFiveIsSetBackToZero() {
        assertFalse(BootCounter.needsReset(0))
        for (v in 1..5) assertTrue("$v", BootCounter.needsReset(v))
        for (v in listOf(-1, 6, 255, 0x7FFFFFFF, Int.MIN_VALUE)) assertFalse("$v", BootCounter.needsReset(v))
    }

    @Test
    fun readsTheHelpersLines() {
        assertEquals(BootCounter.Reading.Value(before = 3, now = 3), BootCounter.parse(mapOf("before" to "3")))
        assertEquals(BootCounter.Reading.Value(before = 3, now = 0), BootCounter.parse(mapOf("before" to "3", "after" to "0")))
        assertEquals(BootCounter.Reading.Value(before = 0, now = 0), BootCounter.parse(mapOf("before" to "0")))
    }

    @Test
    fun aValueTheBootLoaderNeverWritesIsReported() {
        assertEquals(BootCounter.Reading.Unexpected(97), BootCounter.parse(mapOf("before" to "97")))
        assertEquals(BootCounter.Reading.Unexpected(-1), BootCounter.parse(mapOf("before" to "-1")))
    }

    @Test
    fun anErrorIsNeverShownAsAValue() {
        assertEquals(BootCounter.Reading.NoRoot, BootCounter.parse(null))
        assertEquals(BootCounter.Reading.Failed("read: errno 1"), BootCounter.parse(mapOf("error" to "read: errno 1")))
        // The write failed after a good read: the error wins, the value read before is not taken for the result.
        assertEquals(BootCounter.Reading.Failed("write: 5"), BootCounter.parse(mapOf("before" to "4", "error" to "write: 5")))
        assertTrue(BootCounter.parse(emptyMap()) is BootCounter.Reading.Failed)
        assertTrue(BootCounter.parse(mapOf("before" to "abc")) is BootCounter.Reading.Failed)
        assertTrue(BootCounter.parse(mapOf("before" to "2", "after" to "x")) is BootCounter.Reading.Failed)
    }

    @Test
    fun aResetThatDidNotHoldIsAFailure() {
        assertTrue(BootCounter.parse(mapOf("before" to "2", "after" to "2")) is BootCounter.Reading.Failed)
    }
}
