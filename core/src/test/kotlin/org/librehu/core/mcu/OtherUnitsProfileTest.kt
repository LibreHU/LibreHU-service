package org.librehu.core.mcu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Built-in profiles of head units other than Jancar, against the frames their sources give:
 * - QF UIS7862: mason-coks/qf-headunit-notes, docs/06-mcu-protocol.md (two frames checked on a Roco K706), and QF's own
 *   framework (QF_Framework.apk, decompiled: CarsysoSystemFactory, McuManagerService, DefaultMcuStateListener);
 * - Junsun TS: ebjerk01/android-headunit-re, models/ff5000-ac8227l/can-protocol.md (framing of libts50xhw.so).
 * Also the frame options they need (header per direction, fixed bytes, end bytes), through JSON.
 */
class OtherUnitsProfileTest {
    private val qf = McuProfiles.protocolFor(McuProfiles.builtIn("qf-uis7862"))
    private val ts = McuProfiles.protocolFor(McuProfiles.builtIn("ts-junsun"))

    private fun hex(s: String) = McuProfiles.parseHex(s).map { it.toByte() }.toByteArray()

    private fun parse(
        p: McuProtocol,
        bytes: ByteArray,
    ): Pair<List<McuFrame>, Int> {
        val got = mutableListOf<McuFrame>()
        val parser = p.newParser { got += it }
        parser.feed(bytes)
        return got to parser.errors
    }

    @Test
    fun qfReadsTheBatteryFrameOfTheK706() {
        // Type 01 (message), MCU2ARM_BATTERY_VOLTAGE (29), raw 0x78: checksum 01 ^ 29 ^ 78 = 50, end byte FF.
        val (frames, errors) = parse(qf, hex("FF FE FD 03 01 29 78 50 FF"))
        assertEquals(listOf(McuFrame.of(0x01, 0x29, 0x78)), frames)
        assertEquals(0, errors)
    }

    @Test
    fun qfWritesTheHiworldRequestOfTheK706() {
        // ARM2MCU_CANBUS (40) carrying the Hiworld request 5A A5 03 60 05 01 32 9A, as captured.
        assertArrayEquals(
            hex("FF FD FE 0A 01 40 5A A5 03 60 05 01 32 9A 71 FF"),
            qf.encode(qf.canData(hex("5A A5 03 60 05 01 32 9A"))!!),
        )
    }

    @Test
    fun qfRejectsABadEndByteOrChecksumAndResyncs() {
        val stream = hex("00 FF") + hex("FF FE FD 03 01 29 78 50 00") + hex("FF FE FD 03 01 29 78 51 FF") + hex("FF FE FD 03 01 29 78 50 FF")
        val (frames, errors) = parse(qf, stream)
        assertEquals(listOf(McuFrame.of(0x01, 0x29, 0x78)), frames)
        assertEquals(2, errors)
    }

    @Test
    fun qfDecodesItsSignalsAsQfFramework() {
        // MCU2ARM_ACC_STATUS (24): 1 = ignition off (DefaultMcuStateListener.onAccOnOffChange: on = value != 1).
        assertEquals(McuEvent.Acc(true), qf.decode(McuFrame.of(0x01, 0x24, 0x00)))
        assertEquals(McuEvent.Acc(false), qf.decode(McuFrame.of(0x01, 0x24, 0x01)))
        assertEquals(McuEvent.Reverse(true), qf.decode(McuFrame.of(0x01, 0x28, 0x01)))
        assertEquals(McuEvent.Headlight(true), qf.decode(McuFrame.of(0x01, 0x22, 0x01)))
        assertTrue(qf.decode(McuFrame.of(0x01, 0x41, 0x5A, 0xA5, 0x01)) is McuEvent.Can)
    }

    @Test
    fun qfSystemMessagesAsCarsysoSystemFactory() {
        val p = McuProfiles.protocolFor(McuProfiles.builtIn("qf-uis7862"))
        assertTrue(p is QfProtocol)
        assertArrayEquals(hex("FF FD FE 03 01 10 00 11 FF"), p.encode(p.pcReady()!!)) // MPU_BOOT_NORMAL
        assertArrayEquals(hex("FF FD FE 03 01 10 02 13 FF"), p.encode(p.resumeReady()!!)) // MPU_GOTO_WAKEUP_FROM_SLEEP
        assertArrayEquals(hex("FF FD FE 03 01 10 01 10 FF"), p.encode(p.sleepTimer(420)!!)) // MPU_GOTO_SLEEP
    }

    @Test
    fun qfAcknowledgesTheMcuAsSendAckSuccess() {
        val p = McuProfiles.protocolFor(McuProfiles.builtIn("qf-uis7862"))
        // ACC message → FF FD FE 02 02 24 (02 ^ 24 = 26) FF.
        assertArrayEquals(hex("FF FD FE 02 02 24 26 FF"), p.encode(p.reply(McuFrame.of(0x01, 0x24, 0x00))!!))
        // Not acknowledged: battery (29), CAN box (41), tuner (B0), and the MCU's own ACKs.
        assertNull(p.reply(McuFrame.of(0x01, 0x29, 0x78)))
        assertNull(p.reply(McuFrame.of(0x01, 0x41, 0x5A)))
        assertNull(p.reply(McuFrame.of(0x01, 0xB0, 0x00)))
        assertNull(p.reply(McuFrame.of(0x02, 0x10, 0x00)))
        // The MCU's ACK of the boot or wake-up message ends the handshake; its ACK of the sleep message does not.
        assertTrue(p.endsHandshake(McuFrame.of(0x02, 0x10, 0x00)))
        assertTrue(p.endsHandshake(McuFrame.of(0x02, 0x10, 0x02)))
        assertFalse(p.endsHandshake(McuFrame.of(0x02, 0x10, 0x01)))
        assertFalse(p.endsHandshake(McuFrame.of(0x01, 0x10, 0x00)))
    }

