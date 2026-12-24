package org.librehu.core.mcu

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** What the length byte counts. */
enum class LengthCounts { DATA, CMD_DATA, FRAME, AFTER_LENGTH }

/** One-byte checksum over bytes [from] .. before the checksum, then `+ adjust`. */
enum class ChecksumType { NONE, SUM8, XOR8, TWOS8 }

data class FrameSpec(
    val header: List<Int>,
    val lengthOffset: Int,
    val lengthCounts: LengthCounts,
    val lengthAdd: Int = 0,
    val cmdOffset: Int,
    val checksum: ChecksumType,
    val checksumFrom: Int = 0,
    val checksumAdjust: Int = 0,
    val maxData: Int = 255,
    /**
     * Header the head unit writes, when the MCU's differs (QF: `FF FE FD` from the MCU, `FF FD FE` to it); same size as
     * [header], which is the one looked for in what the MCU sends. Null = the same both ways.
     */
    val txHeader: List<Int>? = null,
    /** Constant bytes between the header and the data, offset → value, written but not checked (QF: frame type 01 at 4). */
    val fixed: Map<Int, Int> = emptyMap(),
    /** Bytes after the checksum (QF: `FF`), written and checked. */
    val trailer: List<Int> = emptyList(),
    /** Size of the length field from [lengthOffset]: 1, or 2 read big-endian (FYT: `88 55 LEN_HI LEN_LO`). */
    val lengthBytes: Int = 1,
) {
    /** Last byte of the length field. */
    val lengthEnd: Int get() = lengthOffset + lengthBytes - 1

    /** Fixed bytes before the data: header, length and command. */
    val prefix: Int get() = maxOf(lengthEnd, cmdOffset) + 1
}

data class AckSpec(
    val cmd: Int,
    /** Data byte holding the acknowledged command. */
    val ackedByte: Int = 0,
    val needs: Set<Int> = emptySet(),
    val timeoutMs: Long = 500,
    val tries: Int = 5,
)

/** Signals a received frame can carry. */
enum class Signal { ACC, HANDBRAKE, HEADLIGHT, BACKLIGHT, REVERSE, VERSION, DATE, TIME, KEY, CAN }

/**
 * How frame [cmd] (whose data bytes match [match], index → value) gives [signal]. Booleans: data byte [byte] and
 * [mask] non zero (inverted by [invert]). VERSION: ASCII from [byte]. CAN: raw bytes from [byte]; with [byte] -1, a
 * copy of the whole frame as received, besides what the other inputs read from it (KSW: the car data are the MCU's
 * own frames, read by a car profile). KEY: channel at [byte], values after. DATE / TIME: data indexes in [fields]
 * (`year` or `yearHi` + `yearLo`, `month`, `day`; `hour`, `minute`, `second`).
 */
data class InputSpec(
    val signal: Signal,
    val cmd: Int,
    val match: Map<Int, Int> = emptyMap(),
    val byte: Int = 0,
    val mask: Int = 0xFF,
    val invert: Boolean = false,
    val fields: Map<String, Int> = emptyMap(),
)

/** Board wiring around the MCU: SoC GPIOs (null = not wired / not used) and audio processor. */
data class BoardSpec(
    val reverseGpio: Int? = null,
    val turnLeftGpio: Int? = null,
    val turnRightGpio: Int? = null,
    val backlightGpio: Int? = null,
    val ampMuteGpio: Int? = null,
    val antennaGpio: Int? = null,
    /** Output pulsed low to reset the USB hub (ivi-services `resetUsbHub()`, GPIO174 on the AC8257 boards). */
    val usbHubResetGpio: Int? = null,
    /**
     * [AUDIO_CHIPS] entry (`bd37534`, `tm2313`, or [AUDIO_AC8227L]: found by the service at each start) or null when the
     * audio processor is not driven by the service.
     */
    val audioChip: String? = null,
    val audioBus: Int = 6,
    val audioAddress: Int = 0x40,
    /** Chip input of the SoC's audio (TM2313: 0..2 = stereo 1..3); null = the driver's default. */
    val audioAndroidInput: Int? = null,
    /** Chip input of the AUX / AV jack (TM2313: 0..2); null = the driver's default. */
    val audioAuxInput: Int? = null,
) {
    companion object {
        /** Sound processors a profile can name; BD37534 boards with another chip are told apart by `jancar_board_id`. */
        val AUDIO_CHIPS = setOf("bd37534", "tm2313", "ac8227l")

        /** Chip, bus and inputs taken from the board id and the bus: [org.librehu.core.unit.BoardProfiles.forAc8227l]. */
        const val AUDIO_AC8227L = "ac8227l"
    }
}

/**
 * A head unit model's MCU protocol, stored as JSON ("librehu-mcu-profile", version 1) so that users can add other
 * head units without code: see docs/mcu-profiles.md. [outputs] are hex templates (`"08 01"`, first byte = command)
 * with placeholders `{yearHi} {yearLo} {month} {day} {hour} {minute} {second} {data}`; the clock ones work in the
 * date and the time outputs alike (KSW sets both in one frame).
 */
data class McuProfile(
    val id: String,
    val name: String,
    val description: String = "",
    val serial: SerialConfig,
    val frame: FrameSpec,
    val ack: AckSpec? = null,
    val inputs: List<InputSpec> = emptyList(),
    val outputs: Map<String, String> = emptyMap(),
    val board: BoardSpec = BoardSpec(),
    /** Period of the « beat » output (the MCU's heartbeat from the head unit, KSW: 68 08 00 every second); 0 = none. */
    val beatMs: Int = 0,
    /** Named frames (command, then data, as [outputs]) the MCU tab sends on demand: what the profile's MCU also does. */
    val commands: Map<String, String> = emptyMap(),
    /**
     * The maker's packages that hold the MCU port on the original firmware (QF `com.qf.framework`, FYT `com.syu.ms`):
     * while one is enabled the link waits, and LibreHU replaces them only on the user's request (see TakeoverGuard).
     */
    val vendorPackages: List<String> = emptyList(),
) {
    companion object {
        const val FORMAT = "librehu-mcu-profile"
        const val VERSION = 1
        val OUTPUT_KEYS =
            listOf(
                "pcReady",
                "muteOn",
                "muteOff",
                "ampOn",
                "ampOff",
                "antennaOn",
                "antennaOff",
                "date",
                "time",
                "can",
                "queryClock",
                "watchdogOff",
                "resetSoc",
                "sleepTimer",
                "beat",
                "volume",
            )
    }
}

class ProfileException(
    message: String,
) : Exception(message)

/** JSON reading / writing of [McuProfile]s, and the built-in profiles. */
object McuProfiles {
    private val json = Json { prettyPrint = true }

    const val FILE_EXTENSION = "json"

