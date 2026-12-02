package org.librehu.core.mcu

/**
 * FYT / Joying MCU, as FYT's own service drives it (`com.syu.ms`, decompiled: `z/k.b` framing, `t0/a` start-up loop,
 * `t0/d.b` ready, `z/i.j` system messages). The framing and the inputs are those of the [McuProfiles.FYT_UIS7862]
 * profile (`88 55 LEN_HI LEN_LO payload XOR`, the payload's first byte as the command); this adds the power dialogue:
 * - start-up and wake-up: `01 AA 55` (SoC not ready), resent until the MCU speaks, then `01 AA 56` (SoC ready);
 * - standby, led by the MCU: `01 00 89 53` repeated (prepare; `01 AA 55` back, `01 AA 5F` from the 5th), `01 00 89 54`
 *   (`01 AA 61` back), `01 00 89 55` (`01 AA 62` back, then Android goes to sleep);
 * - `01 00 00 21`: `01 AA 60` back, once per 2 s at most (role not established, probably the wake-up).
 * No ACK of the MCU's messages was seen in `com.syu.ms`.
 */
class FytProtocol(
    profile: McuProfile = McuProfiles.FYT_UIS7862,
    private val base: ProfileProtocol = ProfileProtocol(profile),
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) : McuProtocol by base {
    /** `89 53` messages seen since the last `89 54` (`z/i.j`: counter D). */
    @Volatile
    private var prepares = 0

    @Volatile
    private var lastWakeReply = Long.MIN_VALUE / 2

    override fun pcReady(): McuFrame = soc(NOT_READY)

    override fun resumeReady(): McuFrame = soc(NOT_READY)

    // Not left to the delegation: the base would send its own pcReady for both.
    override fun handshakeFrames(resume: Boolean): List<McuFrame> = listOfNotNull(if (resume) resumeReady() else pcReady())

    override fun handshakeDone(): McuFrame = soc(READY)

    /** Any frame of the MCU proves it is alive: `com.syu.ms` waits for nothing more before `01 AA 56`. */
    override fun endsHandshake(frame: McuFrame): Boolean = true

    override fun reply(frame: McuFrame): McuFrame? {
        if (frame.cmd != MAIN || frame.data.size < 2 || frame.u(0) != SYSTEM) return null
        return when (frame.u(1)) {
            SLEEP -> {
                if (frame.data.size < 3) return null
                when (frame.u(2)) {
                    SLEEP_PREPARE -> if (++prepares >= 5) soc(SLEEP_PREPARE_OK) else soc(NOT_READY)
                    SLEEP_STEP3 -> {
                        prepares = 0
                        soc(SLEEP_STEP3_OK)
                    }
                    SLEEP_NOW -> soc(SLEEP_NOW_OK)
                    else -> null
                }
            }

            MCU_RESET -> {
                prepares = 0
                null
            }

            STATE -> {
                if (frame.data.size >= 3 && frame.u(2) == STATE_21) {
                    val now = nowMs()
                    if (now - lastWakeReply >= 2000) {
                        lastWakeReply = now
                        soc(STATE_21_OK)
                    } else {
                        null
                    }
                } else {
                    null
                }
            }

            else -> null
        }
    }

    /** The MCU leads the standby (`89 53` to `89 55`): no timer to send. */
    override fun sleepTimer(units: Int): McuFrame? = null

    /**
     * `App.m()` in `com.syu.ms` (per cssbruno/cabin's audit): 115200 when `ro.fyt.mcu_type` is 1, else 38400 (the
     * platform subtypes 9, 24 and 39 also use 115200, but their mapping from the properties is not known). The port
     * depends on the platform family: the profile's default, changeable by importing a profile.
     */
    override fun serialFor(prop: (String) -> String?): SerialConfig =
        prop("ro.fyt.mcu_type")?.trim()?.ifEmpty { null }?.let { serial.copy(baud = if (it == "1") 115200 else 38400) } ?: serial

    override fun serialDecided(prop: (String) -> String?): Boolean = !prop("ro.fyt.mcu_type")?.trim().isNullOrEmpty()

    private fun soc(value: Int) = McuFrame.of(MAIN, SOC, value)

    companion object {
        /** Payload group of the main board (first byte, the profile's command). */
        const val MAIN = 0x01

        /** MCU → SoC: system messages (`01 00 …`). */
        const val SYSTEM = 0x00
        const val STATE = 0x00
        const val SLEEP = 0x89
        const val MCU_RESET = 0x88
        const val SLEEP_PREPARE = 0x53
        const val SLEEP_STEP3 = 0x54
        const val SLEEP_NOW = 0x55
        const val STATE_21 = 0x21

        /** SoC → MCU: `01 AA value`. */
        const val SOC = 0xAA
        const val NOT_READY = 0x55
        const val READY = 0x56
        const val SLEEP_PREPARE_OK = 0x5F
        const val STATE_21_OK = 0x60
        const val SLEEP_STEP3_OK = 0x61
        const val SLEEP_NOW_OK = 0x62

        /** Payload group of the CAN box frames (both ways). */
        const val CANBOX = 0xE3
    }
}
