package org.librehu.core.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.mcu.McuProfiles
import org.librehu.core.mcu.ProfileException

/** Fixtures: fingerprints with the real build.prop values of the analysed firmwares (see each file). */
internal fun resource(name: String): String =
    CapabilityTest::class.java.getResourceAsStream("/org/librehu/core/platform/$name")!!.use { it.readBytes().decodeToString() }

internal fun fp(name: String): UnitFingerprint = Fingerprints.fromJson(resource(name))

internal fun detect(
    name: String,
    manual: String? = null,
): PlatformMatch {
    val f = fp(name)
    return PlatformMatcher.resolve(f, PlatformProfiles.BUILT_IN, manual, RomDeclaration.fromProps(f))
}

class CapabilityTest {
    @Test
    fun keysAreStableAndUnique() {
        assertEquals(Capability.entries.size, Capability.entries.map { it.key }.toSet().size)
        assertEquals(Capability.MCU_LINK, Capability.fromKey("mcu.link"))
        assertEquals(Capability.FAST_REVERSE, Capability.fromKey("camera.fast_reverse"))
        assertNull(Capability.fromKey("mcu.Link"))
        assertEquals(29, Capability.entries.size)
    }

    @Test
    fun usableOnlyWhenAvailableOrExperimental() {
        assertTrue(CapabilityStatus(Support.EXPERIMENTAL).usable)
        assertFalse(CapabilityStatus(Support.NEEDS_ROOT, "root").usable)
        assertFalse(CapabilityStatus(Support.BLOCKED_BY_VENDOR).usable)
    }

    /** A hand-picked MCU brings what its frames do, and never the functions of the Autochips boards. */
    @Test
    fun aPickedMcuBringsOnlyItsOwnFunctions() {
        val boards =
            setOf(Capability.FAST_REVERSE, Capability.VIDEO_INPUT, Capability.MICROPHONE, Capability.USB_ROLE, Capability.TOUCH_KEYS, Capability.MTP)
        for (mcu in McuProfiles.BUILT_IN) {
            val has = Capability.ofMcu(mcu)
            assertTrue(mcu.id, Capability.MCU_LINK in has)
            assertTrue(mcu.id, has.intersect(boards).isEmpty())
            assertEquals(mcu.id, "watchdogOff" in mcu.outputs, Capability.MCU_WATCHDOG in has)
            assertEquals(mcu.id, "ampOn" in mcu.outputs, Capability.AMPLIFIER in has)
            assertEquals(mcu.id, mcu.id == McuProfiles.builtIn("jancar-jac-v1").id, Capability.FRONT_LED in has)
            assertEquals(mcu.id, mcu.board.hasAudio, Capability.SOUND_PROCESSOR in has)
        }
    }
}

class UnitFingerprintTest {
    @Test
    fun collectsOnlyAllowListedProps() {
        val props = mapOf("ro.board.platform" to "ac8257", "ro.serialno" to "ABC123", "persist.x" to "y")
        val f = Fingerprints.collect({ props[it] }, { it == "/dev/mtz" }, { it == "com.jancar.services" }, "Hardware\t: AC8257\n", null, "A0_AN", 28)
        assertEquals(mapOf("ro.board.platform" to "ac8257"), f.props)
        assertEquals(setOf("/dev/mtz"), f.files)
        assertEquals(setOf("com.jancar.services"), f.packages)
        assertEquals("AC8257", f.cpuHardware)
    }

    @Test
    fun serialNeverCollected() {
        val secrets = mapOf("ro.serialno" to "S3R1AL", "ro.boot.serialno" to "S3R1AL", "persist.radio.imei" to "3567")
        val f = Fingerprints.collect({ secrets[it] }, { false }, { false }, null, null, null, 28)
        assertTrue(f.props.isEmpty())
        assertFalse(Fingerprints.toJson(f).contains("S3R1AL"))
        assertTrue(Fingerprints.PROP_KEYS.none { "serial" in it || "imei" in it || "mac" in it || "bt" in it.split('.') })
    }

    @Test
    fun jsonRoundTripAndStableHash() {
        val f = fp("fp-jancar-ujc201.json")
        assertEquals(f, Fingerprints.fromJson(Fingerprints.toJson(f)))
        assertEquals(f.hash(), f.copy(props = f.props.toSortedMap().toMap()).hash())
        assertFalse(f.hash() == f.copy(sdk = 29).hash())
    }