    /** Jancar JAC_V1, as a profile: the reference for writing others (the service uses [JacProtocol] for it). */
    val JANCAR_JAC_V1 =
        McuProfile(
            id = JacProtocol.id,
            name = JacProtocol.name,
            description = "Jancar UJC201 / AC8257 (board A0_AN), MCU HK32C030. Native implementation.",
            serial = JacProtocol.serial,
            frame =
                FrameSpec(
                    header = listOf(0xEE, 0xFA),
                    lengthOffset = 2,
                    lengthCounts = LengthCounts.CMD_DATA,
                    cmdOffset = 3,
                    checksum = ChecksumType.SUM8,
                    checksumFrom = 0,
                    maxData = JacFrame.MAX_DATA,
                ),
            ack = AckSpec(cmd = JacFrame.CMD_ACK, ackedByte = 0, needs = Mcu.NEEDS_ACK, timeoutMs = 500, tries = 5),
            inputs =
                listOf(
                    InputSpec(Signal.ACC, Mcu.CMD_ACC),
                    InputSpec(Signal.HANDBRAKE, Mcu.CMD_HANDBRAKE),
                    InputSpec(Signal.HEADLIGHT, Mcu.CMD_HEADLIGHT),
                    InputSpec(Signal.BACKLIGHT, Mcu.CMD_BACKLIGHT),
                    InputSpec(Signal.VERSION, Mcu.CMD_VERSION),
                    InputSpec(
                        Signal.DATE,
                        Mcu.CMD_DATE_TIME,
                        match = mapOf(0 to 0),
                        fields =
                            mapOf(
                                "yearHi" to 1,
                                "yearLo" to 2,
                                "month" to 3,
                                "day" to 4,
                            ),
                    ),
                    InputSpec(
                        Signal.TIME,
                        Mcu.CMD_DATE_TIME,
                        match = mapOf(0 to 1),
                        fields =
                            mapOf(
                                "hour" to 1,
                                "minute" to 2,
                                "second" to 3,
                            ),
                    ),
                    InputSpec(Signal.KEY, Mcu.CMD_KEY),
                    InputSpec(Signal.CAN, Mcu.CMD_CAN),
                ),
            outputs =
                mapOf(
                    "pcReady" to "1F 01",
                    "muteOn" to "08 01",
                    "muteOff" to "08 00",
                    "ampOn" to "44 01",
                    "ampOff" to "44 00",
                    "antennaOn" to "43 01",
                    "antennaOff" to "43 00",
                    "date" to "09 00 {yearHi} {yearLo} {month} {day}",
                    "time" to "09 01 {hour} {minute} {second}",
                    "can" to "10 {data}",
                    "queryClock" to "F0 09 00",
                    "watchdogOff" to "1F 05",
                    "resetSoc" to "0E 00 00 00",
                    "sleepTimer" to "F1 {units}",
                ),
            board =
                BoardSpec(
                    reverseGpio = 2,
                    turnLeftGpio = 7,
                    turnRightGpio = 6,
                    backlightGpio = 5,
                    ampMuteGpio = 166,
                    antennaGpio = 110,
                    usbHubResetGpio = 174,
                    audioChip = "bd37534",
                    audioBus = 6,
                    audioAddress = 0x40,
                ),
        )

    /**
     * Jancar AC8227L units (PCB JAC10003): MCU JCCM10 / JCCM20 (8051) or JCMM30 (Cortex-M), JAC_V1 frames with a
     * smaller command set (no CAN relay 10, no antenna 43 or amplifier 44 outputs), decoded from the stock MCU
     * firmware files. The MCU answers on /dev/ttyMT1 at 115200 (LibreHU's TWRP read its version and the ignition).
     * Run by the generic engine. These boards exist with several sound processors or none: the service finds which one
     * at each start. Amplifier mute: GPIO 26 (1 = muted) on every AC8227L board of the stock ivi-services.
     */
    val JANCAR_JC_8227L =
        McuProfile(
            id = "jancar-jc-8227l",
            name = "Jancar JC (AC8227L: JCCM10, JCCM20, JCMM30)",
            description =
                "MCU of Jancar AC8227L head units (JCAC10003): same frame as JAC_V1, smaller command set (no CAN relay, " +
                    "antenna or amplifier outputs). Sound processor found at start (TM2313, BD37534 or none). /dev/ttyMT1 at 115200, checked with LibreHU's TWRP; the service " +
                    "itself not tried on a unit yet. On the stock firmware ivi-services holds the port.",
            serial = SerialConfig("/dev/ttyMT1", 115200),
            frame =
                FrameSpec(
                    header = listOf(0xEE, 0xFA),
                    lengthOffset = 2,
                    lengthCounts = LengthCounts.CMD_DATA,
                    cmdOffset = 3,
                    checksum = ChecksumType.SUM8,
                    checksumFrom = 0,
                    maxData = JacFrame.MAX_DATA,
                ),
            ack = AckSpec(cmd = JacFrame.CMD_ACK, ackedByte = 0, needs = Mcu.NEEDS_ACK, timeoutMs = 500, tries = 5),
            inputs =
                listOf(
                    InputSpec(Signal.ACC, Mcu.CMD_ACC),
                    InputSpec(Signal.VERSION, Mcu.CMD_VERSION),
                    InputSpec(
                        Signal.DATE,
                        Mcu.CMD_DATE_TIME,
                        match = mapOf(0 to 0),
                        fields =
                            mapOf(
                                "yearHi" to 1,
                                "yearLo" to 2,
                                "month" to 3,
                                "day" to 4,
                            ),
                    ),
                    InputSpec(
                        Signal.TIME,
                        Mcu.CMD_DATE_TIME,
                        match = mapOf(0 to 1),
                        fields =
                            mapOf(
                                "hour" to 1,
                                "minute" to 2,
                                "second" to 3,
                            ),
                    ),
                    InputSpec(Signal.KEY, Mcu.CMD_KEY),
                ),
            outputs =
                mapOf(
                    "pcReady" to "1F 01",
                    "muteOn" to "08 01",
                    "muteOff" to "08 00",
                    "date" to "09 00 {yearHi} {yearLo} {month} {day}",
                    "time" to "09 01 {hour} {minute} {second}",
                    "sleepTimer" to "F1 {units}",
                ),
            board = BoardSpec(ampMuteGpio = 26, audioChip = BoardSpec.AUDIO_AC8227L, audioBus = 3),
            vendorPackages = listOf("com.jancar.services"),
        )

