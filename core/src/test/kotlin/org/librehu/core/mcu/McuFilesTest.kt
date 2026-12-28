package org.librehu.core.mcu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/** The MCU profiles are files: what the code used to hold for each one now comes from them. */
class McuFilesTest {
    private val ids = McuProfiles.BUILT_IN.map { it.id }

    @Test
    fun everyFileIsListedAndReadsBackTheSame() {
        val dir = File("src/main/resources/org/librehu/core/mcu")
        assertEquals(dir.list()!!.filter { it != "index.json" }.sorted(), ids.map { "$it.json" }.sorted())
        for (p in McuProfiles.BUILT_IN) {
            assertEquals(p, McuProfiles.fromJson(McuProfiles.toJson(p)))
            assertTrue(p.id, p.notes.isNotEmpty())
        }
    }

    @Test
    fun theProfileNamesItsEngine() {
        val engines = ids.associateWith { McuProfiles.protocolFor(McuProfiles.builtIn(it)).javaClass.simpleName }
        assertEquals("JacProtocol", engines["jancar-jac-v1"])
        assertEquals("QfProtocol", engines["qf-uis7862"])
        assertEquals("FytProtocol", engines["fyt-uis7862"])
        assertEquals("TsProtocol", engines["ts-junsun"])
        assertEquals(setOf("jancar-jc-8227l", "ksw-px6", "xy-auto"), engines.filterValues { it == "ProfileProtocol" }.keys)
        // A copy under another name keeps its engine; without the key, the profile alone.
        val copy = McuProfiles.toJson(McuProfiles.builtIn("fyt-uis7862")).replace("\"id\": \"fyt-uis7862\"", "\"id\": \"my-fyt\"")
        assertTrue(McuProfiles.protocolFor(McuProfiles.fromJson(copy)) is FytProtocol)
        assertTrue(McuProfiles.protocolFor(McuProfiles.fromJson(copy.replace(Regex("\"engine\": \"fyt\",\\s*"), ""))) is ProfileProtocol)
        assertThrows(ProfileException::class.java) { McuProfiles.fromJson(copy.replace("\"engine\": \"fyt\"", "\"engine\": \"other\"")) }
    }

    /** The Jancar frames, now read from the file, against the ones written in [Mcu], [JacFrame] and [McuEvent.decode]. */
    @Test
    fun jancarFramesAreTheNativeOnes() {
        val pairs =
            listOf(
                Mcu.pcReady() to JAC.pcReady(),
                Mcu.pcReady() to JAC.resumeReady(),
                Mcu.mute(true) to JAC.mute(true),
                Mcu.mute(false) to JAC.mute(false),
                Mcu.externalAmp(true) to JAC.externalAmp(true),
                Mcu.externalAmp(false) to JAC.externalAmp(false),
                Mcu.antenna(true) to JAC.antenna(true),
                Mcu.antenna(false) to JAC.antenna(false),
                Mcu.query(Mcu.CMD_DATE_TIME) to JAC.queryClock(),
                Mcu.watchdogOff() to JAC.watchdogOff(),
                Mcu.resetSoc() to JAC.resetSoc(),
            )
        for ((native, file) in pairs) assertEquals(native, file)
        assertEquals(listOf(Mcu.pcReady()), JAC.handshakeFrames(false))
        for (u in listOf(-1, 0, 1, 255, 300)) assertEquals(Mcu.sleepTimer(u), JAC.sleepTimer(u))
        for (y in 1970..2100 step 13) assertEquals(Mcu.date(y, 12, 28), JAC.date(y, 12, 28))
        for (h in 0..23) assertEquals(Mcu.time(h, 59 - h, h * 2), JAC.time(h, 59 - h, h * 2))
        for (c in listOf(-5, 0, 40, 99, 150)) for (m in 1..3) assertEquals(Mcu.frontLed(c, 99 - c, 7, m), JAC.frontLed(c, 99 - c, 7, m))
        for (p in listOf(0, 5, 35, 100, 130)) for (c in 1..2) assertEquals(Mcu.pwmBrightness(c, p), JAC.frontPwm(c, p))
        val box = ByteArray(130) { it.toByte() }
        assertEquals(Mcu.canData(box), JAC.canData(box))
        assertEquals(JacDebug.CAN_BAUDS, JAC.canBauds)
        JacDebug.CAN_BAUDS.forEachIndexed { i, b -> assertEquals(JacDebug.canBaud(i), JAC.canSpeed(b)) }
        assertNull(JAC.canSpeed(1234))
        for (cmd in 0..255) assertEquals("%02X".format(cmd), cmd in Mcu.NEEDS_ACK, JAC.needsAck(McuFrame(cmd)))
        assertEquals(500L to 5, JAC.ackTimeoutMs to JAC.maxTries)
        assertEquals(SerialConfig("/dev/ttyS1", 115200), JAC.serial)
        assertTrue(JAC.readsClock && JAC.headlightNeedsIgnition && !JAC.audioOnMcu && JAC.beatMs == 0L)
    }

    private fun McuEvent.text() =
        when (this) {
            is McuEvent.Key -> "Key $channel ${values.toList()} $learning"
            is McuEvent.Can -> "Can ${bytes.toList()}"
            is McuEvent.Ack -> "Ack $cmd"
            is McuEvent.Other -> "Other $frame"
            else -> toString()
        }

