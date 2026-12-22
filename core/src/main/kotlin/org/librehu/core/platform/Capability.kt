package org.librehu.core.platform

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
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun fromKey(key: String): Capability? = byKey[key]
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
