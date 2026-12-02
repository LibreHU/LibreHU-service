package org.librehu.core.mcu

/**
 * QF (Qianfeng) MCU, as QF's own framework drives it (`QF_Framework.apk`: `McuManagerService.processResponse`,
 * `sendAckSuccess`, `handleSystemAckInfo`, `protocol/CarsysoSystemFactory`). The framing and the inputs are those of
 * the [McuProfiles.QF_UIS7862] profile; this adds what a profile cannot say:
 * - the system message (id 10) the SoC sends: 00 at start-up, 01 before standby, 02 at wake-up, repeated until the MCU
 *   acknowledges it (type 2, id 10, same value), which ends the handshake;
 * - the ACK the SoC owes for each message of the MCU (`FF FD FE 02 02 id XOR FF`), except for the ids QF leaves
 *   unanswered (17, 19, 29 battery, 31 upgrade, 41 CAN box, B0, B1, C1).
 */
class QfProtocol(
    profile: McuProfile = McuProfiles.QF_UIS7862,
    private val base: ProfileProtocol = ProfileProtocol(profile),
) : McuProtocol by base {
    override fun resumeReady(): McuFrame = McuFrame.of(MESSAGE, SYSTEM, WAKE_UP)

    // Not left to the delegation: the base would send its own pcReady for both.
    override fun handshakeFrames(resume: Boolean): List<McuFrame> = listOfNotNull(if (resume) resumeReady() else pcReady())

    override fun reply(frame: McuFrame): McuFrame? {
        if (frame.cmd == ACK || frame.data.isEmpty()) return null
        val id = frame.u(0)
        return if (id in NO_ACK) null else McuFrame.of(ACK, id)
    }

    /** `McuManagerService.initSerialPort`: the port depends on QF's platform (`QFApi.getCustomPlatform()`, `ro.qf.platform`). */
    override fun serialFor(prop: (String) -> String?): SerialConfig =
        when (prop("ro.qf.platform")?.trim()) {
            "6125" -> serial.copy(port = "/dev/ttyHS3")
            "8581", "7861" -> serial.copy(port = "/dev/ttyS2")
            "786212yk" -> serial.copy(port = "/dev/ttySPRD0")
            else -> serial
        }

    /** `RPC_SetVolume`: 0 to 32 (`CarsysoSoundEffectFactory.requestSetVolume`, id 83). */
    override fun volume(
        level: Int,
        max: Int,
    ): McuFrame = McuFrame.of(MESSAGE, VOLUME, if (max <= 0) 0 else ((level * MAX_VOLUME + max / 2) / max).coerceIn(0, MAX_VOLUME))

    override fun endsHandshake(frame: McuFrame): Boolean =
        frame.cmd == ACK && frame.data.size >= 2 && frame.u(0) == SYSTEM && frame.u(1) in setOf(BOOT_NORMAL, WAKE_UP)

    companion object {
        /** Frame types (the command byte of the profile). */
        const val COMMAND = 0x00
        const val MESSAGE = 0x01
        const val ACK = 0x02

        /** System message id and its values. */
        const val SYSTEM = 0x10
        const val BOOT_NORMAL = 0x00
        const val GO_TO_SLEEP = 0x01
        const val WAKE_UP = 0x02

        const val VOLUME = 0x83
        const val MAX_VOLUME = 32

        /** Message ids QF's framework does not acknowledge. */
        val NO_ACK = setOf(0x17, 0x19, 0x29, 0x31, 0x41, 0xB0, 0xB1, 0xC1)
    }
}