    /**
     * KSW, the MCU of the Android screens that sit in front of the car's own system (BMW, Mercedes-Benz…): frames
     * `F2 00 CMD LEN DATA SUM`, SUM = (bytes 1 to the last data byte) xor 0xFF, the same both ways. From VincentZ4's
     * « KSW API – Commands » v2.12 (PX6, Android 9, BMW F1x CIC: port, framing, commands 60-79), McuCommunicator
     * (KswCarProject, GPL-3.0: heartbeat, events) and KSW's own centre service as KswCarProject published it
     * (KswCenterService: 115200 baud, version request 61 00, ACC 10 / 11 05, reverse 11 01, screen and voice frames).
     * The car data (frames A1, sub-command in D0) go whole to the CAN engine, read by a car profile; the handbrake is
     * read here too. Left out: the commands that change what the MCU stores (car type, CAN protocol, cameras…), its
     * upgrade mode and the power off.
     */
    val KSW_PX6 =
        McuProfile(
            id = "ksw-px6",
            name = "KSW PX6",
            description =
                "KSW MCU (Android screens of BMW, Mercedes-Benz…), F2 00 frames. /dev/ttyS3 on PX6 (KSW API v2.12); Snapdragon " +
                    "units: /dev/ttyMSM1 (/dev/ttyHSL1 on MSM8937, /dev/ttyHS1 on M600 with Android 11+): export, change port " +
                    "and id, import. Not tried on a head unit yet.",
            serial = SerialConfig("/dev/ttyS3", 115200),
            frame =
                FrameSpec(
                    header = listOf(0xF2, 0x00),
                    lengthOffset = 3,
                    lengthCounts = LengthCounts.DATA,
                    cmdOffset = 2,
                    checksum = ChecksumType.TWOS8,
                    checksumFrom = 1,
                    checksumAdjust = -1,
                ),
            inputs =
                listOf(
                    InputSpec(Signal.ACC, 0x10, mask = 0x01),
                    InputSpec(Signal.ACC, 0x11, match = mapOf(0 to 0x05), byte = 1, mask = 0x01),
                    InputSpec(Signal.REVERSE, 0x11, match = mapOf(0 to 0x01), byte = 1, mask = 0x01),
                    InputSpec(Signal.VERSION, 0x12),
                    InputSpec(Signal.HANDBRAKE, 0xA1, match = mapOf(0 to 0x10), byte = 1, mask = 0x08),
                    InputSpec(Signal.CAN, 0xA1, byte = -1),
                ),
            outputs =
                mapOf(
                    "pcReady" to "61 00",
                    "time" to "64 {yearLo} {month} {day} {hour} {minute} {second} 00",
                    "beat" to "68 08 00",
                ),
            beatMs = 1000,
            vendorPackages = listOf("com.wits.pms"),
            commands =
                mapOf(
                    "Screen: Android" to "69 12 01",
                    "Screen: car (OEM)" to "69 12 02",
                    "Sound: car (OEM)" to "67 00",
                    "Sound: Android music" to "67 01",
                    "Screen on" to "6C 02 01",
                    "Screen off" to "6C 02 00",
                    "Voice control on" to "69 13 01 00",
                    "Voice control off" to "69 13 00 00",
                    "Playing" to "69 14 01",
                    "Not playing" to "69 14 00",
                    "A/C temperature +" to "60 01",
                    "A/C temperature -" to "61 01 81",
                    "Front camera on" to "66 01 01",
                    "Front camera off" to "66 00 01",
                ),
        )

    /**
     * QF (Qianfeng) units on Unisoc UIS7862 (Roco K706 and others), from QF's own framework (`QF_Framework.apk`,
     * `com.qf.framework.mcu.McuManagerService` and `protocol/Carsyso*`, decompiled 02/12/2026) and the notes of
     * mason-coks/qf-headunit-notes (frames checked on a K706). Frame = type (0 command, 1 message, 2 ACK) as the command
     * byte, then the message id and its values as data. Driven by [QfProtocol]: start-up and wake-up messages, ACK of each
     * message of the MCU. The ACC value is inverted (1 = ignition off). Never send ids 11, 12 (power off, recovery), 30
     * or 33 (MCU update), nor the system values 05 (upgrade) to 08 (reset, reboot, shutdown).
     */
    val QF_UIS7862 =
        McuProfile(
            id = "qf-uis7862",
            name = "QF UIS7862 (experimental)",
            description =
                "QF / Qianfeng units (Roco K706, Unisoc UIS7862): /dev/ttyS0 at 115200 (/dev/ttyS2 on 8581 and 7861, " +
                    "/dev/ttyHS3 on 6125, /dev/ttySPRD0 on 786212yk), FF FE FD frames from the MCU, FF FD FE to it, XOR " +
                    "checksum, FF end byte. Replaces com.qf.framework, which must be disabled first. Not tried on a head unit.",
            serial = SerialConfig("/dev/ttyS0", 115200),
            frame =
                FrameSpec(
                    header = listOf(0xFF, 0xFE, 0xFD),
                    txHeader = listOf(0xFF, 0xFD, 0xFE),
                    lengthOffset = 3,
                    lengthCounts = LengthCounts.CMD_DATA,
                    cmdOffset = 4,
                    checksum = ChecksumType.XOR8,
                    checksumFrom = 4,
                    trailer = listOf(0xFF),
                ),
            inputs =
                listOf(
                    InputSpec(Signal.HEADLIGHT, QfProtocol.MESSAGE, match = mapOf(0 to 0x22), byte = 1),
                    InputSpec(Signal.HANDBRAKE, QfProtocol.MESSAGE, match = mapOf(0 to 0x23), byte = 1),
                    InputSpec(Signal.ACC, QfProtocol.MESSAGE, match = mapOf(0 to 0x24), byte = 1, invert = true),
                    InputSpec(Signal.VERSION, QfProtocol.MESSAGE, match = mapOf(0 to 0x25), byte = 1),
                    InputSpec(Signal.REVERSE, QfProtocol.MESSAGE, match = mapOf(0 to 0x28), byte = 1),
                    InputSpec(Signal.CAN, QfProtocol.MESSAGE, match = mapOf(0 to 0x41), byte = 1),
                    // Keys (20) and extended keys (27): the raw code, the channel being the id; QF maps them to Android
                    // keys from XML files of the unit, not in its framework.
                    InputSpec(Signal.KEY, QfProtocol.MESSAGE, match = mapOf(0 to 0x20), byte = 0),
                    InputSpec(Signal.KEY, QfProtocol.MESSAGE, match = mapOf(0 to 0x27), byte = 0),
                ),
            outputs =
                mapOf(
                    "pcReady" to "01 10 00",
                    "sleepTimer" to "01 10 01",
                    "can" to "01 40 {data}",
                    // CarsysoSoundEffectFactory: mute (82: on, duration), volume (83, 0 to 32); amplifier switch (87).
                    "muteOn" to "01 82 01 00",
                    "muteOff" to "01 82 00 00",
                    "volume" to "01 83 {level}",
                    "ampOn" to "01 87 01",
                    "ampOff" to "01 87 00",
                ),
            vendorPackages = listOf("com.qf.framework"),
        )