    @Test
    fun importedFingerprintDropsUnknownProps() {
        val f = Fingerprints.fromJson("""{"props":{"ro.board.platform":"ac8257","ro.serialno":"X"},"sdk":28}""")
        assertEquals(mapOf("ro.board.platform" to "ac8257"), f.props)
    }
}

class PlatformProfileTest {
    private fun json(
        id: String = "test",
        format: String = PlatformProfiles.FORMAT,
        version: Int = 1,
        caps: String = """{"mcu.link":"EXPERIMENTAL"}""",
        match: String = """{"all":[{"prop":"ro.board.platform","equals":"x"}]}""",
        mcu: String = "\"ksw-px6\"",
        extra: String = "",
    ) = """{"format":"$format","version":$version,"id":"$id","name":"Test","soc":"x","vendor":"y","mcuProfile":$mcu,
        "match":$match,"capabilities":$caps$extra}"""

    @Test
    fun builtInsLoadAndAreConsistent() {
        assertEquals(PlatformProfiles.BUILT_IN_IDS, PlatformProfiles.BUILT_IN.map { it.id })
        val jancar = PlatformProfiles.BUILT_IN[0]
        assertEquals("jancar-jac-v1", jancar.mcuProfile)
        assertEquals(McuMode.NATIVE, jancar.mcuMode)
        assertEquals(SupportLevel.OFFICIAL, jancar.level)
        assertTrue(Capability.entries.all { jancar.support(it) == Support.AVAILABLE })
        assertTrue(PlatformProfiles.GENERIC.match.all.isEmpty() && PlatformProfiles.GENERIC.match.any.isEmpty())
        assertEquals(Support.ABSENT, PlatformProfiles.GENERIC.support(Capability.MCU_LINK))
        assertEquals(McuMode.OFF, PlatformProfiles.GENERIC.mcuMode)
        val mcuIds = McuProfiles.BUILT_IN.map { it.id }.toSet()
        for (p in PlatformProfiles.BUILT_IN) {
            p.mcuProfile?.let { assertTrue("${p.id}: $it", it in mcuIds) }
            // Only the tested platform may claim its MCU link: the others wait for the user (or never drive it).
            if (p.level != SupportLevel.OFFICIAL) assertFalse(p.id, p.support(Capability.MCU_LINK) == Support.AVAILABLE)
        }
    }

    @Test
    fun xyIsListenOnly() {
        for (id in listOf("xy-ac8227l", "xy-ac8257", "xy-sm4250")) {
            val p = PlatformProfiles.BUILT_IN.first { it.id == id }
            assertEquals(McuMode.LISTEN, p.mcuMode)
            assertEquals("xy-auto", p.mcuProfile)
            assertEquals(Support.NEEDS_SYSTEM, p.support(Capability.MCU_LINK))
        }
        assertEquals("/dev/ttyMT2", PlatformProfiles.BUILT_IN.first { it.id == "xy-ac8227l" }.serial.single().port)
        assertEquals("/dev/ttyS2", PlatformProfiles.BUILT_IN.first { it.id == "xy-ac8257" }.serial.single().port)
        assertEquals("/dev/ttyHS1", PlatformProfiles.BUILT_IN.first { it.id == "xy-sm4250" }.serial.single().port)
    }

    @Test
    fun jancarAc8227lUsesItsOwnMcuOnTtyMT1() {
        val p = PlatformProfiles.BUILT_IN.first { it.id == "jancar-jcac10003" }
        assertEquals(McuMode.NATIVE, p.mcuMode)
        assertEquals("jancar-jc-8227l", p.mcuProfile)
        assertEquals(SupportLevel.EXPERIMENTAL, p.level)
        assertEquals(Support.EXPERIMENTAL, p.support(Capability.MCU_LINK))
        assertEquals("/dev/ttyMT1", p.serial.single().port)
        val mcu = McuProfiles.BUILT_IN.first { it.id == "jancar-jc-8227l" }
        assertEquals("/dev/ttyMT1", mcu.serial.port)
        assertEquals(listOf("com.jancar.services"), mcu.vendorPackages)
        // Sound processor found by the service at each start: several boards share this head unit's name.
        assertEquals("jancar-ac8227l", mcu.board.audioTable)
    }

