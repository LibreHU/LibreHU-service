package org.librehu.core.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.mcu.McuProfiles
import org.librehu.core.mcu.ProfileException

/** `hardware` of a platform profile: the values that used to be in the code. */
class HardwareSpecTest {
    private fun builtIn(id: String) = PlatformProfiles.BUILT_IN.first { it.id == id }

    /** A head unit nobody knows yet, described by its file alone. */
    private fun json(
        hardware: String,
        caps: String = "{}",
        soc: String = "acme-x1",
        vendor: String = "acme",
    ) = """{"format":"librehu-platform-profile","version":1,"id":"acme-one","name":"Acme One","soc":"$soc","vendor":"$vendor",
           "match":{"all":[{"prop":"ro.board.platform","equals":"x1"}]},"capabilities":$caps,"hardware":$hardware}"""

    private fun read(hardware: String) = PlatformProfiles.fromJson(json(hardware)).hardware

    private fun refused(hardware: String): String =
        assertThrows(hardware, ProfileException::class.java) { PlatformProfiles.fromJson(json(hardware)) }.message.orEmpty()

    @Test
    fun matrixFollowsTheKernelLayout() {
        for (id in listOf("jancar-jcac10003", "xy-ac8227l")) {
            val panel = requireNotNull(builtIn(id).hardware.touchPanel)
            val soc = "/sys/devices/soc/soc:touch@/gt9xx_props"
            val platform = "/sys/devices/platform/touch/gt9xx_props"
            assertEquals(soc, panel.matrixNode { true })
            assertEquals(soc, panel.matrixNode { false })
            assertEquals(platform, panel.matrixNode { it == platform })
        }
        assertNull(TouchPanelSpec("test").matrixNode { true })
        refused("""{"touchPanel":{"device":"test","matrixFallback":"/sys/devices/a"}}""")
        refused("""{"touchPanel":{"device":"test","matrix":"/sys/devices/a","matrixFallback":"/sys/devices/../a"}}""")
    }

    @Test
    fun aNewHeadUnitIsOnlyAFile() {
        val p =
            PlatformProfiles.fromJson(
                json(
                    """{
                      "makerApps": { "service": "com.acme.car", "bluetooth": "com.acme.bt", "cameras": ["com.acme.dvr"] },
                      "bootCounter": { "access": "ioctl", "address": "0x10170", "max": 3, "overflow": "recovery" },
                      "touchPanel": { "device": "acme-touch", "matrix": "/sys/devices/virtual/input/acme/matrix",
                                      "calibration": ["/acme/cal-{w}x{h}.xml", "/acme/cal.xml"], "calibrationSkip": "800x480",
                                      "keys": [ { "name": "home", "x": -30, "y": 40, "click": "HOME" } ] },
                      "usbRole": ["/sys/class/dual_role_usb/*/data_role"],
                      "microphoneGain": "persist.acme.mic.gain",
                      "twrpCan": "acme_can.conf",
                      "canPort": "/dev/ttyS4",
                      "videoSwitch": { "gpios": [12, 13], "camera": "4", "positions": { "av": [0, 1], "rear": [1, 1] } },
                      "rearCameras": { "cvbs": ["4"] },
                      "cameraRoles": { "4": "rear_cvbs", "1": "usb" }
                    }""",
                    caps =
                        """{"boot.counter":"EXPERIMENTAL","keys.touch":"AVAILABLE","usb.role":"AVAILABLE",""" +
                            """"twrp.can":"AVAILABLE","video.input":"AVAILABLE"}""",
                ),
            )
        val h = p.hardware
        for (c in listOf(Capability.BOOT_COUNTER, Capability.TOUCH_KEYS, Capability.USB_ROLE, Capability.TWRP_CAN, Capability.VIDEO_INPUT)) {
            assertNull(c.key, h.lacks(c))
            assertTrue(c.key, p.support(c) != Support.ABSENT)
        }
        assertEquals(listOf("/acme/cal-1280x720.xml", "/acme/cal.xml"), h.touchPanel!!.calibrationFiles(1280, 720))
        assertEquals(listOf("/acme/cal.xml"), h.touchPanel.calibrationFiles(800, 480))
        assertEquals(mapOf("av" to listOf(false, true), "rear" to listOf(true, true)), h.videoSwitch!!.positions)
        assertEquals(p, PlatformProfiles.fromJson(PlatformProfiles.toJson(p)))
    }

    /** The paths and names the code had before, on the two head units it had them for. */
    @Test
    fun theJancarUnitsKeepTheirValues() {
        val ujc = builtIn("jancar-ujc201").hardware
        val jcac = builtIn("jancar-jcac10003").hardware
        for (h in listOf(ujc, jcac)) {
            assertEquals(MakerApps("com.jancar.services", "jancar-icar", "com.jancar.btservice", listOf("com.jancar.hd2cam")), h.makerApps)
            assertEquals("mtk-tpd", h.touchPanel!!.device)
            assertEquals("/proc/gt9xx_config", h.touchPanel.panelId)
            assertEquals("/jancar/config/touch_key.xml", h.touchPanel.keysFile)
            assertEquals(listOf("/jancar/config/pointercal-1280x720.xml", "/jancar/config/pointercal.xml"), h.touchPanel.calibrationFiles(1280, 720))
            assertEquals(listOf("/jancar/config/pointercal.xml"), h.touchPanel.calibrationFiles(1024, 600))
            assertEquals("persist.jancar.mic.hw.gain", h.microphoneGain)
            assertEquals(listOf("3") to listOf("2", "10", "8"), h.rearCameras!!.let { it.cvbs to it.ahd })
        }
        assertEquals("ujc201_can.conf", ujc.twrpCan)
        assertEquals("3", ujc.videoSwitch!!.camera)
        assertEquals(listOf(167, 165), ujc.videoSwitch.gpios)
        val levels = ujc.videoSwitch.positions.mapValues { (_, l) -> l.joinToString("") { if (it) "1" else "0" } }
        assertEquals(mapOf("av" to "00", "unused" to "01", "front" to "10", "rear" to "11"), levels)
        // Buttons of another front panel: those of the UJC201 are not offered on the JCAC10003.
        assertEquals(7 to 0, ujc.touchPanel!!.keys.size to jcac.touchPanel!!.keys.size)
    }