    /**
     * Junsun « TS » firmware (`com.ts.MainUI`) on Autochips AC8227L and AC8257 units (also sold as Tmotec, Alps,
     * Radical…), from ebjerk01/android-headunit-re (libts50xhw.so, `com.yyw.ts70xhw.Mcu`): `23 CMD LEN data XOR`, the XOR
     * over CMD, LEN and the data; CMD 43 = a CAN box frame. Experimental: only the head unit's side of the framing is
     * documented, the MCU's commands and the speed of /dev/ttyMT0 are not.
     */
    val TS_JUNSUN =
        McuProfile(
            id = "ts-junsun",
            name = "Junsun TS (experimental)",
            description =
                "Junsun « TS » firmware (com.ts.MainUI, libts70xhw.so) on AC8227L / AC8257: /dev/ttyMT2 at 38400 on the Junsun V1 " +
                    "(/dev/ttyMT0 seen on an FF5000; DSP on /dev/ttyMT3, 8A A8 frames), 23 CMD LEN data XOR frames both ways, " +
                    "43 = CAN box, 4B = key, 53 = state. Ignition and reverse bits of the MCU's state not known yet: the maker's " +
                    "MainUI is not replaced. Not tried on a head unit by LibreHU.",
            serial = SerialConfig("/dev/ttyMT2", 38400),
            frame =
                FrameSpec(
                    header = listOf(0x23),
                    lengthOffset = 2,
                    lengthCounts = LengthCounts.DATA,
                    cmdOffset = 1,
                    checksum = ChecksumType.XOR8,
                    checksumFrom = 1,
                    maxData = 0x50,
                ),
            inputs =
                listOf(
                    // 4B: key type, value, mode (iscle/MainUI mcu.c); 43: CAN box data.
                    InputSpec(Signal.KEY, TsProtocol.KEY, byte = 0),
                    InputSpec(Signal.CAN, TsProtocol.CAN, byte = 0),
                ),
            outputs = mapOf("can" to "43 {data}"),
        )

    /**
     * FYT / Joying units (UIS7862, SC9853i…), from FYT's own service `com.syu.ms` (decompiled, PimpinPumpkin/fyt7862-mods)
     * and cssbruno/cabin: `88 55 LEN_HI LEN_LO payload XOR`, the same both ways, the XOR over the length and the
     * payload, the payload's first byte as the command (01 = main board, E3 = CAN box). Driven by [FytProtocol]: start-up
     * `01 AA 55` / `01 AA 56`, the standby dialogue led by the MCU (`01 00 89 53/54/55`). Port by platform family
     * (`/dev/ttyS2`, `/dev/ttyS3`, `/dev/ttyS0`…), speed 38400 or 115200 (`ro.fyt.mcu_type`).
     */
    val FYT_UIS7862 =
        McuProfile(
            id = "fyt-uis7862",
            name = "FYT / Joying (experimental)",
            description =
                "FYT / Joying units (com.syu.ms): 88 55 LEN16 payload XOR frames, the same both ways. Port depends on the " +
                    "platform family (/dev/ttyS2 here; /dev/ttyS3 or /dev/ttyS0 on others: import a profile to change it), " +
                    "38400 or 115200 (ro.fyt.mcu_type = 1). Replaces com.syu.ms, which must be disabled first. Not tried on a " +
                    "head unit.",
            serial = SerialConfig("/dev/ttyS2", 38400),
            frame =
                FrameSpec(
                    header = listOf(0x88, 0x55),
                    lengthOffset = 2,
                    lengthBytes = 2,
                    lengthCounts = LengthCounts.CMD_DATA,
                    cmdOffset = 4,
                    checksum = ChecksumType.XOR8,
                    checksumFrom = 2,
                    maxData = 511,
                ),
            inputs =
                listOf(
                    InputSpec(Signal.ACC, FytProtocol.MAIN, match = mapOf(0 to 0x00, 1 to 0x00, 2 to 0x31), byte = 2, mask = 0x01),
                    InputSpec(Signal.ACC, FytProtocol.MAIN, match = mapOf(0 to 0x00, 1 to 0x00, 2 to 0x32), byte = 2, mask = 0x01),
                    InputSpec(Signal.ACC, FytProtocol.MAIN, match = mapOf(0 to 0x00, 1 to 0x00, 2 to 0x22), byte = 2, mask = 0x01),
                    InputSpec(Signal.HEADLIGHT, FytProtocol.MAIN, match = mapOf(0 to 0x00, 1 to 0x00, 2 to 0x13), byte = 2, mask = 0x01),
                    InputSpec(Signal.HEADLIGHT, FytProtocol.MAIN, match = mapOf(0 to 0x00, 1 to 0x00, 2 to 0x12), byte = 2, mask = 0x01),
                    InputSpec(Signal.HANDBRAKE, FytProtocol.MAIN, match = mapOf(0 to 0x00, 1 to 0x06), byte = 2),
                    InputSpec(Signal.CAN, FytProtocol.CANBOX, byte = 0),
                ),
            outputs =
                mapOf(
                    "pcReady" to "01 AA 55",
                    "can" to "E3 {data}",
                ),
            vendorPackages = listOf("com.syu.ms"),
        )

    /**
     * XY Auto (XYGALA) units on Autochips AC8227L / AC8257 and Qualcomm SM4250, from the maker's firmwares analysed offline
     * on 02/12/2026 (vault: PROTOCOLE-XY.md): the service `com.android.server.xy.NewkeypadMonitor` inside system_server
     * and the MCU's own firmware (STM32F030 class, USART1 at 115200). Frames `5A A5 LEN D0 … Dn CHK` both ways, LEN = the
     * data bytes + the checksum, CHK = (−sum of the data) & FF; D0 is the command. **Listen only**: no output, no
     * command (the maker's service cannot be stopped without a ROM, and 43 / 46 / 44 / 79 would start an MCU update).
     * The state message `12 st` gives the signals: st 1/2 headlights off/on, 3/4 ignition off/on, 5/6 handbrake
     * released/applied, 7/8 reverse camera off/on (each pair told apart by one bit of st).
     */
    val XY_AUTO =
        McuProfile(
            id = "xy-auto",
            name = "XY Auto (listen only)",
            description =
                "XY Auto units (AC8227L: /dev/ttyMT2; AC8257 / AC8259: /dev/ttyS2; SM4250: /dev/ttyHS1), 115200 baud, " +
                    "5A A5 LEN data CHK frames. The maker's service lives in system_server: LibreHU only reads the port, " +
                    "on request, and never writes to it.",
            serial = SerialConfig("/dev/ttyS2", 115200),
            frame =
                FrameSpec(
                    header = listOf(0x5A, 0xA5),
                    lengthOffset = 2,
                    lengthCounts = LengthCounts.CMD_DATA,
                    lengthAdd = 1,
                    cmdOffset = 3,
                    checksum = ChecksumType.TWOS8,
                    checksumFrom = 3,
                    maxData = 200,
                ),
            inputs =
                listOf(
                    InputSpec(Signal.HEADLIGHT, XY_STATE, match = mapOf(0 to 1), byte = 0, mask = 0x02),
                    InputSpec(Signal.HEADLIGHT, XY_STATE, match = mapOf(0 to 2), byte = 0, mask = 0x02),
                    InputSpec(Signal.ACC, XY_STATE, match = mapOf(0 to 3), byte = 0, mask = 0x04),
                    InputSpec(Signal.ACC, XY_STATE, match = mapOf(0 to 4), byte = 0, mask = 0x04),
                    InputSpec(Signal.HANDBRAKE, XY_STATE, match = mapOf(0 to 5), byte = 0, mask = 0x02),
                    InputSpec(Signal.HANDBRAKE, XY_STATE, match = mapOf(0 to 6), byte = 0, mask = 0x02),
                    InputSpec(Signal.REVERSE, XY_STATE, match = mapOf(0 to 7), byte = 0, mask = 0x08),
                    InputSpec(Signal.REVERSE, XY_STATE, match = mapOf(0 to 8), byte = 0, mask = 0x08),
                ),
        )

