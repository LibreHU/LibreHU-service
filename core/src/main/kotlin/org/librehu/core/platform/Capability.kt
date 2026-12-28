package org.librehu.core.platform

import org.librehu.core.mcu.McuProfile
import org.librehu.core.mcu.McuProfiles

/**
 * What a head unit can do, independently of who makes it. The rest of the service, the UI, the API (AIDL 11) and the
 * other LibreHU apps only look at capabilities and their [Support]: never at a brand or a SoC. The keys are stable
 * (JSON profiles, AIDL bundles): never rename one, only add.
 */
enum class Capability(
    val key: String,
) {
    /** MCU link: ignition, power, standby, clock. */
    MCU_LINK("mcu.link"),

    /** Headlights, handbrake, reverse gear (MCU or GPIO). */
    VEHICLE_SIGNALS("vehicle.signals"),

    /** Sound processor driven by the service (hardware volume, tones, balance, subwoofer). */
    SOUND_PROCESSOR("sound.processor"),

    /** Volume through Android's AudioManager. */
    SYSTEM_VOLUME("sound.volume"),

    /** Screen brightness through Android. */
    BRIGHTNESS("display.brightness"),

    /** Picture quality of the SoC (Autochips PQ). */
    PICTURE("display.picture"),

    /** Reverse camera shown by Android (UVC or the SoC's video input). */
    REVERSE_CAMERA("camera.reverse"),

    /** Reverse camera before Android has started, and its hand-over. */
    FAST_REVERSE("camera.fast_reverse"),

    /** CVBS / AV video input. */
    VIDEO_INPUT("video.input"),

    /** Radio tuner. */
    RADIO_TUNER("radio.tuner"),

    /** Antenna power output. */
    ANTENNA_POWER("radio.antenna_power"),

    /** External amplifier. */
    AMPLIFIER("audio.amplifier"),

    /** Steering wheel keys (MCU or CAN box). */
    STEERING_KEYS("keys.steering"),

    /** Front panel keys and knob. */
    PANEL_KEYS("keys.panel"),

    /** Touch keys at the edge of the screen. */
    TOUCH_KEYS("keys.touch"),

    /** Boot logo. */
    BOOT_LOGO("boot.logo"),

    /** Quick boot of the SoC and its guard. */
    QUICK_BOOT("power.quickboot"),

    /** Standby timer of the MCU. */
    STANDBY_TIMER("power.standby_timer"),

    /** Reset of the USB hub. */
    USB_HUB_RESET("usb.hub_reset"),

    /** MTP file transfer over the USB OTG port. */
    MTP("usb.mtp"),

    /** Front panel LED. */
    FRONT_LED("car.front_led"),

    /** CAN box (through the MCU, a serial port, USB or Bluetooth). */
    CAN_BOX("can.box"),

    /** Clock from / to the MCU. */
    CLOCK_SYNC("clock.sync"),

    /** Boot counter of Jancar's boot loader ([org.librehu.core.unit.BootCounter]). */
    BOOT_COUNTER("boot.counter"),

    /** MCU watchdog that cuts the SoC when Android does not answer, and the frame that disarms it. */
    MCU_WATCHDOG("mcu.watchdog"),

    /** Turn signal wires of the unit's harness, on two SoC pins (360° camera harness of the Jancar AC8257 boards). */
    TURN_WIRES("vehicle.turn_wires"),

    /** LibreHU's TWRP, which reads the CAN box as Android does (`/sdcard/TWRP/ujc201_can.conf`). */
    TWRP_CAN("twrp.can"),

    /** Role of the USB OTG port, host or device (kernel class `dual_role_usb`, Autochips). */
    USB_ROLE("usb.role"),

    /** Microphone gain and echo cancellation of the SoC's audio HAL (Autochips). */
    MICROPHONE("audio.microphone"),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun fromKey(key: String): Capability? = byKey[key]

        /**
         * What the MCU of [mcu] does: added to the head unit's own functions when the user picks that MCU by hand (an
         * unknown head unit with a known MCU).
         */
        fun ofMcu(mcu: McuProfile): Set<Capability> =
            buildSet {
                add(MCU_LINK)
                add(VEHICLE_SIGNALS)
                if ("date" in mcu.outputs || "queryClock" in mcu.outputs) add(CLOCK_SYNC)
                if ("sleepTimer" in mcu.outputs) add(STANDBY_TIMER)
                if ("watchdogOff" in mcu.outputs) add(MCU_WATCHDOG)
                if ("ampOn" in mcu.outputs) add(AMPLIFIER)
                if ("antennaOn" in mcu.outputs) add(ANTENNA_POWER)
                if (mcu.board.audioChip != null) add(SOUND_PROCESSOR)
                if (mcu.board.turnLeftGpio != null) add(TURN_WIRES)
                // The LED frames are not in the profiles: only Jancar's JAC_V1 has them (FrontLed).
                if (mcu.id == McuProfiles.JANCAR_JAC_V1.id) add(FRONT_LED)
            }
    }
}

/** How far a capability works on this head unit, with these rights, now. */
enum class Support {
    /** Works. */
    AVAILABLE,

    /** May work: the user turns it on himself (no frame to an MCU before that). */
    EXPERIMENTAL,

    /** The platform can do it, not with the current rights. */
    NEEDS_ROOT,
    NEEDS_SYSTEM,

    /** The maker's service holds the resource (com.jancar.services, com.syu.ms…). */
    BLOCKED_BY_VENDOR,

    ABSENT,
}

data class CapabilityStatus(
    val support: Support,
    /** Why it is not available, in plain English for the log and the diagnostics (the UI has its own texts). */
    val reason: String = "",
) {
    val usable: Boolean get() = support == Support.AVAILABLE || support == Support.EXPERIMENTAL
}

/** What the user sees about a platform profile (ARCHITECTURE.md §10). */
enum class SupportLevel {
    /** Tested on the unit at each version. */
    OFFICIAL,

    /** A tester validated the profile on his unit. */
    COMMUNITY,

    /** Written from the maker's firmware, never tried: capabilities to turn on one by one. */
    EXPERIMENTAL,

    /** No profile: Android's standard functions only. */
    GENERIC,
}
