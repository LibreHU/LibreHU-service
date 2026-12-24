package org.librehu.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Tm2313Test {
    private val writes = mutableListOf<Int>()
    private val chip =
        Tm2313({ v ->
            writes += v
            true
        }, androidInput = 0, auxInput = 2)

    @Test
    fun datasheetExamples() {
        // « 音量衰减 45db,则用 00100100 » : volume -45 dB = 0x24.
        assertEquals(0x24, Tm2313.volumeCode(-45))
        // « 前扬声器的右声道衰减 25db,则用 10110100 » : RF -25 dB = 0xB4.
        assertEquals(0xB4, Tm2313.SPEAKER_PREFIX[1] or Tm2313.speakerCode(-25))
        // « 选择立体声道 2 输入 7.5db 的增益,且将响度开启,则用 01001001 ».
        assertEquals(0x49, Tm2313.switchByte(input = 1, gainCode = Tm2313.gainCode(8), loudness = true))
        // « 低音输出增益为 -10db,则用 01100010 ».
        assertEquals(0x62, Tm2313.BASS or Tm2313.toneCode(-10))
    }

    @Test
    fun toneTable() {
        val expected = mapOf(-14 to 0, -12 to 1, -2 to 6, 0 to 7, 2 to 14, 4 to 13, 12 to 9, 14 to 8)
        for ((db, code) in expected) assertEquals("$db dB", code, Tm2313.toneCode(db))
        assertEquals(0, Tm2313.toneCode(-30)) // clamped
        assertEquals(8, Tm2313.toneCode(30))
    }

    @Test
    fun gainAndSpeakerCodes() {
        assertEquals(3, Tm2313.gainCode(0))
        assertEquals(2, Tm2313.gainCode(4))
        assertEquals(1, Tm2313.gainCode(8))
        assertEquals(0, Tm2313.gainCode(20)) // +11.25 dB at most
        assertEquals(0, Tm2313.speakerCode(1)) // no gain on the speaker outputs
        assertEquals(30, Tm2313.speakerCode(-37))
        assertEquals(Tm2313.SPEAKER_MUTE, Tm2313.speakerCode(-40))
        assertEquals(63, Tm2313.volumeCode(-200))
        assertEquals(0, Tm2313.volumeCode(5))
    }

    @Test
    fun initLeavesEverythingMutedAndFlat() {
        assertTrue(chip.init())
        assertEquals(listOf(0x3F, 0x9F, 0xBF, 0xDF, 0xFF, 0x67, 0x77, 0x5C), writes)
        assertTrue(chip.isMuted)
    }

    @Test
    fun volumeWalksOneCodeAtATime() {
        chip.init()
        chip.setVolume(Bd37534.MAX_VOLUME) // top step = 0 dB here
        writes.clear()
        chip.setMute(false)
        // Speakers back first (centre balance: 0 dB on each), then the volume walked from 63 down to 0.
        assertEquals(listOf(0x80, 0xA0, 0xC0, 0xE0), writes.take(4))
        assertEquals((62 downTo 0).toList(), writes.drop(4))
        assertFalse(chip.isMuted)
        writes.clear()
        chip.setVolume(Bd37534.MAX_VOLUME - 1) // curve 4 dB, so -1 dB here: code 1
        assertEquals(listOf(1), writes)
    }

    @Test
    fun muteWalksDownThenMutesSpeakers() {
        chip.init()
        chip.setVolume(Bd37534.MAX_VOLUME)
        chip.setMute(false)
        writes.clear()
        chip.setMute(true)
        assertEquals((1..63).toList(), writes.take(63))
        assertEquals(listOf(0x9F, 0xBF, 0xDF, 0xFF), writes.drop(63))
        // While muted, volume and balance are kept for later and nothing reaches the chip.
        writes.clear()
        chip.setVolume(10)
        chip.setBalanceFade(0, 30)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun sourcesAndLoudness() {
        chip.init()
        writes.clear()
        chip.selectAux()
        chip.setLoudness(10, 800, 1)
        chip.selectAndroid(4)
        assertEquals(listOf(0x5E, 0x5A, 0x50 or 0x00), writes)
    }

    @Test
    fun balanceUsesTheSharedFaderTable() {
        chip.init()
        chip.setMute(false)
        writes.clear()
        chip.setBalanceFade(0, 30) // full left: right speakers cut
        assertEquals(listOf(0x80, 0xBF, 0xC0, 0xFF), writes)
    }

    @Test
    fun unsupportedSettingsAreIgnored() {
        chip.init()
        writes.clear()
        assertTrue(chip.setMixing(20))
        assertTrue(chip.setSubwoofer(true, 10, SubConfig()))
        assertTrue(chip.setToneSetup(ToneSetup()))
        assertTrue(writes.isEmpty())
    }
}