    /** XY Auto: the MCU's state message (`12 st`). */
    const val XY_STATE = 0x12

    val BUILT_IN = listOf(JANCAR_JAC_V1, JANCAR_JC_8227L, KSW_PX6, QF_UIS7862, FYT_UIS7862, TS_JUNSUN, XY_AUTO)

    /** Protocol to run for [profile]: the native one for Jancar, the generic engine otherwise. */
    fun protocolFor(profile: McuProfile): McuProtocol =
        when (profile.id) {
            JacProtocol.id -> JacProtocol
            QF_UIS7862.id -> QfProtocol(profile)
            FYT_UIS7862.id -> FytProtocol(profile)
            TS_JUNSUN.id -> TsProtocol(profile)
            else -> ProfileProtocol(profile)
        }

    // --- JSON ----------------------------------------------------------------------------------------------------

    fun toJson(p: McuProfile): String =
        json.encodeToString(
            JsonElement.serializer(),
            buildJsonObject {
                put("format", McuProfile.FORMAT)
                put("version", McuProfile.VERSION)
                put("id", p.id)
                put("name", p.name)
                put("description", p.description)
                put(
                    "serial",
                    buildJsonObject {
                        put("port", p.serial.port)
                        put("baud", p.serial.baud)
                    },
                )
                put(
                    "frame",
                    buildJsonObject {
                        put("header", hex(p.frame.header))
                        put("lengthOffset", p.frame.lengthOffset)
                        put(
                            "lengthCounts",
                            p.frame.lengthCounts.name
                                .lowercase(),
                        )
                        put("lengthAdd", p.frame.lengthAdd)
                        put("cmdOffset", p.frame.cmdOffset)
                        put(
                            "checksum",
                            p.frame.checksum.name
                                .lowercase(),
                        )
                        put("checksumFrom", p.frame.checksumFrom)
                        put("checksumAdjust", p.frame.checksumAdjust)
                        put("maxData", p.frame.maxData)
                        p.frame.txHeader?.let { put("txHeader", hex(it)) }
                        if (p.frame.fixed.isNotEmpty()) {
                            put("fixed", buildJsonObject { p.frame.fixed.toSortedMap().forEach { (k, v) -> put(k.toString(), hex(v)) } })
                        }
                        if (p.frame.trailer.isNotEmpty()) put("trailer", hex(p.frame.trailer))
                        if (p.frame.lengthBytes != 1) put("lengthBytes", p.frame.lengthBytes)
                    },
                )
                p.ack?.let { a ->
                    put(
                        "ack",
                        buildJsonObject {
                            put("cmd", hex(a.cmd))
                            put("ackedByte", a.ackedByte)
                            put("needs", buildJsonArray { a.needs.sorted().forEach { add(JsonPrimitive(hex(it))) } })
                            put("timeoutMs", a.timeoutMs)
                            put("tries", a.tries)
                        },
                    )
                }
                put(
                    "inputs",
                    buildJsonArray {
                        for (i in p.inputs) {
                            add(
                                buildJsonObject {
                                    put("signal", i.signal.name.lowercase())
                                    put("cmd", hex(i.cmd))
                                    if (i.match.isNotEmpty()) {
                                        put("match", buildJsonObject { i.match.forEach { (k, v) -> put(k.toString(), hex(v)) } })
                                    }
                                    if (i.byte != 0) put("byte", i.byte)
                                    if (i.mask != 0xFF) put("mask", hex(i.mask))
                                    if (i.invert) put("invert", true)
                                    if (i.fields.isNotEmpty()) put("fields", buildJsonObject { i.fields.forEach { (k, v) -> put(k, v) } })
                                },
                            )
                        }
                    },
                )
                put("outputs", buildJsonObject { p.outputs.forEach { (k, v) -> put(k, v) } })
                if (p.beatMs > 0) put("beatMs", p.beatMs)
                if (p.commands.isNotEmpty()) put("commands", buildJsonObject { p.commands.forEach { (k, v) -> put(k, v) } })
                if (p.vendorPackages.isNotEmpty()) put("vendorPackages", buildJsonArray { p.vendorPackages.forEach { add(JsonPrimitive(it)) } })
                put(
                    "board",
                    buildJsonObject {
                        putNullable("reverseGpio", p.board.reverseGpio)
                        putNullable("turnLeftGpio", p.board.turnLeftGpio)
                        putNullable("turnRightGpio", p.board.turnRightGpio)
                        putNullable("backlightGpio", p.board.backlightGpio)
                        putNullable("ampMuteGpio", p.board.ampMuteGpio)
                        putNullable("antennaGpio", p.board.antennaGpio)
                        putNullable("usbHubResetGpio", p.board.usbHubResetGpio)
                        if (p.board.audioChip == null) put("audioChip", JsonNull) else put("audioChip", p.board.audioChip)
                        put("audioBus", p.board.audioBus)
                        put("audioAddress", hex(p.board.audioAddress))
                        p.board.audioAndroidInput?.let { put("audioAndroidInput", it) }
                        p.board.audioAuxInput?.let { put("audioAuxInput", it) }
                    },
                )
            },
        )

