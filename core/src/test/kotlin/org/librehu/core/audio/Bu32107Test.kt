package org.librehu.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Bu32107Test {
    private val writes = mutableListOf<Pair<Int, List<Int>>>()
    private val chip =
        Bu32107({ address, data ->
            writes += address to data.map { it.toInt() and 0xFF }
            true
        }, sleep = {})

    private fun reg(address: Int) = chip.shadow[address]

    @Test
    fun datasheetExamples() {
        // "DVol(Att)=-23.5dB, Send data(hex)=6F", "DVol(Boost)=36dB, Send data=38", "Fader Volume=-39dB, 47 (+ bit 7)".
        assertEquals(0x6F, Bu32107.dvolAtt(-23.5))
        assertEquals(0x38, Bu32107.dvolBoost(36))
        assertEquals(0x80 or 0x47, Bu32107.fader(-39))
        // "AVol=-23dB, Send data(hex)=37" (+ bit 7), "Time Alignment Time=2.5ms, Send data(hex)=78".
        assertEquals(0x80 or 0x37, Bu32107.avol(-23))
        assertEquals(0x78, Bu32107.delayData(25))
        // Ends of the ranges: 0 dB, -95.5 dB, -inf.
        assertEquals(0x40, Bu32107.dvolAtt(0.0))
        assertEquals(0xFF, Bu32107.dvolAtt(-95.5))
        assertEquals(0x00, Bu32107.dvolAtt(Double.NEGATIVE_INFINITY))
        assertEquals(0xA0, Bu32107.fader(0))
        assertEquals(0xEF, Bu32107.fader(-79))
        assertEquals(0x80, Bu32107.fader(-80))
        // 21.3 ms × 48 = 1022 (3FFh would be 21.31 ms).
        assertEquals(1022, Bu32107.delayData(Bu32107.DELAY_MAX_TENTHS))
    }

    @Test
    fun initFollowsTheDatasheetOrder() {
        assertTrue(chip.init())
        // Reset first, RAM clear set then released, faders last and muted.
        assertEquals(Bu32107.SYSTEM_RESET to listOf(0x81), writes.first())
        val setup1 = writes.filter { it.first == 0x0001 }.map { it.second.first() }
        assertEquals(listOf(0xCC, 0x0C), setup1)
        assertEquals(Bu32107.FADER, writes.last().first)
        assertEquals(List(6) { 0x80 }, writes.last().second)
        assertTrue(chip.isMuted)
        // Values the datasheet imposes (Test A..F) and the board's routing (Android on Digital Input1 → DSP).
        assertEquals(listOf(0x00, 0xC0, 0x00, 0xC0, 0x34, 0x05), (0x001D..0x0022).map { reg(it) })
        assertEquals(0x08, reg(0x0202))
        assertEquals(0x80, reg(Bu32107.DSP_SELECTOR1))
        // Table mode everywhere: no "Direct Coef Set" bit, no coefficient address written.
        assertEquals(0, (reg(0x0703) ?: 0) and 0x80)
        assertTrue(writes.none { it.first in 0x1000..0x14FF })
    }

    @Test
    fun volumeMuteAndSpeakers() {
        chip.init()
        chip.setVolume(40, 0)
        assertEquals(0x40, reg(Bu32107.DVOL_ATT))
        chip.setVolume(0, 0)
        assertEquals(0x00, reg(Bu32107.DVOL_ATT + 5))
        chip.setBalanceFade(30, 30, intArrayOf(-3, 0, 4, 0))
        chip.setMute(false)
        assertEquals(Bu32107.fader(-3), reg(Bu32107.FADER))
        assertEquals(0xA0, reg(Bu32107.FADER + 1))
        // A speaker raised above 0 dB: fader at 0 dB, the rest by its digital boost.
        assertEquals(0xA0, reg(Bu32107.FADER + 2))
        assertEquals(Bu32107.dvolBoost(4), reg(Bu32107.DVOL_BOOST + 2))
        chip.setMute(true)
        assertEquals(List(6) { 0x80 }, (0..5).map { reg(Bu32107.FADER + it) })
    }

    @Test
    fun subwooferOnSlAndSr() {
        chip.init()
        chip.setMute(false)
        chip.setSubwoofer(true, 12, SubConfig(phase180 = true))
        // Level 12 = +7 dB: faders at 0 dB, +7 dB of boost; low-pass phase 180°.
        assertEquals(0xA0, reg(Bu32107.FADER + 4))
        assertEquals(0xA0, reg(Bu32107.FADER + 5))
        assertEquals(Bu32107.dvolBoost(7), reg(Bu32107.DVOL_BOOST + 4))
        assertEquals(0x40, (reg(0x0707) ?: 0) and 0x40)
        chip.setSubwoofer(false, 12, SubConfig())
        assertEquals(0x80, reg(Bu32107.FADER + 4))
    }

    @Test
    fun auxAndMixing() {
        chip.init()
        chip.selectAux()
        assertEquals(0x04, reg(Bu32107.ANALOG_INPUT))
        assertEquals(5, reg(Bu32107.INPUT_GAIN))
        assertEquals(0x00, reg(Bu32107.DSP_SELECTOR1))
        chip.setMixing(40, 0)
        assertEquals(0x80, reg(0x0202))
        assertEquals(0xA0, reg(0x010A))
        chip.selectAndroid(0)
        chip.setMixing(null, 0)
        assertEquals(0x08, reg(0x0202))
        assertEquals(0x80, reg(0x010A))
    }

    @Test
    fun eqToneAndFilters() {
        chip.init()
        chip.applySettings(
            Bu32107Settings(
                eqFront = listOf(24, -2) + List(11) { 0 },
                eqNarrow = true,
                hpfFront = 80,
                hpfFrontSteep = true,
                subLpf = 63,
                p2BassFrontDb = 6,
                p2BassFrontHz = 86,
                delays = listOf(25, 0, 0, 0, 0),
            ),
        )
        // +24 dB: gain 12 steps, Q 4.7, front and rear together; -2 dB: cut bit.
        assertEquals(0x4C, reg(Bu32107.EQ_FRONT))
        assertEquals(0x51, reg(Bu32107.EQ_FRONT + 1))
        // High-pass at 80 Hz: Direct Coef Set (0703h bit 7), Jancar's way.
        assertEquals(0x80, reg(0x0703))
        assertEquals(0x80 or (3 shl 4) or 6, reg(0x0705))
        assertEquals(0x10 or 5, reg(0x0707))
        assertEquals(0x78, reg(0x0401))
        chip.setToneDb(-12, 0, 6)
        // Bass -12 dB at 100 Hz (index 2): cut, 6 steps, common bit.
        assertEquals(0x40 or (2 shl 4) or 0x08 or 6, reg(Bu32107.TONE_FRONT))
    }

    @Test
    fun separateRearEqWritesRearRegisters() {
        chip.init()
        chip.applySettings(Bu32107Settings(eqRearSame = false, eqRear = List(13) { 4 }))
        assertEquals(0, (reg(Bu32107.EQ_FRONT) ?: 0) and 0x40)
        assertEquals(0x22, reg(Bu32107.EQ_REAR))
    }

    /** Gain in dB of a biquad in the chip's order (y = b0x + b1x1 + b2x2 + a1y1 + a2y2) at [f] Hz, 48 kHz. */
    private fun gainDb(
        c: DoubleArray,
        f: Double,
    ): Double {
        val w = 2 * Math.PI * f / 48000
        // z^-1 = cos w - j sin w, z^-2 = cos 2w - j sin 2w.
        val nr = c[0] + c[1] * Math.cos(w) + c[2] * Math.cos(2 * w)
        val ni = -c[1] * Math.sin(w) - c[2] * Math.sin(2 * w)
        val dr = 1 - c[3] * Math.cos(w) - c[4] * Math.cos(2 * w)
        val di = c[3] * Math.sin(w) + c[4] * Math.sin(2 * w)
        return 10 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di))
    }

    @Test
    fun jancarCoefficients() {
        // Peaking +6 dB at 1 kHz: +6 dB at 1 kHz, flat far away.
        val eq = Bu32107.eqCoefficients(1000, 2.0, 6.0)
        assertEquals(6.0, gainDb(eq, 1000.0), 0.01)
        assertEquals(0.0, gainDb(eq, 20.0), 0.05)
        // High-pass 80 Hz Q 0.707: -3 dB at 80 Hz, flat at 1 kHz.
        val hpf = Bu32107.hpfCoefficients(80, 0.7071)
        assertEquals(-3.0, gainDb(hpf, 80.0), 0.05)
        assertEquals(0.0, gainDb(hpf, 2000.0), 0.01)
        // S4.27: 1.0 = 0800 0000h, Jancar's table entry 0 of Coef_Hpf_Array starts 0.99987.
        assertEquals(0x08000000, Bu32107.s427(1.0))
        assertEquals(-0x08000000, Bu32107.s427(-1.0))
    }

    @Test
    fun parametricEqWritesEveryBiquad() {
        chip.init()
        writes.clear()
        chip.applySettings(Bu32107Settings(eqParametric = true, eq16 = false, peqFreq = Bu32107.PEQ13_HZ.toList() + listOf(0, 0, 0)))
        // All 16 band registers in Direct Coef Set, front and rear together.
        assertEquals(List(16) { 0xC0 }, (0x0610..0x061F).map { reg(it) })
        val coefWrites = writes.filter { it.first == Bu32107.COEF_EQ }
        assertEquals(16, coefWrites.size)
        assertTrue(coefWrites.all { it.second.size == 21 })
        // The 3 tone filters unused in 13-band mode: flat (b0 = 1.0 = 08000000h).
        val toneA = coefWrites.first { it.second[0] == 0x2D }.second
        assertEquals(listOf(0x08, 0, 0, 0), toneA.subList(1, 5))
        // Back to the graphic EQ: bands common first, then table bytes.
        chip.applySettings(Bu32107Settings())
        assertEquals(0, (reg(0x0610) ?: 0) and 0x80)
    }

    @Test
    fun surroundAndSpectrum() {
        val reads = mutableListOf<ByteArray>()
        val spectrumChip =
            Bu32107({ address, data ->
                writes += address to data.map { it.toInt() and 0xFF }
                true
            }, sleep = {}, reader = { cmd, n ->
                reads += cmd
                ByteArray(n) { if (it == 0) 0x40 else 0 }
            })
        spectrumChip.init()
        spectrumChip.applySettings(Bu32107Settings(surround = true, surroundDb = 6))
        assertEquals(0x80, spectrumChip.shadow[0x0709])
        val levels = spectrumChip.readSpectrum()!!
        assertEquals(16, levels.size)
        assertEquals(500, levels[0])
        assertEquals(listOf(0xD0, 0x00, 0xA0, 0x00), reads.last().map { it.toInt() and 0xFF })
    }

    @Test
    fun spdifOutput() {
        chip.init()
        // Jancar's: Output1 on C-1, S/PDIF 24 bits, copyright, no emphasis, Level II, category 0, front pair.
        assertEquals(listOf(0x03, 0x0C, 0x00, 0x00), listOf(reg(0x0201), reg(0x0013), reg(0x0014), reg(0x0015)))
        chip.applySettings(
            Bu32107Settings(spdifSource = 1, spdifBits = 16, spdifCopyPermitted = true, spdifEmphasis = true, spdifClock = 2, spdifCategory = 0x01),
        )
        assertEquals(0x0E, reg(0x0013))
        assertEquals(0x23, reg(0x0014))
        assertEquals(0x01, reg(0x0015))
        assertEquals(0x01, reg(0x0207))
        chip.applySettings(Bu32107Settings(spdifOn = false))
        assertEquals(0x00, reg(0x0201))
    }

    @Test
    fun settingsRoundTrip() {
        val s =
            Bu32107Settings(
                eqFront = List(13) { 2 * (it - 6) }, hpfRear = 100, delays = listOf(1, 2, 3, 4, 213), eqParametric = true,
                peqGain = List(16) { it - 8 }, peqQ = List(16) { 10 + it }, surround = true, surroundDb = -4,
                spdifOn = false, spdifSource = 2, spdifBits = 20, spdifCategory = 0x19,
            )
        assertEquals(s.normalized(), Bu32107Settings.decode(s.encode()))
        assertEquals(Bu32107Settings(), Bu32107Settings.decode("garbage"))
    }
}
