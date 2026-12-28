package org.librehu.core.unit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.platform.BootCounterSpec
import org.librehu.core.platform.Capability
import org.librehu.core.platform.HardwareSpec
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
            assertNull(p.id, BootCounter.of(p))
            assertFalse(p.id, BootCounter.allowed(PlatformMatch.Manual(p), setupDone = true))
            assertFalse(p.id, BootCounter.allowed(PlatformMatch.Detected(p), setupDone = true))
        }
        assertFalse(BootCounter.allowed(PlatformMatch.Fallback("nothing recognised"), setupDone = true))
    }

    /** Same SoC, another maker: the MetaZone index may hold something else there. */
    @Test
    fun anotherMakersUnitWithTheSameSocIsNotSupported() {
        for (id in listOf("xy-ac8257", "xy-ac8227l")) assertNull(id, BootCounter.of(profile(id)))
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

    /** The values the boot loaders of these two units use: a wrong one would write to another setting. */
    @Test
    fun theTwoUnitsKeepTheirValues() {
        assertEquals(BootCounterSpec(BootCounterSpec.Access.FRAMEWORK, 65954, 5, BootCounterSpec.Overflow.UPDATE), BootCounter.of(ujc))
        assertEquals(BootCounterSpec(BootCounterSpec.Access.IOCTL, 65954, 5, BootCounterSpec.Overflow.RECOVERY), BootCounter.of(jcac))
        assertEquals("bootcount framework 65954 5", BootCounter.arguments(BootCounter.of(ujc)!!, reset = false))
        assertEquals("bootcount ioctl 65954 5 reset", BootCounter.arguments(BootCounter.of(jcac)!!, reset = true))
    }

    /** A profile naming the capability without saying where the counter is: nothing is tried. */
    @Test
    fun theCapabilityWithoutItsDataIsNotEnough() {
        assertNull(BootCounter.of(ujc.copy(id = "mine", hardware = HardwareSpec())))
        assertNull(BootCounter.of(ujc.copy(id = "mine", capabilities = ujc.capabilities - Capability.BOOT_COUNTER)))
    }

    /** Imported values are followed, but the reset at each start waits for the user to turn it on. */
    @Test
    fun onlyACheckedCounterIsResetByDefault() {
        assertTrue(BootCounter.checked(ujc) && BootCounter.checked(jcac))
        assertTrue(BootCounter.checked(ujc.copy(id = "mine")))
        val other = ujc.hardware.bootCounter!!.copy(address = ujc.hardware.bootCounter!!.address + 1)
        assertFalse(BootCounter.checked(ujc.copy(id = "mine", hardware = ujc.hardware.copy(bootCounter = other))))
        assertFalse(BootCounter.checked(ujc.copy(id = "mine", vendor = "xyauto")))
        assertFalse(BootCounter.checked(profile("xy-ac8257")))
    }

    @Test
    fun onlyACountFromOneToFiveIsSetBackToZero() {
        assertFalse(BootCounter.needsReset(0, max = 5))
        for (v in 1..5) assertTrue("$v", BootCounter.needsReset(v, max = 5))
        for (v in listOf(-1, 6, 255, 0x7FFFFFFF, Int.MIN_VALUE)) assertFalse("$v", BootCounter.needsReset(v, max = 5))
    }

    @Test
    fun readsTheHelpersLines() {
        assertEquals(BootCounter.Reading.Value(before = 3, now = 3), BootCounter.parse(mapOf("before" to "3"), max = 5))
        assertEquals(BootCounter.Reading.Value(before = 3, now = 0), BootCounter.parse(mapOf("before" to "3", "after" to "0"), max = 5))
        assertEquals(BootCounter.Reading.Value(before = 0, now = 0), BootCounter.parse(mapOf("before" to "0"), max = 5))
    }

    @Test
    fun aValueTheBootLoaderNeverWritesIsReported() {
        assertEquals(BootCounter.Reading.Unexpected(97), BootCounter.parse(mapOf("before" to "97"), max = 5))
        assertEquals(BootCounter.Reading.Unexpected(-1), BootCounter.parse(mapOf("before" to "-1"), max = 5))
    }

    @Test
    fun anErrorIsNeverShownAsAValue() {
        assertEquals(BootCounter.Reading.NoRoot, BootCounter.parse(null, max = 5))
        assertEquals(BootCounter.Reading.Failed("read: errno 1"), BootCounter.parse(mapOf("error" to "read: errno 1"), max = 5))
        // The write failed after a good read: the error wins, the value read before is not taken for the result.
        assertEquals(BootCounter.Reading.Failed("write: 5"), BootCounter.parse(mapOf("before" to "4", "error" to "write: 5"), max = 5))
        assertTrue(BootCounter.parse(emptyMap(), max = 5) is BootCounter.Reading.Failed)
        assertTrue(BootCounter.parse(mapOf("before" to "abc"), max = 5) is BootCounter.Reading.Failed)
        assertTrue(BootCounter.parse(mapOf("before" to "2", "after" to "x"), max = 5) is BootCounter.Reading.Failed)
    }

    @Test
    fun aResetThatDidNotHoldIsAFailure() {
        assertTrue(BootCounter.parse(mapOf("before" to "2", "after" to "2"), max = 5) is BootCounter.Reading.Failed)
    }
}
