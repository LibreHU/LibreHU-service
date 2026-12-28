package org.librehu.core.mcu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeoverGuardTest {
    private class MemStore : TakeoverGuard.Store {
        override var disabled: List<String> = emptyList()
        override var failedStarts = 0
        override var lastBoot = ""
    }

    private val store = MemStore()
    private val guard = TakeoverGuard(store)

    @Test
    fun nothingWithoutTakeover() {
        assertEquals(TakeoverGuard.Decision.NONE, guard.onStart("b1"))
        assertEquals(TakeoverGuard.Decision.NONE, guard.onMcuSilent())
        assertFalse(guard.active)
    }

    @Test
    fun twoBootsWithoutAnswerGiveTheMcuBack() {
        guard.tookOver(listOf("com.qf.framework"), "b0")
        assertEquals(TakeoverGuard.Decision.PROCEED, guard.onStart("b0")) // the takeover's own boot: not counted
        assertEquals(0, guard.failedStarts)
        assertEquals(TakeoverGuard.Decision.PROCEED, guard.onStart("b1"))
        assertEquals(TakeoverGuard.Decision.PROCEED, guard.onStart("b1")) // a link restart in the same boot
        assertEquals(1, guard.failedStarts)
        assertEquals(TakeoverGuard.Decision.PROCEED, guard.onStart("b2"))
        assertEquals(2, guard.failedStarts)
        assertEquals(TakeoverGuard.Decision.ROLL_BACK, guard.onStart("b3"))
        assertEquals(listOf("com.qf.framework"), guard.rolledBack())
        assertFalse(guard.active)
        assertEquals(TakeoverGuard.Decision.NONE, guard.onStart("b4"))
    }

    @Test
    fun anAnswerResetsTheCount() {
        guard.tookOver(listOf("com.syu.ms"), "b0")
        guard.onStart("b1")
        guard.onStart("b2")
        guard.onHandshake()
        assertEquals(0, guard.failedStarts)
        assertEquals(TakeoverGuard.Decision.PROCEED, guard.onStart("b3"))
        assertEquals(TakeoverGuard.Decision.ROLL_BACK, guard.onMcuSilent())
    }

    @Test
    fun portProofNeedsTheMakersProcess() {
        val pkgs = listOf("com.qf.framework")
        assertNull(TakeoverGuard.portProof("/dev/ttyS0", pkgs, listOf("com.qf.framework")))
        assertNull(TakeoverGuard.portProof("/dev/ttyS0", pkgs, listOf("", "com.qf.framework:mcu")))
        assertNotNull(TakeoverGuard.portProof("/dev/ttyS0", pkgs, emptyList()))
        val other = TakeoverGuard.portProof("/dev/ttyS0", pkgs, listOf("com.other.app"))
        assertTrue(other!!.contains("com.other.app"))
        assertNotNull(TakeoverGuard.portProof("/dev/ttyS0", pkgs, listOf("com.qf.frameworkx")))
    }

    @Test
    fun vendorPackagesSurviveJsonAndAreChecked() {
        val qf = McuProfiles.fromJson(McuProfiles.toJson(McuProfiles.builtIn("qf-uis7862")))
        assertEquals(listOf("com.qf.framework"), qf.vendorPackages)
        assertEquals(listOf("com.syu.ms"), McuProfiles.builtIn("fyt-uis7862").vendorPackages)
        assertTrue(McuProfiles.builtIn("jancar-jac-v1").vendorPackages.isEmpty())
        val bad = McuProfiles.toJson(McuProfiles.builtIn("qf-uis7862")).replace("\"com.qf.framework\"", "\"com.qf.framework; reboot\"")
        try {
            McuProfiles.fromJson(bad)
            throw AssertionError("bad package accepted")
        } catch (_: ProfileException) {
        }
    }
}