    @Test
    fun jancarDecodesLikeTheNativeOne() {
        val r = Random(20261228)
        repeat(60_000) {
            val cmd = if (r.nextBoolean()) listOf(0, 4, 8, 9, 0x0A, 0x0B, 0x0D, 0x10, 0x1F, 0x20, 0x30, 0xC0)[r.nextInt(12)] else r.nextInt(256)
            val data = ByteArray(r.nextInt(12)) { if (it == 0 && r.nextBoolean()) r.nextInt(3).toByte() else r.nextInt(256).toByte() }
            // A time without seconds: 0 second here, not read by the native one; the MCU never sends it.
            if (cmd == 9 && data.size == 3 && data[0].toInt() == 1) return@repeat
            val f = McuFrame(cmd, data)
            assertEquals(f.toString(), McuEvent.decode(f).text(), JAC.decode(f).text())
            assertEquals(if (cmd == 0xC0 && data.isNotEmpty()) f.u(0) else null, JAC.ackedCommand(f))
            assertArrayEquals(JacFrame.encode(cmd, data), JAC.encode(f))
        }
    }

    @Test
    fun jancarReadsTheSameFramesInANoisyStream() {
        val r = Random(4)
        repeat(400) {
            val out = java.io.ByteArrayOutputStream()
            repeat(40) {
                when (r.nextInt(6)) {
                    0 -> repeat(r.nextInt(6)) { out.write(listOf(0xEE, 0xFA, 0, 1, 2, 0x11)[r.nextInt(6)]) }
                    1 -> out.write(JacFrame.encode(r.nextInt(256), ByteArray(r.nextInt(131)) { r.nextInt(256).toByte() }).let { b -> b.copyOf(r.nextInt(b.size + 1)) })
                    2 -> out.write(JacFrame.encode(r.nextInt(256), ByteArray(3) { 0xEE.toByte() }).also { b -> b[b.size - 1]++ })
                    else -> out.write(JacFrame.encode(r.nextInt(256), ByteArray(r.nextInt(20)) { listOf(0xEE, 0xFA, 5, 0)[r.nextInt(4)].toByte() }))
                }
            }
            val bytes = out.toByteArray()
            val native = mutableListOf<McuFrame>()
            val file = mutableListOf<McuFrame>()
            JacParser { native += it }.feed(bytes)
            JAC.newParser { file += it }.feed(bytes)
            assertEquals(native, file)
        }
    }

    @Test
    fun portAndSpeedByTheUnitsProperties() {
        fun port(
            id: String,
            prop: String,
            value: String?,
        ) = McuProfiles.protocolFor(McuProfiles.builtIn(id)).let { p -> p.serialFor { if (it == prop) value else null } to p.serialDecided { if (it == prop) value else null } }
        val qf = "ro.qf.platform"
        assertEquals(SerialConfig("/dev/ttyHS3", 115200) to false, port("qf-uis7862", qf, " 6125 "))
        for (v in listOf("8581", "7861")) assertEquals(SerialConfig("/dev/ttyS2", 115200) to false, port("qf-uis7862", qf, v))
        assertEquals(SerialConfig("/dev/ttySPRD0", 115200) to false, port("qf-uis7862", qf, "786212yk"))
        for (v in listOf(null, "", "786212", "85812")) assertEquals(SerialConfig("/dev/ttyS0", 115200) to false, port("qf-uis7862", qf, v))
        val fyt = "ro.fyt.mcu_type"
        assertEquals(SerialConfig("/dev/ttyS2", 115200) to true, port("fyt-uis7862", fyt, "1"))
        for (v in listOf("0", "2", "11")) assertEquals(SerialConfig("/dev/ttyS2", 38400) to true, port("fyt-uis7862", fyt, v))
        for (v in listOf(null, "", "  ")) assertEquals(SerialConfig("/dev/ttyS2", 38400) to false, port("fyt-uis7862", fyt, v))
    }

    /** LibreHU writes to the CAN box only through an MCU seen copying the bytes to it. */
    @Test
    fun onlyTheProvenRelayIsUsed() {
        assertEquals(listOf("jancar-jac-v1"), McuProfiles.BUILT_IN.filter { it.canRelay != null }.map { it.id })
        val text = McuProfiles.toJson(McuProfiles.builtIn("jancar-jac-v1")).replace("jancar-jac-v1", "copy")
        assertEquals(JAC.canBauds, McuProfiles.protocolFor(McuProfiles.fromJson(text)).canBauds)
        assertThrows(ProfileException::class.java) { McuProfiles.fromJson(text.replace("\"can\": \"10 {data}\",", "")) }
        assertThrows(ProfileException::class.java) { McuProfiles.fromJson(text.replace("0F 00 {index}", "0F 0 {index}")) }
    }

    @Test
    fun aProfileSaysItsPort() {
        val text = McuProfiles.toJson(McuProfiles.builtIn("fyt-uis7862")).replace("fyt-uis7862", "copy")
        for (bad in listOf("\"port\": \"/dev/ttyS2\"" to "\"x\": 1", "/dev/ttyS2" to "/dev/block/mmcblk0", "\"matches\": \".+\"" to "\"matches\": \"(\"")) {
            assertThrows(bad.second, ProfileException::class.java) { McuProfiles.fromJson(text.replace(bad.first, bad.second)) }
        }
    }
}