    @Test
    fun qfSoundAndKeysAsCarsysoSoundEffectFactory() {
        val p = McuProfiles.protocolFor(McuProfiles.builtIn("qf-uis7862"))
        assertTrue(p.audioOnMcu)
        // FF FD FE LEN 01 82 on 00 XOR FF (requestSystemShortMute), 01 83 level (requestSetVolume, 0 to 32).
        assertArrayEquals(hex("FF FD FE 04 01 82 01 00 82 FF"), p.encode(p.mute(true)!!))
        assertArrayEquals(hex("FF FD FE 04 01 82 00 00 83 FF"), p.encode(p.mute(false)!!))
        assertEquals(McuFrame.of(0x01, 0x83, 16), p.volume(20, 40))
        assertEquals(McuFrame.of(0x01, 0x83, 32), p.volume(40, 40))
        assertEquals(McuFrame.of(0x01, 0x83, 0), p.volume(0, 40))
        assertEquals(McuFrame.of(0x01, 0x87, 0x01), p.externalAmp(true))
        val key = p.decode(McuFrame.of(0x01, 0x20, 0x54)) as McuEvent.Key
        assertEquals(0x20, key.channel)
        assertArrayEquals(intArrayOf(0x54), key.values)
        assertTrue(p.decode(McuFrame.of(0x01, 0x27, 0x01, 0x02)) is McuEvent.Key)
        // Jancar and KSW keep their audio on the board's chip.
        assertFalse(McuProfiles.protocolFor(McuProfiles.builtIn("jancar-jac-v1")).audioOnMcu)
        assertFalse(McuProfiles.protocolFor(McuProfiles.builtIn("ksw-px6")).audioOnMcu)
        assertNull(McuProfiles.protocolFor(McuProfiles.builtIn("jancar-jac-v1")).volume(10, 40))
    }

    @Test
    fun otherProtocolsKeepTheirHandshake() {
        val jac = McuProfiles.protocolFor(McuProfiles.builtIn("jancar-jac-v1"))
        assertEquals(jac.pcReady(), jac.resumeReady())
        assertNull(jac.reply(McuFrame.of(0x01, 0x24)))
        assertFalse(jac.endsHandshake(McuFrame.of(0x02, 0x10, 0x00)))
    }

    @Test
    fun tsFramesAsLibts50xhw() {
        // 23 43 03 01 02 03, XOR of 43 03 01 02 03 = 40.
        val bytes = ts.encode(McuFrame.of(0x43, 0x01, 0x02, 0x03))
        assertArrayEquals(hex("23 43 03 01 02 03 40"), bytes)
        // Noise before the frame, then the frame with a wrong checksum, then the good one.
        val (frames, errors) = parse(ts, hex("00 11") + hex("23 43 03 01 02 03 41") + bytes)
        assertEquals(listOf(McuFrame.of(0x43, 0x01, 0x02, 0x03)), frames)
        assertEquals(1, errors)
    }

    @Test
    fun newFrameOptionsSurviveJson() {
        for (p in listOf(McuProfiles.builtIn("qf-uis7862"), McuProfiles.builtIn("ts-junsun"))) {
            val back = McuProfiles.fromJson(McuProfiles.toJson(p))
            assertEquals(p.frame, back.frame)
            assertArrayEquals(
                McuProfiles.protocolFor(p).encode(McuFrame.of(0x40, 1, 2)),
                McuProfiles.protocolFor(back).encode(McuFrame.of(0x40, 1, 2)),
            )
        }
    }

    @Test(expected = ProfileException::class)
    fun txHeaderMustMatchTheHeaderSize() {
        val json = McuProfiles.toJson(McuProfiles.builtIn("qf-uis7862")).replace("\"txHeader\": \"FF FD FE\"", "\"txHeader\": \"FF FD\"")
        McuProfiles.fromJson(json)
    }

    @Test
    fun fixedBytesSurviveJsonButCannotOverwriteTheCommand() {
        val q = McuProfiles.builtIn("qf-uis7862")
        val withFixed = q.copy(frame = q.frame.copy(cmdOffset = 5, fixed = mapOf(4 to 0x01)))
        assertEquals(withFixed.frame, McuProfiles.fromJson(McuProfiles.toJson(withFixed)).frame)
        val json = McuProfiles.toJson(withFixed).replace("\"4\": \"01\"", "\"5\": \"01\"")
        try {
            McuProfiles.fromJson(json)
            fail("fixed byte on the command accepted")
        } catch (_: ProfileException) {
        }
    }
}