    /** Reads a profile; throws [ProfileException] with a readable reason when the file is not valid. */
    fun fromJson(text: String): McuProfile {
        val root =
            try {
                Json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                throw ProfileException("Not JSON: ${e.message}")
            }
        val format = root.str("format")
        if (format != McuProfile.FORMAT) throw ProfileException("Not a LibreHU MCU profile (format = $format)")
        val version = root["version"]?.jsonPrimitive?.intOrNull ?: 0
        if (version > McuProfile.VERSION) throw ProfileException("Profile version $version is newer than this service")
        val id = root.str("id")?.trim().orEmpty()
        if (!Regex("[a-z0-9][a-z0-9._-]{1,63}").matches(id)) throw ProfileException("Invalid id \"$id\" (a-z, 0-9, . _ -)")
        val serial = root.obj("serial")
        val f = root.obj("frame") ?: throw ProfileException("Missing \"frame\"")
        val frame =
            FrameSpec(
                header = parseHex(f.str("header") ?: throw ProfileException("Missing frame.header")),
                lengthOffset = f.int("lengthOffset") ?: throw ProfileException("Missing frame.lengthOffset"),
                lengthCounts = enumOf<LengthCounts>(f.str("lengthCounts") ?: "cmd_data", "frame.lengthCounts"),
                lengthAdd = f.int("lengthAdd") ?: 0,
                cmdOffset = f.int("cmdOffset") ?: throw ProfileException("Missing frame.cmdOffset"),
                checksum = enumOf<ChecksumType>(f.str("checksum") ?: "sum8", "frame.checksum"),
                checksumFrom = f.int("checksumFrom") ?: 0,
                checksumAdjust = f.int("checksumAdjust") ?: 0,
                maxData = f.int("maxData") ?: 255,
                txHeader = f.str("txHeader")?.let { parseHex(it) },
                fixed =
                    f
                        .obj("fixed")
                        ?.entries
                        ?.associate { (k, v) ->
                            val at = k.toIntOrNull() ?: throw ProfileException("frame.fixed: offset \"$k\" is not a number")
                            val bytes = parseHex(v.jsonPrimitive.content)
                            if (bytes.size != 1) throw ProfileException("frame.fixed.$k: one byte")
                            at to bytes[0]
                        }.orEmpty(),
                trailer = f.str("trailer")?.let { parseHex(it) }.orEmpty(),
                lengthBytes = f.int("lengthBytes") ?: 1,
            )
        validate(frame)
        val ack =
            root.obj("ack")?.let { a ->
                AckSpec(
                    cmd = hexByte(a.str("cmd") ?: throw ProfileException("Missing ack.cmd"), "ack.cmd"),
                    ackedByte = a.int("ackedByte") ?: 0,
                    needs =
                        a["needs"]
                            ?.jsonArray
                            ?.map { hexByte(it.jsonPrimitive.content, "ack.needs") }
                            ?.toSet()
                            .orEmpty(),
                    timeoutMs = a["timeoutMs"]?.jsonPrimitive?.longOrNull ?: 500,
                    tries = (a.int("tries") ?: 5).coerceIn(1, 20),
                )
            }
        val inputs =
            root["inputs"]
                ?.jsonArray
                ?.map { e ->
                    val o = e.jsonObject
                    InputSpec(
                        signal = enumOf(o.str("signal") ?: throw ProfileException("Input without signal"), "inputs.signal"),
                        cmd = hexByte(o.str("cmd") ?: throw ProfileException("Input without cmd"), "inputs.cmd"),
                        match =
                            o
                                .obj("match")
                                ?.entries
                                ?.associate { (k, v) ->
                                    (k.toIntOrNull() ?: throw ProfileException("Bad match index $k")) to
                                        hexByte(v.jsonPrimitive.content, "inputs.match")
                                }.orEmpty(),
                        byte = o.int("byte") ?: 0,
                        mask = o.str("mask")?.let { hexByte(it, "inputs.mask") } ?: 0xFF,
                        invert = o["invert"]?.jsonPrimitive?.booleanOrNull ?: false,
                        fields =
                            o
                                .obj("fields")
                                ?.entries
                                ?.associate { (k, v) ->
                                    k to
                                        (v.jsonPrimitive.intOrNull ?: throw ProfileException("Bad field $k"))
                                }.orEmpty(),
                    )
                }.orEmpty()
        for (i in inputs) {
            if (i.byte < -1 || (i.byte == -1 && i.signal != Signal.CAN)) {
                throw ProfileException("inputs.byte: 0 or more (-1, the whole frame: CAN inputs only)")
            }
        }
        val outputs =
            root
                .obj("outputs")
                ?.entries
                ?.associate { (k, v) -> k to v.jsonPrimitive.content }
                .orEmpty()
        for ((k, v) in outputs) {
            if (k !in
                McuProfile.OUTPUT_KEYS
            ) {
                throw ProfileException("Unknown output \"$k\" (known: ${McuProfile.OUTPUT_KEYS.joinToString()})")
            }
            try {
                template(v, emptyMap(), ByteArray(0))
            } catch (e: Exception) {
                throw ProfileException("Bad output \"$k\": ${e.message}")
            }
        }
        val commands =
            root
                .obj("commands")
                ?.entries
                ?.associate { (k, v) -> k to v.jsonPrimitive.content }
                .orEmpty()
        for ((k, v) in commands) {
            if (k.isBlank() || k.length > 60) throw ProfileException("Bad command name \"$k\"")
            try {
                template(v, emptyMap(), ByteArray(0))
            } catch (e: Exception) {
                throw ProfileException("Bad command \"$k\": ${e.message}")
            }
        }
        val vendorPackages =
            (root["vendorPackages"] as? kotlinx.serialization.json.JsonArray)
                ?.map { it.jsonPrimitive.content.trim() }
                .orEmpty()
        for (pkg in vendorPackages) {
            if (!Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+").matches(pkg)) throw ProfileException("Bad package \"$pkg\" in vendorPackages")
        }
        if (vendorPackages.size > 8) throw ProfileException("vendorPackages: 8 at most")
        val beatMs = root.int("beatMs") ?: 0
        if (beatMs != 0 && beatMs !in 100..60_000) throw ProfileException("beatMs: 100 to 60000 (or 0)")
        if (beatMs > 0 && "beat" !in outputs) throw ProfileException("beatMs without a \"beat\" output")
        val b = root.obj("board")
        val board =
            BoardSpec(
                reverseGpio = b?.int("reverseGpio"),
                turnLeftGpio = b?.int("turnLeftGpio"),
                turnRightGpio = b?.int("turnRightGpio"),
                backlightGpio = b?.int("backlightGpio"),
                ampMuteGpio = b?.int("ampMuteGpio"),
                antennaGpio = b?.int("antennaGpio"),
                usbHubResetGpio = b?.int("usbHubResetGpio"),
                audioChip = b?.str("audioChip")?.lowercase()?.takeIf { it.isNotBlank() },
                // Default bus: 3 on the AC8227L boards, 6 on the AC8257 ones.
                audioBus = b?.int("audioBus") ?: if (b?.str("audioChip")?.lowercase() in setOf("tm2313", BoardSpec.AUDIO_AC8227L)) 3 else 6,
                // Default address of the chip named: TM2313 0x44 (88h), BD37534 0x40 (80h).
                audioAddress =
                    b?.str("audioAddress")?.let { hexByte(it, "board.audioAddress") }
                        ?: if (b?.str("audioChip")?.lowercase() == "tm2313") 0x44 else 0x40,
                audioAndroidInput = b?.int("audioAndroidInput"),
                audioAuxInput = b?.int("audioAuxInput"),
            )
        if (board.audioChip != null && board.audioChip !in BoardSpec.AUDIO_CHIPS) throw ProfileException("Unsupported audio chip ${board.audioChip}")
        if (board.audioChip == "tm2313") {
            for ((name, v) in listOf("audioAndroidInput" to board.audioAndroidInput, "audioAuxInput" to board.audioAuxInput)) {
                if (v != null && v !in 0..2) throw ProfileException("board.$name: 0 to 2 for a TM2313 (stereo inputs 1 to 3)")
            }
        }
        return McuProfile(
            id = id,
            name = root.str("name")?.ifBlank { null } ?: id,
            description = root.str("description").orEmpty(),
            serial = SerialConfig(serial?.str("port") ?: "/dev/ttyS1", serial?.int("baud") ?: 115200),
            frame = frame,
            ack = ack,
            inputs = inputs,
            outputs = outputs,
            board = board,
            beatMs = beatMs,
            vendorPackages = vendorPackages,
            commands = commands,
        )
    }

