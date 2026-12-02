package org.librehu.service.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.librehu.core.platform.Capability
import org.librehu.core.platform.CapabilityStatus
import org.librehu.core.platform.Support

class PlatformStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val mcuIds = setOf("jancar-jac-v1", "fyt-uis7862", "xy-auto")

    private fun profile(
        id: String,
        mcu: String = "fyt-uis7862",
    ) = """{"format":"librehu-platform-profile","version":1,"id":"$id","name":"Test $id","soc":"unisoc-uis7862","vendor":"test","mcuProfile":"$mcu",
           "match":{"all":[{"prop":"ro.board.platform","equals":"ums512"}]},"capabilities":{"can.box":"AVAILABLE"}}"""

    @Test
    fun importedProfilesAreReadInNameOrder() {
        tmp.newFile("b-unit.json").writeText(profile("b-unit"))
        tmp.newFile("a-unit.json").writeText(profile("a-unit"))
        val logs = mutableListOf<String>()
        val list = PlatformStore.loadUserProfiles(tmp.root, mcuIds) { logs += it }
        assertEquals(logs.toString(), listOf("a-unit", "b-unit"), list.map { it.id })
        assertTrue(logs.isEmpty())
    }

    @Test
    fun brokenOrBuiltInProfilesAreSkippedAndLogged() {
        tmp.newFile("broken.json").writeText("{")
        tmp.newFile("builtin.json").writeText(profile("jancar-ujc201", "jancar-jac-v1"))
        tmp.newFile("unknown-mcu.json").writeText(profile("other", "no-such-mcu"))
        tmp.newFile("notes.txt").writeText("not a profile")
        val logs = mutableListOf<String>()
        val list = PlatformStore.loadUserProfiles(tmp.root, mcuIds) { logs += it }
        assertTrue(list.isEmpty())
        assertEquals(logs.toString(), 3, logs.size)
        assertTrue(logs.any { "builtin.json reuses a built-in id" in it })
    }

    @Test
    fun gatesStartOnlyWhatIsAvailableOrConfirmed() {
        val caps =
            mapOf(
                Capability.MCU_LINK to CapabilityStatus(Support.EXPERIMENTAL),
                Capability.CAN_BOX to CapabilityStatus(Support.AVAILABLE),
                Capability.BOOT_LOGO to CapabilityStatus(Support.NEEDS_ROOT),
            )
        assertFalse(Gates.canStart(Capability.MCU_LINK, caps, userConfirmed = false))
        assertTrue(Gates.canStart(Capability.MCU_LINK, caps, userConfirmed = true))
        assertTrue(Gates.canStart(Capability.CAN_BOX, caps, userConfirmed = false))
        assertFalse(Gates.canStart(Capability.BOOT_LOGO, caps, userConfirmed = true))
        assertFalse(Gates.canStart(Capability.CLOCK_SYNC, caps, userConfirmed = true))
    }
}
