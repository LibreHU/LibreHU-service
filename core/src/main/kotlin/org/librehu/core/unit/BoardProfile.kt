package org.librehu.core.unit

import java.io.File

/** Sound processor of a Jancar board (UJC201 / AC8257, JCAC10003 / AC8227L). */
enum class AudioChip(
    val label: String,
) {
    BD37534("ROHM BD37534"),
    BU32107("ROHM BU32107"),
    AK7604("AKM AK7604"),

    /** AC8227L boards only (961 range « ASP » option), see [BoardProfiles.forAc8227l]. */
    TM2313("Titan Micro TM2313"),
}

/**
 * Audio wiring of one UJC201 (Autochips AC8257) board, as Jancar's ivi-services sets it for that board
 * (`Platform.identifyBoardTypeAC8257` and the `Platform_*` classes of `com.jancar.services.platform.AC8257`, ivi-services
 * 3.0.0 of firmware UJC201-V1.1.68R1-260729, disassembled 23/11/2026).
 *
 * Inputs are the sound processor's physical inputs; gains in dB are ivi-services' `initAudioInputChannelGain` values for
 * them; [subBaseDb] its `setSubWooferBaseValue`; [iviConfigSection] the section of `/jancar/config/ivi-config.ini` it
 * reads the per-source pre-volumes from.
 */
data class BoardProfile(
    /** Board id as the kernel shows it (`A0_AN`...), null when unknown. */
    val boardId: String?,
    /** ivi-services class for this board (for diagnostics). */
    val platform: String,
    /** Null when ivi-services has no platform for this id (A1 boards with a 4th character B). */
    val chip: AudioChip?,
    val i2cBus: Int,
    val resetGpio: Int,
    val androidInput: Int,
    val radioInput: Int,
    val auxInput: Int,
    val avInput: Int,
    val androidGainDb: Int,
    val radioGainDb: Int,
    val auxGainDb: Int,
    val avGainDb: Int,
    val subBaseDb: Int?,
    val iviConfigSection: String?,
    /** Tuner from the 5th character: "T", "W" or null (no tuner chip, MediaTek FM). */
    val tuner: String?,
    /** False when the service knows the chip but does not drive it on this board (AC8227L BU32107 and AK7604). */
    val driven: Boolean = chip != null,
) {
    /** The board id was read and is in the kernel's table (else defaults of the most common board). */
    val known: Boolean get() = boardId != null
}

object BoardProfiles {
    /** Node of the kernel (stock kernel, LibreHU kernel since 23/11/2026) with the board id, "NULL" when unknown. */
    const val BOARD_ID_NODE = "/sys/devices/virtual/mtk-adc-cali/mtk-adc-cali/jancar_board_id"

    /** Raw AUXADC values of the two board id channels ("ch2 ch3"), for a board missing from the kernel's table. */
    const val BOARD_ADC_NODE = "/sys/devices/virtual/mtk-adc-cali/mtk-adc-cali/jancar_board_adc"

    private const val BASE_BUS = 6
    private const val BASE_RESET_GPIO = 168

    private fun bd37534(
        id: String?,
        platform: String,
        androidGain: Int,
        radioGain: Int,
        subBase: Int,
        section: String,
    ) = BoardProfile(
        boardId = id,
        platform = platform,
        chip = AudioChip.BD37534,
        i2cBus = BASE_BUS,
        resetGpio = BASE_RESET_GPIO,
        androidInput = 11,
        radioInput = 3,
        auxInput = 0,
        avInput = 0,
        androidGainDb = androidGain,
        radioGainDb = radioGain,
        auxGainDb = 5,
        avGainDb = 5,
        subBaseDb = subBase,
        iviConfigSection = section,
        tuner = tuner(id),
    )

    private fun bu32107(
        id: String?,
        platform: String,
    ) = BoardProfile(
        boardId = id,
        platform = platform,
        chip = AudioChip.BU32107,
        i2cBus = BASE_BUS,
        resetGpio = BASE_RESET_GPIO,
        androidInput = 16,
        radioInput = 3,
        auxInput = 4,
        avInput = 4,
        androidGainDb = 0,
        radioGainDb = 11,
        auxGainDb = 5,
        avGainDb = 5,
        subBaseDb = -18,
        iviConfigSection = "Audio_A1",
        tuner = tuner(id),
    )

