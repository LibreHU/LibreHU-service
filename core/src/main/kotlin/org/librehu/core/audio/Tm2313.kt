package org.librehu.core.audio

import kotlin.math.roundToInt

/** Sends one data byte to an I2C chip that has no register address (one command per byte). False on bus error. */
fun interface ByteWriter {
    fun write(value: Int): Boolean
}

/**
 * Driver for the Titan Micro TM2313 sound processor (PT2313 / TDA7313 compatible), the « ASP » option of Jancar's
 * AC8227L boards (961 range). Jancar's ivi-services opens it on `/dev/i2c-3`; the `jancar_audio@44` node of the stock
 * device tree, on another bus, is not what it uses.
 *
 * Sources:
 * - Titan Micro datasheet « 数字控制音频处理电路 TM2313 » V2.4: chip address 88h (7-bit 0x44, R/W = 0), one command
 *   byte per function, 3 stereo inputs (the 4th code has no pins), input gain +11.25 / +7.5 / +3.75 / 0 dB, volume
 *   0..-78.75 dB in 1.25 dB steps, speakers 0..-37.5 dB in 1.25 dB steps plus mute, bass and treble ±14 dB in 2 dB
 *   steps, loudness on / off (the curve comes from external parts). No middle band, no subwoofer, no mixing input.
 * - Jancar's `AudioTM2313` class in `libJanCarIVI.so` (ivi-services, disassembled 06/12/2026): one byte per I2C write
 *   at address 0x44; volume changes walk every step from the old to the new code (`stepDb`); soft mute = volume walked
 *   to 63; speaker byte = prefix | (30 - level), level 0 = mute code 31; input byte = 0x40 | gain << 3 | loudness off
 *   bit 2 | input; bass / treble codes from the datasheet table.
 *
 * The chip is write-only: [shadow] is the only record of what was sent.
 */