    private fun validate(f: FrameSpec) {
        if (f.header.isEmpty()) throw ProfileException("frame.header is empty")
        if (f.lengthOffset < f.header.size ||
            f.cmdOffset < f.header.size
        ) {
            throw ProfileException("Length and command must come after the header")
        }
        if (f.lengthBytes !in 1..2) throw ProfileException("frame.lengthBytes: 1 or 2")
        if (f.cmdOffset in f.lengthOffset..f.lengthEnd) throw ProfileException("Length and command at the same offset")
        if (f.maxData !in 1..1024) throw ProfileException("frame.maxData out of 1..1024")
        if (f.txHeader != null && f.txHeader.size != f.header.size) throw ProfileException("frame.txHeader: same size as frame.header")
        val prefix = f.prefix
        for (at in f.fixed.keys) {
            if (at < f.header.size || at >= prefix || at in f.lengthOffset..f.lengthEnd || at == f.cmdOffset) {
                throw ProfileException("frame.fixed: offset $at must be between the header and the data, not the length or the command")
            }
        }
        if (f.trailer.size > 4) throw ProfileException("frame.trailer: 4 bytes at most")
    }

    /** `"EE FA"`, `"eefa"`, `"0xEE 0xFA"` → bytes. */
    fun parseHex(text: String): List<Int> {
        val clean = text.replace("0x", "", ignoreCase = true).replace(",", " ").replace(" ", "")
        if (clean.length % 2 != 0 ||
            !clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        ) {
            throw ProfileException("Bad hex \"$text\"")
        }
        return List(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    /**
     * Template → frame. Tokens are hex bytes or placeholders; `{data}` expands to [data] bytes, the others to one
     * byte from [values]. The first byte is the command.
     */
    fun template(
        text: String,
        values: Map<String, Int>,
        data: ByteArray,
    ): McuFrame {
        val bytes = ArrayList<Int>()
        for (token in text.trim().split(Regex("\\s+"))) {
            when {
                token == "{data}" -> data.forEach { bytes += it.toInt() and 0xFF }
                token.startsWith("{") && token.endsWith("}") -> bytes += (values[token.substring(1, token.length - 1)] ?: 0) and 0xFF
                else -> bytes += parseHex(token).also { if (it.size != 1) throw ProfileException("Bad byte \"$token\"") }[0]
            }
        }
        if (bytes.isEmpty()) throw ProfileException("Empty template")
        return McuFrame(bytes[0], ByteArray(bytes.size - 1) { bytes[it + 1].toByte() })
    }

    private fun hex(v: Int) = "%02X".format(v and 0xFF)

    private fun hex(v: List<Int>) = v.joinToString(" ") { hex(it) }

    private fun hexByte(
        s: String,
        what: String,
    ): Int = parseHex(s).singleOrNull() ?: throw ProfileException("$what: one byte expected, got \"$s\"")

    private inline fun <reified E : Enum<E>> enumOf(
        s: String,
        what: String,
    ): E =
        enumValues<E>().firstOrNull { it.name.equals(s, ignoreCase = true) }
            ?: throw ProfileException("$what: unknown \"$s\" (${enumValues<E>().joinToString { it.name.lowercase() }})")

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject

    private fun kotlinx.serialization.json.JsonObjectBuilder.putNullable(
        k: String,
        v: Int?,
    ) {
        if (v == null) put(k, JsonNull) else put(k, v)
    }
}

/** Generic engine running a [McuProfile]. */
class ProfileProtocol(
    val profile: McuProfile,
) : McuProtocol {
    override val id get() = profile.id
    override val name get() = profile.name
    override val serial get() = profile.serial
    override val ackTimeoutMs get() = profile.ack?.timeoutMs ?: 500
    override val maxTries get() = profile.ack?.tries ?: 1

    private val f = profile.frame

    /** Fixed bytes before the data: header, length and command. */
    private val prefix = f.prefix

    /** Checksum byte count (0 or 1). */
    private val cs = if (f.checksum == ChecksumType.NONE) 0 else 1

    /** Bytes after the checksum. */
    private val tail = f.trailer.size

    override fun encode(frame: McuFrame): ByteArray {
        require(frame.data.size <= f.maxData) { "MCU frame data too long: ${frame.data.size}" }
        val total = prefix + frame.data.size + cs + tail
        val out = ByteArray(total)
        (f.txHeader ?: f.header).forEachIndexed { i, b -> out[i] = b.toByte() }
        f.fixed.forEach { (at, b) -> out[at] = b.toByte() }
        val len = lengthValue(frame.data.size, total) + f.lengthAdd
        for (i in 0 until f.lengthBytes) out[f.lengthEnd - i] = (len shr (8 * i)).toByte()
        out[f.cmdOffset] = frame.cmd.toByte()
        frame.data.copyInto(out, prefix)
        val csAt = total - tail - 1
        if (cs == 1) out[csAt] = checksum(out, csAt).toByte()
        f.trailer.forEachIndexed { i, b -> out[total - tail + i] = b.toByte() }
        return out
    }

    private fun lengthValue(
        dataSize: Int,
        total: Int,
    ): Int =
        when (f.lengthCounts) {
            LengthCounts.DATA -> dataSize
            LengthCounts.CMD_DATA -> dataSize + 1
            LengthCounts.FRAME -> total
            LengthCounts.AFTER_LENGTH -> total - f.lengthEnd - 1
        }

    /** Total frame size announced by the length field [len], or -1 when impossible. */
    internal fun totalFromLength(len: Int): Int {
        val v = len - f.lengthAdd
        val total =
            when (f.lengthCounts) {
                LengthCounts.DATA -> prefix + v + cs + tail
                LengthCounts.CMD_DATA -> prefix + v - 1 + cs + tail
                LengthCounts.FRAME -> v
                LengthCounts.AFTER_LENGTH -> v + f.lengthEnd + 1
            }
        val data = total - prefix - cs - tail
        return if (data < 0 || data > f.maxData) -1 else total
    }

    internal fun checksum(
        bytes: ByteArray,
        end: Int,
    ): Int {
        var acc = 0
        for (i in f.checksumFrom until end) {
            val b = bytes[i].toInt() and 0xFF
            acc = if (f.checksum == ChecksumType.XOR8) acc xor b else acc + b
        }
        val base =
            when (f.checksum) {
                ChecksumType.TWOS8 -> -acc
                else -> acc
            }
        return (base + f.checksumAdjust) and 0xFF
    }

    override fun newParser(onFrame: (McuFrame) -> Unit): FrameParser = Parser(onFrame)

    private inner class Parser(
        private val onFrame: (McuFrame) -> Unit,
    ) : FrameParser {
        private val buf = ByteArray(prefix + f.maxData + 1 + tail)
        private var pos = 0
        private var expected = -1

        override var errors = 0
            private set

        override fun reset() {
            pos = 0
            expected = -1
        }

        override fun feed(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        ) {
            for (i in offset until offset + length) push(bytes[i].toInt() and 0xFF)
        }

        private fun push(b: Int) {
            if (pos < f.header.size) {
                if (b == f.header[pos]) {
                    buf[pos++] = b.toByte()
                } else {
                    reset()
                    if (b == f.header[0]) buf[pos++] = b.toByte()
                }
                return
            }
            buf[pos++] = b.toByte()
            if (pos == f.lengthEnd + 1) {
                var len = 0
                for (i in f.lengthOffset..f.lengthEnd) len = (len shl 8) or (buf[i].toInt() and 0xFF)
                expected = totalFromLength(len)
                if (expected < prefix || expected > buf.size) {
                    errors++
                    resync()
                    return
                }
            }
            if (expected > 0 && pos == expected) complete()
        }

        private fun complete() {
            val len = pos
            val dataEnd = len - tail - cs
            val trailerOk = f.trailer.indices.all { (buf[len - tail + it].toInt() and 0xFF) == f.trailer[it] }
            val ok = trailerOk && (cs == 0 || (buf[dataEnd].toInt() and 0xFF) == checksum(buf, dataEnd))
            if (ok) {
                onFrame(McuFrame(buf[f.cmdOffset].toInt() and 0xFF, buf.copyOfRange(prefix, dataEnd)))
                reset()
            } else {
                errors++
                resync()
            }
        }

        /** Looks for a new header inside the rejected bytes. */
        private fun resync() {
            val rest = buf.copyOfRange(1, pos)
            reset()
            for (x in rest) push(x.toInt() and 0xFF)
        }
    }

    override fun ackedCommand(frame: McuFrame): Int? {
        val a = profile.ack ?: return null
        if (frame.cmd != a.cmd || frame.data.size <= a.ackedByte) return null
        return frame.u(a.ackedByte)
    }

    override fun needsAck(frame: McuFrame) = profile.ack?.needs?.contains(frame.cmd) == true

    override fun decode(frame: McuFrame): McuEvent {
        if (ackedCommand(frame) != null) return McuEvent.Ack(ackedCommand(frame)!!)
        for (i in profile.inputs) {
            if (!i.matches(frame) || (i.signal == Signal.CAN && i.byte < 0)) continue
            val event = toEvent(i, frame) ?: continue
            return event
        }
        return McuEvent.Other(frame)
    }

    private fun InputSpec.matches(frame: McuFrame): Boolean =
        cmd == frame.cmd && match.none { (idx, v) -> idx >= frame.data.size || frame.u(idx) != v }

    override fun canCopy(frame: McuFrame): ByteArray? =
        if (profile.inputs.any { it.signal == Signal.CAN && it.byte < 0 && it.matches(frame) }) encode(frame) else null

    private fun toEvent(
        i: InputSpec,
        frame: McuFrame,
    ): McuEvent? {
        val n = frame.data.size

        fun bool(): Boolean? = if (i.byte < n) ((frame.u(i.byte) and i.mask) != 0) != i.invert else null

        fun field(k: String): Int? = i.fields[k]?.let { if (it < n) frame.u(it) else null }
        return when (i.signal) {
            Signal.ACC -> {
                bool()?.let { McuEvent.Acc(it) }
            }

            Signal.HANDBRAKE -> {
                bool()?.let { McuEvent.Handbrake(it) }
            }

            Signal.HEADLIGHT -> {
                bool()?.let { McuEvent.Headlight(it) }
            }

            Signal.BACKLIGHT -> {
                bool()?.let { McuEvent.Backlight(it) }
            }

            Signal.REVERSE -> {
                bool()?.let { McuEvent.Reverse(it) }
            }

            Signal.VERSION -> {
                McuEvent.Version(String(frame.data.copyOfRange(i.byte.coerceAtMost(n), n), Charsets.US_ASCII).trim { it <= ' ' })
            }

            Signal.CAN -> {
                McuEvent.Can(frame.data.copyOfRange(i.byte.coerceAtMost(n), n))
            }

            Signal.KEY -> {
                if (i.byte + 1 <
                    n
                ) {
                    McuEvent.Key(frame.u(i.byte), IntArray(n - i.byte - 1) { frame.u(i.byte + 1 + it) }, false)
                } else {
                    null
                }
            }

            Signal.DATE -> {
                val year = field("year")?.let { 2000 + it } ?: field("yearHi")?.let { hi -> field("yearLo")?.let { hi * 100 + it } }
                val month = field("month")
                val day = field("day")
                if (year != null && month != null && day != null) McuEvent.Date(year, month, day) else null
            }

            Signal.TIME -> {
                val h = field("hour")
                val m = field("minute")
                val s = field("second") ?: 0
                if (h != null && m != null) McuEvent.Time(h, m, s) else null
            }
        }
    }

    private fun out(
        key: String,
        values: Map<String, Int> = emptyMap(),
        data: ByteArray = ByteArray(0),
    ): McuFrame? = profile.outputs[key]?.let { McuProfiles.template(it, values, data) }

    override fun pcReady() = out("pcReady")

    override fun mute(on: Boolean) = out(if (on) "muteOn" else "muteOff")

    override fun externalAmp(on: Boolean) = out(if (on) "ampOn" else "ampOff")

    override fun antenna(on: Boolean) = out(if (on) "antennaOn" else "antennaOff")

    /**
     * Every clock placeholder, from the system clock, for an output that sets the date and the time in one frame
     * (KSW): the values given to [date] and [time] replace them, the date given last is kept for [time].
     */
    private fun clock(): Map<String, Int> {
        val t = java.time.LocalDateTime.now()
        return mapOf(
            "yearHi" to t.year / 100,
            "yearLo" to t.year % 100,
            "month" to t.monthValue,
            "day" to t.dayOfMonth,
            "hour" to t.hour,
            "minute" to t.minute,
            "second" to t.second,
        )
    }

    @Volatile
    private var lastDate: Map<String, Int> = emptyMap()

    override fun date(
        year: Int,
        month: Int,
        day: Int,
    ): McuFrame? {
        lastDate = mapOf("yearHi" to year / 100, "yearLo" to year % 100, "month" to month, "day" to day)
        return out("date", clock() + lastDate)
    }

    override fun time(
        hour: Int,
        minute: Int,
        second: Int,
    ) = out("time", clock() + lastDate + mapOf("hour" to hour, "minute" to minute, "second" to second))

    override fun beat() = out("beat")

    override val beatMs: Long get() = profile.beatMs.toLong()

    /** The profile's command [name] as a frame, null when it has none. */
    fun command(name: String): McuFrame? = profile.commands[name]?.let { McuProfiles.template(it, emptyMap(), ByteArray(0)) }

    override fun canData(bytes: ByteArray) = out("can", data = bytes)

    override fun queryClock() = out("queryClock")

    override val readsClock: Boolean get() = "queryClock" in profile.outputs || profile.inputs.any { it.signal == Signal.TIME }

    override fun watchdogOff() = out("watchdogOff")

    override fun resetSoc() = out("resetSoc")

    override fun sleepTimer(units: Int) = out("sleepTimer", mapOf("units" to units.coerceIn(0, 255)))

    override val audioOnMcu: Boolean get() = "volume" in profile.outputs

    /** `{level}`: the service's level as is (a profile with another scale says so in its own driver). */
    override fun volume(
        level: Int,
        max: Int,
    ) = out("volume", mapOf("level" to level.coerceIn(0, 255)))
}
