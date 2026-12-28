package org.librehu.core.touch

import org.junit.Assert.assertEquals
import org.junit.Test
import org.librehu.core.platform.PlatformProfiles

/** touch_key.xml of a UJC201. */
internal val UJC201_TOUCH_KEYS =
    """
    <key>
    <item xPos="586" yPos="-46" KeyType="mute_or_powup" KeyType_Long="power" Radius="40" Repetitive="0" ActiveTime="500" />
    <item xPos="226" yPos="-51" KeyType="del_volume" KeyType_Long="prev" Radius="40" Repetitive="0" ActiveTime="500" />
    <item xPos="511" yPos="-53" KeyType="home" KeyType_Long="all_app" Radius="40" Repetitive="0" ActiveTime="500" />
    <item xPos="406" yPos="-48" KeyType="back" KeyType_Long="play_pause" Radius="40" Repetitive="0" ActiveTime="500" />
    <item xPos="326" yPos="-55" KeyType="add_volume" KeyType_Long="next" Radius="40" Repetitive="0" ActiveTime="500" />
    <item xPos="132" yPos="-52" KeyType="bl_add" KeyType_Long="none" Radius="40" Repetitive="0" ActiveTime="500" />
    <item xPos="55" yPos="-35" KeyType="bl_del" KeyType_Long="none" Radius="40" Repetitive="0" ActiveTime="500" />
    </key>
    """.trimIndent()

class JancarTouchKeysTest {
    /** The profile gives the same buttons as the maker's file, for a unit whose file cannot be read. */
    @Test
    fun theProfileHasTheButtonsOfTheFile() {
        fun buttons(z: List<TouchZone>) = z.map { it.copy(id = 0, name = "") }
        val profile = PlatformProfiles.BUILT_IN.first { it.id == "jancar-ujc201" }
        assertEquals(buttons(JancarTouchKeys.parse(UJC201_TOUCH_KEYS)), buttons(profile.hardware.touchPanel!!.keys))
    }

    @Test
    fun factoryFileOfTheUjc201() {
        val zones = JancarTouchKeys.parse(UJC201_TOUCH_KEYS)
        assertEquals(7, zones.size)
        val mute = zones[0]
        assertEquals(586, mute.x)
        assertEquals(-46, mute.y)
        assertEquals(TouchAction.MUTE, mute.click.action)
        assertEquals(TouchAction.POWER_MENU, mute.longPress.action)
        assertEquals(500, mute.longMs)
        assertEquals(TouchAction.ALL_APPS, zones[2].longPress.action)
        assertEquals(TouchAction.BRIGHTNESS_UP, zones[5].click.action)
        assertEquals(TouchAction.BRIGHTNESS_DOWN, zones[6].click.action)
        assertEquals(zones, TouchZoneEngine.fromJson(TouchZoneEngine.toJson(zones)))
    }

    @Test
    fun onlyThePowerKeyWakesTheUnit() {
        // Screen off: TouchKeys acts only on a zone holding a power action; the factory "mute / power" key does
        // (its long press is the power menu), the volume, home, back and brightness keys do not.
        val zones = JancarTouchKeys.parse(UJC201_TOUCH_KEYS)
        assertEquals(listOf(true, false, false, false, false, false, false), zones.map { it.isPowerKey })
        val held = zones[1].copy(longPress = ZoneAction(TouchAction.POWER_KEY_LONG))
        assertEquals(true, held.isPowerKey)
        assertEquals(listOf(held), TouchZoneEngine.fromJson(TouchZoneEngine.toJson(listOf(held))))
    }

    @Test
    fun overlappingZonesGoToTheNearest() {
        // bl_del (55,-35) and bl_add (132,-52) overlap with radius 40: a touch near bl_add must not fire bl_del.
        val zones = JancarTouchKeys.parse(UJC201_TOUCH_KEYS)
        val fired = mutableListOf<TouchAction>()
        val e = TouchZoneEngine(zones) { _, a -> fired += a.action }
        e.onSample(TouchSample(true, 100, -45, 0))
        e.onSample(TouchSample(false, 100, -45, 50))
        assertEquals(listOf(TouchAction.BRIGHTNESS_UP), fired)
    }

    @Test
    fun longPressUsesTheZoneTime() {
        val zones = JancarTouchKeys.parse(UJC201_TOUCH_KEYS)
        val fired = mutableListOf<TouchAction>()
        val e = TouchZoneEngine(zones) { _, a -> fired += a.action }
        e.onSample(TouchSample(true, 586, -46, 0))
        e.onTick(450)
        e.onTick(520)
        e.onSample(TouchSample(false, 586, -46, 600))
        assertEquals(listOf(TouchAction.POWER_MENU), fired)
    }
}