    private fun ak7604(id: String?) =
        BoardProfile(
            boardId = id,
            platform = "Platform_AutoChips_8257A1_Ak7604",
            chip = AudioChip.AK7604,
            i2cBus = 5,
            resetGpio = 14,
            androidInput = 16,
            radioInput = 6,
            auxInput = 1,
            avInput = 1,
            androidGainDb = 3,
            radioGainDb = 4,
            auxGainDb = -2,
            avGainDb = -2,
            subBaseDb = null,
            iviConfigSection = "Audio_A1",
            tuner = tuner(id),
        )

    /** Sound processor bus of the AC8227L boards: `/dev/i2c-3` (the AK7604 alone sits on bus 1). */
    const val AC8227L_BUS = 3

    /**
     * AC8227L board with a TM2313. Inputs default to those of Jancar's `Platform_AutoChips_8227l_8229B`: Android 0,
     * AUX and AV 2. Jancar's `[Audio_D1_2313]` pre-volumes are not used.
     */
    fun tm2313(
        bus: Int = AC8227L_BUS,
        androidInput: Int? = null,
        auxInput: Int? = null,
        radioInput: Int? = null,
        id: String? = null,
        platform: String = "AC8227L TM2313 (MCU profile)",
    ) = BoardProfile(
        boardId = id,
        platform = platform,
        chip = AudioChip.TM2313,
        i2cBus = bus,
        resetGpio = -1,
        androidInput = androidInput ?: 0,
        radioInput = radioInput ?: androidInput ?: 0,
        auxInput = auxInput ?: 2,
        avInput = auxInput ?: 2,
        androidGainDb = 0,
        radioGainDb = 0,
        auxGainDb = 0,
        avGainDb = 0,
        subBaseDb = null,
        iviConfigSection = "Audio_D1_2313",
        tuner = tuner(id),
    )

    private fun ac8227lBd37534(
        id: String,
        platform: String,
        auxInput: Int,
        avInput: Int,
        gains: IntArray,
        subBase: Int?,
        section: String?,
    ) = bd37534(id, platform, gains[0], gains[1], 0, "").copy(
        i2cBus = AC8227L_BUS,
        resetGpio = -1,
        auxInput = auxInput,
        avInput = avInput,
        auxGainDb = gains[2],
        avGainDb = gains[3],
        subBaseDb = subBase,
        iviConfigSection = section,
    )

    /**
     * Profile of a JCAC10003 (AC8227L) board, with the rule of the stock ivi-services (`Platform.identifyBoardType` and
     * the `Platform_AutoChips_8227l_*` classes, ivi-services 3.0.0 of firmware JCAC10003 V1.1.21R7, disassembled
     * 24/12/2026). These boards exist with four sound processors or none, and share the MCU port (`/dev/ttyMT1`) and
     * the amplifier mute pin (GPIO 26). By the first two characters of the board id:
     * - E0 (4th character E: BU32107, F: AK7604), E1, D1, AA: BD37534;
     * - D0, 30, M1 to M4: TM2313;
     * - anything else, an unreadable id included: the TM2313 when it answers on the bus ([tm2313Answers], asked only
     *   then), else no sound processor (the SoC's own output).
     *
     * The BU32107 and the AK7604 are recognised but not driven here: their power and reset pins on these boards are
     * not sure. D1 gains are those of the boards with an NXP tuner, the lower ones.
     */
    fun forAc8227l(
        raw: String?,
        tm2313Answers: () -> Boolean,
    ): BoardProfile {
        val id = raw?.trim()?.takeIf { it.length >= 4 && it != "NULL" && it != "00_NULL" }
        val cls = "Platform_AutoChips_8227l_"
        return when (id?.substring(0, 2)) {
            "E0" ->
                when (id[3]) {
                    'E' -> bu32107(id, cls + "8229E0_BU32107").copy(i2cBus = AC8227L_BUS, resetGpio = -1, iviConfigSection = "Audio_E0", driven = false)
                    'F' -> ak7604(id).copy(platform = cls + "8229E0_AK7604", i2cBus = 1, resetGpio = -1, iviConfigSection = "Audio_E0", driven = false)
                    else -> ac8227lBd37534(id, cls + "8229E", 0, 0, intArrayOf(3, 8, 3, 3), -5, "Audio_E0")
                }
            "E1" -> ac8227lBd37534(id, cls + "8229E1", 1, 0, IntArray(4), null, null)
            "D1" -> ac8227lBd37534(id, cls + "8229D1", 0, 1, intArrayOf(5, 4, 8, 8), -5, "Audio_D1_NXP")
            "AA" -> ac8227lBd37534(id, cls + "BaiHangXin4745", 0, 1, intArrayOf(6, 12, 6, 6), null, null)
            "D0" -> tm2313(radioInput = 1, id = id, platform = cls + "8229D")
            "30" -> tm2313(radioInput = 1, id = id, platform = cls + "8230").copy(iviConfigSection = "Audio8230")
            "M1", "M2", "M3", "M4" -> tm2313(id = id, platform = cls + "M17")
            else ->
                if (tm2313Answers()) {
                    tm2313(id = id, platform = cls + "8229B")
                } else {
                    tm2313(id = id, platform = cls + "8229").copy(chip = null, iviConfigSection = null, driven = false)
                }
        }
    }

