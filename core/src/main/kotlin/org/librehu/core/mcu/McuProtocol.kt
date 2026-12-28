package org.librehu.core.mcu

/** Decodes a byte stream into [McuFrame]s (one instance per link). */
interface FrameParser {
    val errors: Int

    fun feed(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset,
    )

    fun reset()
}

/** Serial port of the MCU. */
data class SerialConfig(
    val port: String,
    val baud: Int,
)

/**
 * The MCU protocol of a head unit model: framing, acknowledgements, what received frames mean and the frames that
 * drive the hardware. [ProfileProtocol] runs a JSON profile ([McuProfiles]) as it is; an engine named by the profile
 * ([JacProtocol], [QfProtocol], [FytProtocol], [TsProtocol]) adds the dialogue a profile cannot describe. A null frame
 * means "not supported by this MCU".
 */
interface McuProtocol {
    val id: String
    val name: String
    val serial: SerialConfig
    val ackTimeoutMs: Long
    val maxTries: Int

    fun newParser(onFrame: (McuFrame) -> Unit): FrameParser

    fun encode(frame: McuFrame): ByteArray

    /** Command acknowledged by [frame], or null when it is not an acknowledgement. */
    fun ackedCommand(frame: McuFrame): Int?

    fun needsAck(frame: McuFrame): Boolean

    fun decode(frame: McuFrame): McuEvent

    fun pcReady(): McuFrame?

    fun mute(on: Boolean): McuFrame?

    fun externalAmp(on: Boolean): McuFrame?

    fun antenna(on: Boolean): McuFrame?

    fun date(
        year: Int,
        month: Int,
        day: Int,
    ): McuFrame?

    fun time(
        hour: Int,
        minute: Int,
        second: Int,
    ): McuFrame?

    /** Raw bytes for the CAN box, when the MCU relays them. */
    fun canData(bytes: ByteArray): McuFrame?

    /** Speeds of the CAN box's serial link behind the MCU; null = LibreHU does not talk to a box through this MCU. */
    val canBauds: List<Int>? get() = null

    /** Sets the speed of the CAN box's serial link behind the MCU to [baud], one of [canBauds]. */
    fun canSpeed(baud: Int): McuFrame? = null

    /**
     * Colour LEDs of the front panel: red, green and blue 0..99, [mode] 1 = colour cycle always lit, 2 = this colour
     * with the headlights, 3 = colour cycle with the headlights.
     */
    fun frontLed(
        red: Int,
        green: Int,
        blue: Int,
        mode: Int,
    ): McuFrame? = null

    /** White LEDs of the front panel: brightness 5..100 % of output [channel] (1 or 2). */
    fun frontPwm(
        channel: Int,
        percent: Int,
    ): McuFrame? = null

    /** Asks the MCU for its date and time (answered with the date and time frames). */
    fun queryClock(): McuFrame?

    /**
     * Asks the MCU for the inputs it only reports when they change (headlights, handbrake), sent once the link is up
     * and at each ignition on, again while the headlights are not answered; empty = cannot be asked.
     */
    fun queryInputs(): List<McuFrame> = emptyList()

    /**
     * True when the MCU's headlights mean "ILL and the SoC running" (Jancar JCST, MCU-tools-app mcu_firmware.md 6.3 /
     * 6.5): it sends "off" when the ignition goes off, headlights on or not. Such an "off" with the ignition off is
     * not taken; the headlights are asked again at the ignition on.
     */
    val headlightNeedsIgnition: Boolean get() = false

    /** True when the MCU tells its clock (time frames, asked with [queryClock] or sent by itself). KSW: no. */
    val readsClock: Boolean get() = queryClock() != null

    /** The head unit's heartbeat, sent every [beatMs] (KSW); null = none. */
    fun beat(): McuFrame? = null

    val beatMs: Long get() = 0

    /**
     * A copy of [frame] as received, for the CAN engine, whatever [decode] made of it; null = none. KSW: the MCU is
     * the car's decoder, its own frames carry the car data and a car profile reads them.
     */
    fun canCopy(frame: McuFrame): ByteArray? = null

    /** Disarms (pauses) the MCU's watchdog on the SoC, when the protocol has one. */
    fun watchdogOff(): McuFrame? = null

    /** Restarts the SoC through the MCU (power cycle of the SoC rails). */
    fun resetSoc(): McuFrame? = null

    /**
     * Standby length after the ignition is cut, in the MCU's units (420 min on the UJC201); 0 = no standby, the MCU
     * cuts the SoC.
     */
    fun sleepTimer(units: Int): McuFrame? = null

    /** What the SoC says when it comes back from standby; the start-up [pcReady] by default (Jancar, KSW). */
    fun resumeReady(): McuFrame? = pcReady()

    /** Frame to send back for [frame] received from the MCU (QF: an ACK for each of its messages); null = none. */
    fun reply(frame: McuFrame): McuFrame? = null

    /** [frame] answers the start-up or resume message, so the handshake is done (QF: the MCU's ACK of it). */
    fun endsHandshake(frame: McuFrame): Boolean = false

    /**
     * Frames of one try of the start-up ([resume] false) or wake-up handshake: [pcReady] / [resumeReady] by default;
     * Junsun TS: its state, the steering-wheel table and the second init frame.
     */
    fun handshakeFrames(resume: Boolean): List<McuFrame> = listOfNotNull(if (resume) resumeReady() else pcReady())

    /** Sent once the handshake is done (FYT: `01 AA 56`, the SoC is ready); null = nothing. */
    fun handshakeDone(): McuFrame? = null

    /**
     * Port and speed on this unit, from its system properties ([prop] gives a property's value, null or empty when
     * unset): QF and FYT pick the port by platform. [serial] by default.
     */
    fun serialFor(prop: (String) -> String?): SerialConfig = serial

    /**
     * True when [serialFor]'s speed comes from the unit's own properties (FYT: `ro.fyt.mcu_type`): no need to tell it
     * apart by listening then.
     */
    fun serialDecided(prop: (String) -> String?): Boolean = false

    /** The MCU sets the volume and the mute itself (QF): [volume] and [mute] follow the user's settings. */
    val audioOnMcu: Boolean get() = false

    /** Volume [level] out of [max] (the service's scale); null = not through the MCU. */
    fun volume(
        level: Int,
        max: Int,
    ): McuFrame? = null
}

/**
 * Jancar `JAC_V1`: the frames are the profile's; this adds what a profile cannot say: the learnt keys (`30`), the
 * questions about the inputs the MCU only reports when they change, and headlights that go off with the ignition.
 */
class JacProtocol(
    profile: McuProfile,
    private val base: ProfileProtocol = ProfileProtocol(profile),
) : McuProtocol by base {
    override fun decode(frame: McuFrame): McuEvent = if (frame.cmd == Mcu.CMD_KEY_LEARN) McuEvent.decode(frame) else base.decode(frame)

    override fun queryInputs() = listOf(Mcu.query(Mcu.CMD_HEADLIGHT), Mcu.query(Mcu.CMD_HANDBRAKE))

    override val headlightNeedsIgnition = true
}
