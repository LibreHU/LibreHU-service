package org.librehu.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoudGuardTest {
    private var now = 0L
    private var on = true
    private val asked = mutableListOf<LoudGuard.Question>()
    private val guard = LoudGuard({ if (on) 30 else null }, { now }) { asked += it }

    /** One press on the volume key, half a second after the last thing done. */
    private fun key(
        from: Int,
        step: Int = 1,
    ): Int {
        now += 500
        return guard.allow(from, from + step, key = true)
    }

    @Test
    fun belowTheThresholdNothingIsAsked() {
        assertEquals(30, key(29))
        assertEquals(12, guard.allow(5, 12, key = false))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun theVolumeWaitsAtTheThresholdForTheAnswer() {
        assertEquals(30, key(30))
        assertEquals(listOf(LoudGuard.Question(30, 31)), asked)
        assertTrue(guard.asking)
        assertEquals(31, guard.accept())
        assertFalse(guard.asking)
        // Accepted: free until the next standby.
        assertEquals(32, key(31))
        assertEquals(40, guard.allow(20, 40, key = false))
        assertEquals(1, asked.size)
        guard.reset()
        assertEquals(30, guard.allow(20, 40, key = false))
        assertEquals(2, asked.size)
    }

    @Test
    fun aJumpOverTheThresholdStopsAtIt() {
        assertEquals(30, guard.allow(10, 38, key = false))
        assertEquals(38, guard.accept())
    }

    @Test
    fun pressingAgainIsAYes() {
        assertEquals(30, key(30))
        // Too soon: the presses of the same gesture (key held, wheel turned).
        assertEquals(30, key(30))
        now += LoudGuard.CONFIRM_AFTER_MS
        assertEquals(31, key(30))
        assertFalse(guard.asking)
    }

    @Test
    fun aFingerDraggingTheSliderIsNotAYes() {
        assertEquals(30, guard.allow(28, 31, key = false))
        now += 5_000
        assertEquals(30, guard.allow(30, 36, key = false))
        assertEquals(36, guard.accept())
        assertEquals(36, asked.last().wanted)
    }

    @Test
    fun loweringOrStayingClosesTheQuestion() {
        key(30)
        assertEquals(29, key(30, -1))
        assertFalse(guard.asking)
        key(30)
        guard.refuse()
        assertFalse(guard.asking)
        assertNull(guard.accept())
        // No answer is no yes: asked again.
        key(30)
        assertEquals(3, asked.size)
    }

    @Test
    fun aVolumeAlreadyAboveIsLeftAlone() {
        assertEquals(35, key(34))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun turnedOffItAsksNothing() {
        on = false
        assertEquals(40, guard.allow(10, 40, key = false))
        assertTrue(asked.isEmpty())
    }
}