class Tm2313(
    private val io: ByteWriter,
    /** Input (0..2 = stereo 1..3) of the SoC's audio, 0 on every AC8227L board of ivi-services. */
    val androidInput: Int = 0,
    /** Input (0..2) of the AUX / AV jack, 2 on every AC8227L board of ivi-services. */
    val auxInput: Int = 2,
    /** Gain of the AUX input, dB (rounded to the chip's 3.75 dB steps). */
    val auxGainDb: Int = 0,
) : SoundProcessor {
    override val chip = "TM2313"

    /** Last byte sent per function ([F_VOLUME], [F_LF]...), -1 before the first write. */
    val shadow = IntArray(F_COUNT) { -1 }

    private var muted = true
    private var input = androidInput
    private var gainCode = GAIN_0DB
    private var loudnessOn = false

    /** Volume code now in the chip (0 = 0 dB .. 63 = -78.75 dB) and the one asked for while muted. */
    private var volumeCode = VOLUME_MIN_CODE
    private var targetVolume = VOLUME_MIN_CODE
    private val speakers = IntArray(4) // attenuation codes FL, FR, RL, RR (0..30, 31 = mute)

    /** Power-on state: volume at its minimum, speakers muted, tone flat, Android input at 0 dB, loudness off. */
    override fun init(): Boolean {
        muted = true
        var ok = w(F_VOLUME, VOLUME_MIN_CODE)
        volumeCode = VOLUME_MIN_CODE
        for (i in 0..3) ok = w(F_LF + i, SPEAKER_PREFIX[i] or SPEAKER_MUTE) && ok
        ok = setToneDb(0, 0, 0) && ok
        input = androidInput.coerceIn(0, 2)
        gainCode = GAIN_0DB
        loudnessOn = false
        ok = writeSwitch() && ok
        return ok
    }

    override val isMuted: Boolean get() = muted

    /**
     * Mute: volume walked down to its minimum (Jancar's soft mute), then the four speaker outputs set to their mute
     * code. Unmute: speakers back to their levels, then the volume walked up to the asked value.
     */
    override fun setMute(on: Boolean): Boolean {
        if (on) {
            muted = true
            var ok = walkVolume(VOLUME_MIN_CODE)
            for (i in 0..3) ok = w(F_LF + i, SPEAKER_PREFIX[i] or SPEAKER_MUTE) && ok
            return ok
        }
        muted = false
        var ok = writeSpeakers()
        ok = walkVolume(targetVolume) && ok
        return ok
    }

    override fun selectAndroid(gainDb: Int): Boolean {
        input = androidInput.coerceIn(0, 2)
        gainCode = gainCode(gainDb)
        return writeSwitch()
    }

    override fun selectAux(): Boolean {
        input = auxInput.coerceIn(0, 2)
        gainCode = gainCode(auxGainDb)
        return writeSwitch()
    }

    override fun setInputGain(gainDb: Int): Boolean {
        gainCode = gainCode(gainDb)
        return writeSwitch()
    }

    /**
     * Volume step of [Bd37534.VOLUME_CURVE] plus [offsetDb], moved down by the curve's top (+5 dB) because this chip
     * only attenuates: the top step is 0 dB here. Changes walk one code at a time, as Jancar's `stepDb`.
     */
    override fun setVolume(
        step: Int,
        offsetDb: Int,
    ): Boolean {
        val db = Bd37534.VOLUME_CURVE[step.coerceIn(0, Bd37534.MAX_VOLUME)] - CURVE_TOP_DB + offsetDb
        targetVolume = volumeCode(db)
        return if (muted) true else walkVolume(targetVolume)
    }

    /** No mixing input on this chip: Android over AUX is not possible, the call is ignored. */
    override fun setMixing(
        step: Int?,
        offsetDb: Int,
    ): Boolean = true

    /** Bass and treble, ±14 dB in 2 dB steps; the chip has no middle band. */
    override fun setToneDb(
        bassDb: Int,
        middleDb: Int,
        trebleDb: Int,
    ): Boolean = w(F_BASS, BASS or toneCode(bassDb)) and w(F_TREBLE, TREBLE or toneCode(trebleDb))

    /** Tone frequencies are fixed by the parts around the chip: ignored. */
    override fun setToneSetup(setup: ToneSetup): Boolean = true

    /**
     * Balance and fader (0..60, 30 = centre) with Jancar's BD37534 table ([Bd37534.speakerLevels]) plus each speaker's
     * trim, rounded to 1.25 dB; past -37.5 dB (or cut by balance / fader) the speaker is muted.
     */
    override fun setBalanceFade(
        balance: Int,
        fade: Int,
        trimsDb: IntArray,
    ): Boolean {
        val levels = Bd37534.speakerLevels(balance, fade)
        for (i in 0..3) {
            val trim = trimsDb.getOrElse(i) { 0 }.coerceIn(Bd37534.TRIM_MIN_DB, Bd37534.TRIM_MAX_DB)
            speakers[i] = if (levels[i] <= -79) SPEAKER_MUTE else speakerCode(levels[i] + trim)
        }
        return if (muted) true else writeSpeakers()
    }

    /** Loudness on when [gainDb] > 0 (the chip has one fixed curve), as Jancar's `setloudness(value != 0)`. */
    override fun setLoudness(
        gainDb: Int,
        freqHz: Int,
        hicut: Int,
    ): Boolean {
        loudnessOn = gainDb > 0
        return writeSwitch()
    }

    /** No subwoofer output on this chip: ignored. */
    override fun setSubwoofer(
        on: Boolean,
        level: Int,
        config: SubConfig,
    ): Boolean = true

    private fun writeSwitch() = w(F_SWITCH, switchByte(input, gainCode, loudnessOn))

    private fun writeSpeakers(): Boolean {
        var ok = true
        for (i in 0..3) ok = w(F_LF + i, SPEAKER_PREFIX[i] or speakers[i]) && ok
        return ok
    }

    /** Every code from the current volume to [code], one write each (no step jumps: no zipper noise). */
    private fun walkVolume(code: Int): Boolean {
        val to = code.coerceIn(0, VOLUME_MIN_CODE)
        var ok = true
        while (volumeCode != to) {
            val next = if (to > volumeCode) volumeCode + 1 else volumeCode - 1
            if (!w(F_VOLUME, next)) {
                ok = false
                break
            }
            volumeCode = next
        }
        if (shadow[F_VOLUME] < 0) ok = w(F_VOLUME, volumeCode) && ok
        return ok
    }

    private fun w(
        function: Int,
        value: Int,
    ): Boolean {
        val v = value and 0xFF
        val ok = io.write(v)
        if (ok) shadow[function] = v
        return ok
    }

    companion object {
        /** 7-bit I2C address (datasheet: 1000 1000, R/W = 0). */
        const val I2C_ADDRESS = 0x44

        const val F_VOLUME = 0
        const val F_LF = 1
        const val F_RF = 2
        const val F_LR = 3
        const val F_RR = 4
        const val F_SWITCH = 5
        const val F_BASS = 6
        const val F_TREBLE = 7
        const val F_COUNT = 8

        /** Command prefixes: speakers FL (LF), FR (RF), RL (LR), RR, then audio switch, bass, treble. */
        val SPEAKER_PREFIX = intArrayOf(0x80, 0xA0, 0xC0, 0xE0)
        const val SWITCH = 0x40
        const val BASS = 0x60
        const val TREBLE = 0x70

        const val VOLUME_MIN_CODE = 63

        /**
         * Byte sent to find out whether the chip answers: volume at its minimum, what [init] sends first anyway. The
         * chip cannot be read, so its acknowledge of a write is the only sign, as in ivi-services.
         */
        const val PROBE = VOLUME_MIN_CODE
        const val SPEAKER_MUTE = 0x1F
        const val SPEAKER_MAX_CODE = 30

        /** Gain codes (bits 4..3 of the switch byte): 0 = +11.25 dB, 1 = +7.5, 2 = +3.75, 3 = 0 dB. */
        const val GAIN_0DB = 3
        const val GAIN_MAX_DB = 11

        const val TONE_MAX_DB = 14

        /** Top of [Bd37534.VOLUME_CURVE] (dB), taken off so that the top step is this chip's 0 dB. */
        val CURVE_TOP_DB = Bd37534.VOLUME_CURVE.max()

        /** Volume code of an attenuation in dB (0 = 0 dB, 63 = -78.75 dB; gains above 0 dB clamp to 0 dB). */
        fun volumeCode(db: Int): Int = (-db / 1.25).roundToInt().coerceIn(0, VOLUME_MIN_CODE)

        /** Speaker code 0..30 (1.25 dB steps), mute code past -37.5 dB. */
        fun speakerCode(db: Int): Int {
            val c = (-db / 1.25).roundToInt().coerceAtLeast(0)
            return if (c > SPEAKER_MAX_CODE) SPEAKER_MUTE else c
        }

        /** Input gain code of a gain in dB, to the nearest of 0 / 3.75 / 7.5 / 11.25 dB. */
        fun gainCode(db: Int): Int = GAIN_0DB - (db.coerceIn(0, GAIN_MAX_DB) / 3.75).roundToInt().coerceIn(0, 3)

        /** Datasheet table: -14..0 dB = codes 0..7, +2..+14 dB = codes 14..8 (2 dB per step, odd values rounded towards 0). */
        fun toneCode(db: Int): Int {
            val g = db.coerceIn(-TONE_MAX_DB, TONE_MAX_DB) / 2 * 2
            return if (g <= 0) (g + TONE_MAX_DB) / 2 else 15 - g / 2
        }

        /** Audio switch byte: 010, gain bits 4..3, bit 2 = loudness OFF, input bits 1..0. */
        fun switchByte(
            input: Int,
            gainCode: Int,
            loudness: Boolean,
        ): Int = SWITCH or ((gainCode and 3) shl 3) or (if (loudness) 0 else 0x04) or (input and 3)
    }
}