    @Test
    fun everyBuiltInFunctionHasItsData() {
        for (p in PlatformProfiles.BUILT_IN) {
            for ((c, s) in p.capabilities) if (s != Support.ABSENT) assertNull("${p.id} ${c.key}", p.hardware.lacks(c))
        }
    }

    /** These values end in programs run as root: anything else than what each one is for is refused. */
    @Test
    fun refusesWhatIsNotWhatItSays() {
        val bad =
            listOf(
                """{ "shell": "id" }""",
                """{ "makerApps": { "service": "com.acme; reboot" } }""",
                """{ "makerApps": { "headlights": "jancar-icar" } }""",
                """{ "makerApps": { "service": "com.acme.car", "headlights": "acme" } }""",
                """{ "bootCounter": { "access": "ioctl", "address": "0x10033", "max": 5, "overflow": "update" } }""",
                """{ "bootCounter": { "access": "ioctl", "address": "0x1", "max": 5, "overflow": "update" } }""",
                """{ "bootCounter": { "access": "ioctl", "address": "0x10170", "max": 500, "overflow": "update" } }""",
                """{ "bootCounter": { "access": "memory", "address": "0x10170", "max": 5, "overflow": "update" } }""",
                """{ "touchPanel": { "matrix": "/sys/class/x" } }""",
                """{ "touchPanel": { "device": "x", "matrix": "/data/system/packages.xml" } }""",
                """{ "touchPanel": { "device": "x", "matrix": "/sys/class/../../data/x" } }""",
                """{ "touchPanel": { "device": "x", "calibration": ["/system/etc/x.xml"] } }""",
                """{ "touchPanel": { "device": "x", "calibration": ["/acme/$(id).xml"] } }""",
                """{ "touchPanel": { "device": "x", "keysFile": "/acme/keys.sh" } }""",
                """{ "touchPanel": { "device": "x", "retryProbe": "/sys/module/x/parameters/enforcing" } }""",
                """{ "touchPanel": { "device": "x", "keys": [ { "x": 1, "y": 2, "click": "LAUNCH_APP" } ] } }""",
                """{ "usbRole": ["/sys/power/state"] }""",
                """{ "usbRole": ["/sys/class/x/data_role; reboot"] }""",
                """{ "microphoneGain": "persist.sys.usb.config" }""",
                """{ "twrpCan": "../../../x.conf" }""",
                """{ "canPort": "/dev/block/mmcblk0" }""",
                """{ "videoSwitch": { "gpios": [1, 1], "camera": "3", "positions": { "av": [0, 0] } } }""",
                """{ "videoSwitch": { "gpios": [1, 2], "camera": "3", "positions": { "av": [0] } } }""",
                """{ "videoSwitch": { "gpios": [1, 2], "camera": "3", "positions": { "tv": [0, 0] } } }""",
                """{ "rearCameras": { "cvbs": ["back"] } }""",
                """{ "cameraRoles": { "3": "roof" } }""",
            )
        for (h in bad) assertTrue(h, refused(h).isNotEmpty())
    }

    @Test
    fun aFunctionWithoutItsDataIsRefusedOrAbsent() {
        val text = json("{}", caps = """{"usb.role":"AVAILABLE"}""")
        val e = assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(text) }
        assertTrue(e.message!!, "usb.role" in e.message!! && "hardware.usbRole" in e.message!!)
        // Already accepted by a version without this check: the profile stays, the function is greyed out.
        val kept = PlatformProfiles.fromJson(text, stored = true)
        assertEquals(Support.ABSENT, kept.support(Capability.USB_ROLE))
    }

    /** Exported or put in a ROM before `hardware` existed. */
    @Test
    fun anOlderProfileOfTheSameBoardTakesItsHardware() {
        val ujc = builtIn("jancar-ujc201")
        val old = json("{}", soc = ujc.soc, vendor = ujc.vendor, caps = """{"usb.role":"AVAILABLE","boot.counter":"EXPERIMENTAL"}""").replace(",\"hardware\":{}", "")
        assertTrue("hardware" !in old)
        assertEquals(ujc.hardware, PlatformProfiles.fromJson(old).hardware)
        // Another maker's board with the same SoC: nothing is assumed.
        assertEquals(HardwareSpec(), PlatformProfiles.fromJson(json("{}", soc = ujc.soc, vendor = "acme")).hardware)
    }

    @Test
    fun theDefaultMcuOfEachUnitExists() {
        val ids = McuProfiles.BUILT_IN.map { it.id }.toSet()
        for (p in PlatformProfiles.BUILT_IN) assertTrue(p.id, p.mcuProfile == null || p.mcuProfile in ids)
        assertEquals("/dev/ttyMT1", read("""{ "canPort": "/dev/ttyMT1" }""").canPort)
    }
}