    private fun tuner(id: String?): String? =
        when (id?.getOrNull(4)) {
            'T' -> "T"
            'W' -> "W"
            else -> null
        }

    /**
     * Profile of a board id, with ivi-services' rule: by the first two characters (A0, A1, B0, C0, C1, D0) and the
     * 4th (sound processor): A1 + A -> BD37534 (A1 gains), A1 + B -> none, A1 + other -> AK7604; D0 + A -> BD37534,
     * D0 + other -> BU32107; any other + A -> BD37534, + other -> BU32107. Unknown or unreadable id: the A0_AN
     * profile (BD37534), what LibreHU assumed before the kernel gave the id.
     */
    fun forBoardId(raw: String?): BoardProfile {
        val id = raw?.trim()?.takeIf { it.length >= 4 && it != "NULL" }
        if (id == null) return bd37534(null, "Platform_AutoChips_8257_37534", 4, 2, -10, "Audio_A0_AN")
        val prefix = id.substring(0, 2)
        val chip = id[3]
        return when (prefix) {
            "A1" ->
                when (chip) {
                    'A' -> bd37534(id, "Platform_AutoChips_8257A1_37534", 5, 13, -5, "Audio_A1")
                    'B' -> bd37534(id, "none", 4, 2, -10, "Audio_A0_AN").copy(chip = null, driven = false)
                    else -> ak7604(id)
                }
            "D0" ->
                if (chip == 'A') {
                    bd37534(id, "Platform_Ac8257D_37534", 4, 2, -10, "Audio_A0_AN")
                } else {
                    bu32107(id, "Platform_Ac8257D_32107")
                }
            else ->
                if (chip == 'A') {
                    bd37534(id, "Platform_AutoChips_8257_37534", 4, 2, -10, "Audio_A0_AN")
                } else {
                    bu32107(id, "Platform_AutoChips_8257_32107")
                }
        }
    }

    /** Board id from the kernel, null when the node is missing (older kernel) or says NULL. */
    fun readBoardId(node: File = File(BOARD_ID_NODE)): String? =
        runCatching { node.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() && it != "NULL" }

    /** Raw values of the two board id channels, null when unreadable. */
    fun readBoardAdc(node: File = File(BOARD_ADC_NODE)): String? = runCatching { node.readText().trim() }.getOrNull()

    /**
     * A head unit whose MCU profile names no sound processor (other makers): nothing to drive. Without it, the defaults
     * of the Jancar boards made the volume keys turn a chip that is not there instead of Android's volume.
     */
    val NONE: BoardProfile = forBoardId(null).copy(platform = "none", chip = null, iviConfigSection = null, driven = false)

    fun current(): BoardProfile = forBoardId(readBoardId())
}