    /** Greyed out on the head units of other makers: what only the Autochips / Jancar boards have. */
    @Test
    fun boardFunctionsStayOnTheirBoards() {
        fun units(c: Capability) = PlatformProfiles.BUILT_IN.filter { it.support(c) != Support.ABSENT }.map { it.id }.toSet()
        val ujc201 = setOf("jancar-ujc201")
        val autochips = setOf("jancar-ujc201", "jancar-jcac10003", "ts-junsun", "xy-ac8227l", "xy-ac8257")
        for (c in listOf(
            Capability.FAST_REVERSE,
            Capability.VIDEO_INPUT,
            Capability.BOOT_LOGO,
            Capability.PICTURE,
            Capability.FRONT_LED,
            Capability.MCU_WATCHDOG,
            Capability.USB_HUB_RESET,
            Capability.MTP,
            Capability.TURN_WIRES,
            Capability.TWRP_CAN,
        )) {
            assertEquals(c.key, ujc201, units(c))
        }
        for (c in listOf(Capability.MICROPHONE, Capability.USB_ROLE, Capability.TOUCH_KEYS)) assertEquals(c.key, autochips, units(c))
        assertEquals(setOf("jancar-ujc201", "jancar-jcac10003"), units(Capability.BOOT_COUNTER))
    }

