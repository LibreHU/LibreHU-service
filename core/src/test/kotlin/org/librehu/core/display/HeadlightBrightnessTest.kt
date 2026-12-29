package org.librehu.core.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadlightBrightnessTest {
    private var now = 0L
    private var screen = 255
    private var lights: Boolean? = null
    private val b = HeadlightBrightness { now }

    /** The headlights go [on]: what the service does with the answer. */
    private fun lights(on: Boolean) {
        val was = lights
        lights = on
        b.onLights(was, on, screen)?.let {
            b.written(it)
            screen = it
            // Android tells the service about its own write too.
            assertFalse(b.onChanged(lights, it))
        }
    }

    private fun userSets(level: Int) {
        now += 60_000
        screen = level
        b.onChanged(lights, level)
    }

    @Test
    fun eachStateOfTheHeadlightsKeepsItsOwnLevel() {
        lights(false)
        userSets(255)
        lights(true)
        // Never set with the lights on: no jump.
        assertEquals(255, screen)
        userSets(128)
        lights(false)
        assertEquals(255, screen)
        lights(true)
        assertEquals(128, screen)
    }

    @Test
    fun theLevelInPlaceBecomesTheOneOfTheStateLeft() {
        // The user never touched the brightness with the lights off: it is still what they expect back.
        screen = 200
        lights(false)
        assertNull(b.levels.day)
        lights(true)
        assertEquals(200, b.levels.day)
        userSets(60)
        lights(false)
        assertEquals(200, screen)
    }

    @Test
    fun theSavedLevelComesBackAtAStart() {
        b.levels = HeadlightLevels(day = 255, night = 90)
        lights(true)
        assertEquals(90, screen)
    }

    @Test
    fun aStartWithoutASavedLevelLeavesTheScreenAlone() {
        lights(true)
        assertEquals(255, screen)
        assertEquals(HeadlightLevels(), b.levels)
    }

    @Test
    fun nothingIsSavedWhileTheHeadlightsAreUnknown() {
        assertFalse(b.onChanged(null, 100))
        assertEquals(HeadlightLevels(), b.levels)
    }

    @Test
    fun aLateWriteOfTheServiceIsNotTakenForTheUser() {
        // Without the "modify settings" right the writes go through root, about a second later: the lights may have
        // changed again by the time Android tells the service.
        b.levels = HeadlightLevels(day = 255, night = 90)
        b.written(90)
        b.written(255)
        now += 1_000
        assertFalse(b.onChanged(false, 90))
        assertEquals(HeadlightLevels(day = 255, night = 90), b.levels)
        // The same level chosen by the user later is theirs.
        now += 60_000
        assertTrue(b.onChanged(false, 90))
        assertEquals(90, b.levels.day)
    }

    @Test
    fun theUserMayComeBackAtOnceToTheLevelOfTheService() {
        b.levels = HeadlightLevels(day = 255, night = 90)
        lights(false)
        lights(true)
        assertTrue(b.onChanged(true, 120))
        assertTrue(b.onChanged(true, 90))
        assertEquals(90, b.levels.night)
    }

    @Test
    fun theSameLevelIsNotWrittenAgain() {
        b.levels = HeadlightLevels(day = 255, night = 255)
        assertNull(b.onLights(false, true, 255))
    }
}
