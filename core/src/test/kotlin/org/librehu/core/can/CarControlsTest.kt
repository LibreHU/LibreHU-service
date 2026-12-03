package org.librehu.core.can

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarControlsTest {
    private fun flag(
        role: String,
        on: Boolean,
    ) = CanValue(role, role, "test", flag = on, role = role)

    private fun number(
        role: String,
        n: Double,
    ) = CanValue(role, role, "test", number = n, role = role)

    @Test
    fun nothingIsOfferedWithoutCommands() {
        assertTrue(CarControls.available(emptySet()).isEmpty())
        assertTrue(CarControls.plan("hvac.ac", emptySet(), flag("hvac.ac", false), 1.0).isEmpty())
    }

    @Test
    fun aLevelNeedsBothArrowsOrTheValue() {
        assertEquals(emptyList<String>(), CarControls.available(setOf("hvac.fan.up")).map { it.id })
        assertEquals(listOf("hvac.fan"), CarControls.available(setOf("hvac.fan.up", "hvac.fan.down")).map { it.id })
        assertEquals(listOf("hvac.ac", "hvac.temp_left"), CarControls.available(setOf("hvac.ac.toggle", "hvac.temp_left")).map { it.id })
    }

    @Test
    fun directSwitchSendsTheValue() {
        assertEquals(listOf(CarCommand("hvac.ac", 1.0)), CarControls.plan("hvac.ac", setOf("hvac.ac"), null, 1.0))
        assertEquals(listOf(CarCommand("hvac.ac", 0.0)), CarControls.plan("hvac.ac", setOf("hvac.ac"), null, 0.0))
    }

    @Test
    fun toggleOnlyWhenTheStateIsKnownAndDiffers() {
        val cmds = setOf("hvac.recirculation.toggle")
        assertTrue(CarControls.plan("hvac.recirculation", cmds, null, 1.0).isEmpty())
        assertTrue(CarControls.plan("hvac.recirculation", cmds, flag("hvac.recirculation", true), 1.0).isEmpty())
        assertEquals(listOf(CarCommand("hvac.recirculation.toggle")), CarControls.plan("hvac.recirculation", cmds, flag("hvac.recirculation", false), 1.0))
    }

    @Test
    fun stepsFromTheCurrentValue() {
        val cmds = setOf("hvac.temp_left.up", "hvac.temp_left.down")
        assertEquals(List(3) { CarCommand("hvac.temp_left.up") }, CarControls.plan("hvac.temp_left", cmds, number("hvac.temp_left", 20.0), 21.5))
        assertEquals(List(2) { CarCommand("hvac.temp_left.down") }, CarControls.plan("hvac.temp_left", cmds, number("hvac.temp_left", 20.0), 19.0))
        assertTrue(CarControls.plan("hvac.temp_left", cmds, null, 21.0).isEmpty())
        assertTrue(CarControls.plan("hvac.temp_left", cmds, number("hvac.temp_left", 20.0), 20.0).isEmpty())
    }

    @Test
    fun directLevelOutOfRangeIsRefused() {
        assertTrue(CarControls.plan("hvac.temp_left", setOf("hvac.temp_left"), null, 45.0).isEmpty())
        assertEquals(listOf(CarCommand("hvac.fan", 3.0)), CarControls.plan("hvac.fan", setOf("hvac.fan"), null, 3.0))
    }

    @Test
    fun unknownControlDoesNothing() {
        assertTrue(CarControls.plan("engine.rpm", setOf("engine.rpm"), null, 1.0).isEmpty())
    }
}

class DoorWatchTest {
    private fun roles(
        vararg open: String,
        speed: Double = 0.0,
    ): Map<String, CanValue> =
        DoorWatch.DOORS.associateWith { CanValue(it, it, "t", flag = it in open, role = it) } +
            ("vehicle.speed" to CanValue("vehicle.speed", "speed", "t", number = speed, role = "vehicle.speed"))

    @Test
    fun noDoorDataNoEvent() {
        assertNull(DoorWatch().update(emptyMap()))
    }

    @Test
    fun anOpeningIsToldOnce() {
        val w = DoorWatch()
        assertNull(w.update(roles()))
        val e = w.update(roles("door.front_left"))!!
        assertEquals(listOf("door.front_left"), e.opened)
        assertNull(w.update(roles("door.front_left")))
        assertEquals(listOf("door.trunk"), w.update(roles("door.front_left", "door.trunk"))!!.opened)
    }

    @Test
    fun movingWithADoorOpenWarnsOnceUntilAllClosed() {
        val w = DoorWatch()
        w.update(roles("door.rear_right"))
        assertTrue(w.update(roles("door.rear_right", speed = 12.0))!!.movingWarning)
        assertNull(w.update(roles("door.rear_right", speed = 20.0)))
        w.update(roles(speed = 20.0))
        val again = w.update(roles("door.rear_right", speed = 20.0))!!
        assertTrue(again.movingWarning)
    }
}