    @Test
    fun rejectsWrongFormatOrVersion() {
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(format = "x")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(version = 2)) }
    }

    @Test
    fun rejectsUnknownKeys() {
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(caps = """{"mcu.lnk":"AVAILABLE"}""")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(caps = """{"mcu.link":"MAYBE"}""")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(extra = ""","shell":"rm -rf /"""")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(match = """{"all":[{"prop":"ro.serialno","equals":"x"}]}""")) }
    }

    @Test
    fun rejectsBadConditions() {
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(match = """{"all":[{"prop":"ro.hardware","matches":"(["}]}""")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(match = """{"all":[{"prop":"ro.hardware","file":"/x","equals":"y"}]}""")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(match = """{"all":[{"pkg":"com.x.y","equals":"y"}]}""")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(match = "{}")) }
    }

    @Test
    fun rejectsOversizeAndUnknownMcu() {
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(" ".repeat(65537)) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(mcu = "\"nope\"")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(extra = ""","serial":[{"port":"/etc/passwd","bauds":[115200]}]""")) }
        assertThrows(ProfileException::class.java) { PlatformProfiles.fromJson(json(extra = ""","serial":[{"port":"/dev/ttyS2","bauds":[12345]}]""")) }
    }

    @Test
    fun roundTrip() {
        for (p in PlatformProfiles.BUILT_IN.dropLast(1)) assertEquals(p, PlatformProfiles.fromJson(PlatformProfiles.toJson(p)))
    }
}

class PlatformMatcherTest {
    @Test
    fun jancarStockIsDetected() {
        val m = detect("fp-jancar-ujc201.json")
        assertTrue(m is PlatformMatch.Detected)
        assertEquals("jancar-ujc201", m.profile.id)
        assertTrue((m as PlatformMatch.Detected).alternatives.isEmpty())
    }

    @Test
    fun jancarWithoutBoardNodeStillMatches() {
        assertEquals("jancar-ujc201", detect("fp-jancar-no-board-node.json").profile.id)
    }

    @Test
    fun libreHuLineageIsDeclaredByTheRom() {
        val m = detect("fp-jancar-los.json")
        assertTrue(m is PlatformMatch.Declared)
        assertEquals("jancar-ujc201", m.profile.id)
        assertEquals(RomDeclaration.PROP_PLATFORM, (m as PlatformMatch.Declared).source)
        assertEquals("jancar-jac-v1", m.mcuProfileId)
    }

    @Test
    fun libreHuLineageWithoutDeclarationIsStillDetected() {
        assertEquals("jancar-ujc201", detect("fp-jancar-los-undeclared.json").profile.id)
    }

    @Test
    fun jancarAc8227lStockIsDetected() {
        val m = detect("fp-jancar-jcac10003-synthetic.json")
        assertTrue(m is PlatformMatch.Detected)
        assertEquals("jancar-jcac10003", m.profile.id)
        assertEquals("jancar-jc-8227l", m.mcuProfileId)
    }

    @Test
    fun libreHuLineage8227lIsDeclaredByTheRom() {
        val m = detect("fp-jancar-jcac10003-los.json")
        assertTrue(m is PlatformMatch.Declared)
        assertEquals("jancar-jcac10003", m.profile.id)
        assertEquals(RomDeclaration.PROP_PLATFORM, (m as PlatformMatch.Declared).source)
        assertEquals("jancar-jc-8227l", m.mcuProfileId)
    }

    @Test
    fun jancarAc8227lDeclarationIsNotBelievedOnAnotherSoc() {
        val f = fp("fp-jancar-ujc201.json")
        val m = PlatformMatcher.resolve(f, PlatformProfiles.BUILT_IN, rom = RomDeclaration("jancar-jcac10003", source = "overlay"))
        assertEquals("jancar-ujc201", m.profile.id)
    }

    @Test
    fun declarationOfAnotherSocIsNotBelieved() {
        val f = fp("fp-fyt-7862.json")
        val m = PlatformMatcher.resolve(f, PlatformProfiles.BUILT_IN, rom = RomDeclaration("jancar-ujc201", source = "overlay"))
        assertEquals("fyt-unisoc", m.profile.id)
        assertTrue(m is PlatformMatch.Detected)
    }

    @Test
    fun unknownDeclarationFallsBackToDetection() {
        val f = fp("fp-jancar-ujc201.json")
        assertEquals("jancar-ujc201", PlatformMatcher.resolve(f, PlatformProfiles.BUILT_IN, rom = RomDeclaration("nope", source = "x")).profile.id)
    }

    @Test
    fun romMayNameItsMcuProfile() {
        val f = fp("fp-jancar-los.json")
        val m = PlatformMatcher.resolve(f, PlatformProfiles.BUILT_IN, rom = RomDeclaration("jancar-ujc201", "ksw-px6", RomDeclaration.PROP_PLATFORM))
        assertEquals("ksw-px6", m.mcuProfileId)
    }

    @Test
    fun romShippedProfileIsUsed() {
        val text =
            PlatformProfiles.toJson(PlatformProfiles.BUILT_IN[0]).replace("\"jancar-ujc201\"", "\"jancar-ujc201-custom\"")
        val shipped = PlatformProfiles.fromJson(text)
        val m =
            PlatformMatcher.resolve(
                fp("fp-jancar-los-undeclared.json"),
                PlatformProfiles.BUILT_IN,
                rom = RomDeclaration(shipped.id, source = RomDeclaration.FILE_VENDOR, profile = shipped),
            )
        assertTrue(m is PlatformMatch.Declared)
        assertEquals("jancar-ujc201-custom", m.profile.id)
    }

    @Test
    fun otherAc8257IsNotJancar() {
        val m = detect("fp-junsun-ac8257-synthetic.json")
        assertTrue(m is PlatformMatch.Fallback)
        assertEquals("generic", m.profile.id)
        assertEquals("no profile for Autochips AC8257 / AC8259", (m as PlatformMatch.Fallback).reason)
    }

    @Test
    fun fytFamiliesAreDetected() {
        for (f in listOf("fp-fyt-7862.json", "fp-fyt-9863.json", "fp-fyt-7870.json")) assertEquals(f, "fyt-unisoc", detect(f).profile.id)
    }

    @Test
    fun xyIsDetectedAndNeverTakenForJancar() {
        assertEquals("xy-ac8227l", detect("fp-xy-9211a.json").profile.id)
        assertEquals("xy-ac8257", detect("fp-xy-yt5760d.json").profile.id)
    }

    @Test
    fun kswM600IsDetected() {
        assertEquals("ksw-qualcomm", detect("fp-ksw-m600.json").profile.id)
    }

    @Test
    fun manualWinsAndUnknownManualIsIgnored() {
        assertTrue(detect("fp-junsun-ac8257-synthetic.json", "jancar-ujc201") is PlatformMatch.Manual)
        assertEquals("jancar-ujc201", detect("fp-jancar-ujc201.json", "removed-pack").profile.id)
        assertEquals("generic", detect("fp-jancar-ujc201.json", "generic").profile.id)
    }

    @Test
    fun tieKeepsAlternativesAndHigherPriorityFirst() {
        val j = PlatformProfiles.BUILT_IN[0]
        val a = j.copy(id = "a")
        val b = j.copy(id = "b")
        val f = fp("fp-jancar-ujc201.json")
        assertEquals(PlatformMatch.Detected(a, listOf("b")), PlatformMatcher.resolve(f, listOf(a, b)))
        assertEquals(PlatformMatch.Detected(b.copy(priority = 101), emptyList()), PlatformMatcher.resolve(f, listOf(a, b.copy(priority = 101))))
    }

    @Test
    fun socsAreNamed() {
        assertEquals("autochips-ac8257", Socs.identify(fp("fp-jancar-ujc201.json"))?.id)
        assertEquals("unisoc-uis7862", Socs.identify(fp("fp-fyt-7862.json"))?.id)
        assertEquals("unisoc-uis8581a", Socs.identify(fp("fp-fyt-9863.json"))?.id)
        assertEquals("unisoc-uis7870", Socs.identify(fp("fp-fyt-7870.json"))?.id)
        assertEquals("autochips-ac8227l", Socs.identify(fp("fp-xy-9211a.json"))?.id)
        assertEquals("qualcomm-bengal", Socs.identify(fp("fp-ksw-m600.json"))?.id)
        assertEquals("unknown-mt6789", Socs.identify(UnitFingerprint(props = mapOf("ro.board.platform" to "mt6789")))?.id)
        assertNull(Socs.identify(UnitFingerprint()))
    }
}

class CapabilityReportTest {
    private val jancar = detect("fp-jancar-ujc201.json")

    @Test
    fun jancarOnLibreHuRomIsAllAvailable() {
        val r = CapabilityReport.build(jancar, RomTraits(systemApp = true, root = true))
        assertEquals(Capability.entries.toSet(), r.keys)
        assertTrue(r.values.all { it.support == Support.AVAILABLE })
    }

    @Test
    fun rootlessStockRomExplainsWhy() {
        val r = CapabilityReport.build(jancar, RomTraits(systemApp = false, root = false))
        assertEquals(Support.NEEDS_ROOT, r.getValue(Capability.BOOT_LOGO).support)
        assertTrue(r.getValue(Capability.BOOT_LOGO).reason.isNotEmpty())
        assertEquals(Support.NEEDS_ROOT, r.getValue(Capability.MCU_LINK).support)
        assertTrue(CapabilityReport.build(jancar, RomTraits(systemApp = true, root = false)).getValue(Capability.MCU_LINK).usable)
    }

    @Test
    fun runtimeVendorBlockWins() {
        val block = mapOf(Capability.MCU_LINK to CapabilityStatus(Support.BLOCKED_BY_VENDOR, "com.jancar.services is enabled"))
        assertEquals(Support.BLOCKED_BY_VENDOR, CapabilityReport.build(jancar, RomTraits(true, true), block).getValue(Capability.MCU_LINK).support)
    }

    @Test
    fun genericNeverTouchesMcu() {
        val r = CapabilityReport.build(PlatformMatch.Fallback("unknown"), RomTraits(true, true))
        assertEquals(Support.ABSENT, r.getValue(Capability.MCU_LINK).support)
        assertTrue(r.getValue(Capability.SYSTEM_VOLUME).usable)
    }

    @Test
    fun listenPlatformsNeverDriveTheMcu() {
        val r = CapabilityReport.build(detect("fp-xy-yt5760d.json"), RomTraits(true, true))
        assertFalse(r.getValue(Capability.MCU_LINK).usable)
    }

    @Test
    fun ambiguousDifferentMcuIsExperimental() {
        val j = PlatformProfiles.BUILT_IN[0]
        val a = j.copy(id = "a")
        val b = j.copy(id = "b", mcuProfile = "ksw-px6")
        val m = PlatformMatcher.resolve(fp("fp-jancar-ujc201.json"), listOf(a, b))
        val r = CapabilityReport.build(m, RomTraits(true, true), profiles = listOf(a, b))
        assertEquals(Support.EXPERIMENTAL, r.getValue(Capability.MCU_LINK).support)
    }

    @Test
    fun infoAndCapabilityMap() {
        val m = mapOf(Capability.BOOT_LOGO to CapabilityStatus(Support.NEEDS_ROOT, "root"), Capability.MTP to CapabilityStatus(Support.AVAILABLE))
        assertEquals(mapOf("boot.logo" to "NEEDS_ROOT:root", "usb.mtp" to "AVAILABLE"), PlatformInfo.capabilityMap(m))
        val f = fp("fp-jancar-los.json")
        val info = PlatformInfo.platformInfo(detect("fp-jancar-los.json"), f)
        assertEquals("rom", info["kind"])
        assertEquals("jancar-ujc201", info["id"])
        assertEquals("Autochips AC8257 / AC8259", info["socName"])
        assertEquals("generic", PlatformInfo.platformInfo(PlatformMatch.Fallback("x"), f)["kind"])
    }
}

class McuPortsTest {
    private fun platform(id: String) = PlatformProfiles.BUILT_IN.first { it.id == id }

    private val fyt = McuProfiles.protocolFor(McuProfiles.builtIn("fyt-uis7862"))

    @Test
    fun fytWithoutMcuTypeListensAtBothSpeeds() {
        val c = McuPorts.choose(platform("fyt-unisoc"), fyt, { null }, { it == "/dev/ttyS2" })
        assertEquals(PortChoice("/dev/ttyS2", listOf(38400, 115200)), c)
        assertTrue(c.needsProbe)
    }

    @Test
    fun fytMcuTypeDecidesTheSpeed() {
        val c = McuPorts.choose(platform("fyt-unisoc"), fyt, { if (it == "ro.fyt.mcu_type") "1" else null }, { true })
        assertEquals(PortChoice("/dev/ttyS2", listOf(115200)), c)
    }

    @Test
    fun firstExistingCandidatePortIsTaken() {
        val ksw = McuProfiles.protocolFor(McuProfiles.builtIn("ksw-px6"))
        assertEquals("/dev/ttyMSM1", McuPorts.choose(platform("ksw-qualcomm"), ksw, { null }, { it == "/dev/ttyMSM1" }).port)
        assertEquals("/dev/ttyHS1", McuPorts.choose(platform("ksw-qualcomm"), ksw, { null }, { false }).port)
    }

    @Test
    fun withoutCandidatesTheProtocolChooses() {
        val qf = McuProfiles.protocolFor(McuProfiles.builtIn("qf-uis7862"))
        assertEquals(PortChoice("/dev/ttyS2", listOf(115200)), McuPorts.choose(platform("qf-unisoc"), qf, { if (it == "ro.qf.platform") "8581" else null }, { true }))
        val jac = org.librehu.core.mcu.JAC
        val c = McuPorts.choose(platform("jancar-ujc201"), jac, { null }, { true })
        assertEquals(jac.serial.port, c.port)
        assertFalse(c.needsProbe)
    }

    @Test
    fun thePortChosenByHandWinsAndKeepsTheSpeeds() {
        val auto = PortChoice("/dev/ttyS2", listOf(38400, 115200))
        assertEquals(PortChoice("/dev/ttyMT1", listOf(38400, 115200)), McuPorts.withManual(auto, "/dev/ttyMT1"))
        assertEquals(auto, McuPorts.withManual(auto, null))
        // Never anything else than a serial port, whatever the settings file holds.
        for (bad in listOf("", "/dev/tty1", "/dev/ttyGS0", "/dev/mmcblk0", "/dev/ttyS1; reboot", "/dev/../data/x", "ttyS1")) {
            assertEquals(bad, auto, McuPorts.withManual(auto, bad))
        }
    }

    @Test
    fun offeredPortsAreSortedWithoutTheCanBoxOneButWithTheChosenOne() {
        val found = listOf("/dev/ttyS10", "/dev/ttyS2", "/dev/ttyMT1", "/dev/tty", "/dev/tty0", "/dev/ttyGS0", "/dev/ttyS1", "/dev/ttyMT0")
        assertEquals(
            listOf("/dev/ttyMT0", "/dev/ttyMT1", "/dev/ttyS1", "/dev/ttyS2", "/dev/ttyS10"),
            McuPorts.offered(found, null, emptySet()),
        )
        assertEquals(listOf("/dev/ttyMT0", "/dev/ttyS1", "/dev/ttyS2", "/dev/ttyS10"), McuPorts.offered(found, null, setOf("/dev/ttyMT1")))
        assertEquals(listOf("/dev/ttyHS1", "/dev/ttyS1"), McuPorts.offered(listOf("/dev/ttyS1"), "/dev/ttyHS1", emptySet()))
        assertEquals(listOf("/dev/ttyS1"), McuPorts.offered(listOf("/dev/ttyS1"), "/dev/ttyS1", setOf("/dev/ttyS1")))
        assertTrue(Fingerprints.SERIAL_PORTS.all(McuPorts::isPort))
    }

    @Test
    fun aSilentPortChosenByHandIsNotAnIgnitionOff() {
        assertTrue(McuPorts.silenceIsIgnitionOff(null, answeredBefore = false))
        assertTrue(McuPorts.silenceIsIgnitionOff("/dev/ttyMT1", answeredBefore = true))
        assertFalse(McuPorts.silenceIsIgnitionOff("/dev/ttyMT1", answeredBefore = false))
    }
}
