package org.librehu.core.mcu

/**
 * Junsun « TS » MCU (Junsun V1, AC8227L), as the maker's native library `libts70xhw.so` drives it, after iscle/MainUI's
 * reimplementation (`app/src/main/jni/mcu.c`, from a disassembly of that library): `23 CMD LEN data XOR` both ways,
 * the XOR over CMD, LEN and the data. The framing, the keys (4B) and the CAN box (43) are the
 * [McuProfiles.TS_JUNSUN] profile's; this adds the start-up and the head unit's state:
 * - one try of the handshake: the head unit's state (53, 9 bytes), the steering-wheel table (50, 60 zero bytes), the
 *   second init frame (4B, 46 zero bytes); done once the MCU sent its state with bit 0 of the first byte set (53), its
 *   version (56) and its id (47);
 * - then the state is resent with 0A as the head unit's state, and every [beatMs] as a heartbeat; mute (bit 4 of byte
 *   0) and external amplifier (bit 7 of byte 1) travel in it.
 * Not known yet: which bits of the MCU's state (53) are the ignition and the reverse gear (marked "to fix" in the
 * reimplementation), the standby dialogue. The maker's MainUI is therefore not replaced on these units (no
 * vendorPackages in the profile).
 */
class TsProtocol(
    profile: McuProfile = McuProfiles.TS_JUNSUN,
    private val base: ProfileProtocol = ProfileProtocol(profile),
) : McuProtocol by base {
    @Volatile
    private var running = false

    @Volatile
    private var muted = true

    @Volatile
    private var amp = true

    private var paraOk = false
    private var versionOk = false
    private var idOk = false

    /** The head unit's state, as `mcu_send_arm_state()` (defaults of `mcu_init()`: day 6, night 3, colour white). */
    fun armState(): McuFrame {
        val b0 = (if (running) STATE_RUNNING else 0) or (if (muted) MUTE else 0)
        val b1 = BL_ILL or (if (amp) EXT_AMP else 0)
        return McuFrame.of(STATE, b0, b1, (6 shl 4) or 3, 0x00, 0xFF, 0xFF, 0xFF, 0x4B, 0x00)
    }

    override fun pcReady(): McuFrame = armState()

    override fun resumeReady(): McuFrame = armState()

    override fun handshakeFrames(resume: Boolean): List<McuFrame> {
        running = false
        paraOk = false
        versionOk = false
        idOk = false
        return listOf(armState(), McuFrame(WHEEL_TABLE, ByteArray(60)), McuFrame(KEY, ByteArray(46)))
    }

    override fun endsHandshake(frame: McuFrame): Boolean {
        when (frame.cmd) {
            STATE -> if (frame.data.isNotEmpty() && (frame.u(0) and 0x01) != 0) paraOk = true
            VERSION -> versionOk = true
            ID -> idOk = true
        }
        return paraOk && versionOk && idOk
    }

    override fun handshakeDone(): McuFrame {
        running = true
        return armState()
    }

    override fun beat(): McuFrame? = if (running) armState() else null

    override val beatMs: Long get() = 700

    override fun mute(on: Boolean): McuFrame {
        muted = on
        return armState()
    }

    override fun externalAmp(on: Boolean): McuFrame {
        amp = on
        return armState()
    }

    companion object {
        const val CAN = 0x43
        const val KEY = 0x4B
        const val WHEEL_TABLE = 0x50
        const val STATE = 0x53
        const val VERSION = 0x56
        const val ID = 0x47

        const val STATE_RUNNING = 0x0A
        const val MUTE = 0x10
        const val BL_ILL = 0x08
        const val EXT_AMP = 0x80
    }
}
