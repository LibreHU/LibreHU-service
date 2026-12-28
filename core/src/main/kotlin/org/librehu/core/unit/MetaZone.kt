package org.librehu.core.unit

/**
 * Settings that Autochips' boot loader, ARM2 and drivers read in the MetaZone (500 numbers, [DWORDS]). The addresses
 * are those of the SoC family's own software, the same whatever the maker of the head unit; what a maker adds (its boot
 * counter) is in the platform profile (`hardware.bootCounter`).
 */
object Mtz {
    /** Addresses of the numbers of the MetaZone. */
    val DWORDS = 0x10000..0x101F3

    /** Rear display on / off. */
    const val REAR_DISPLAY = 65550

    /** Fast reverse mirror, CVBS source: 1 left ↔ right + 2 upside down. */
    const val CVBS_MIRROR = 65588

    /** Fast reverse crop, CVBS source: x, y, width, height (4 addresses). */
    const val CVBS_CROP = 65594
    const val SHARPNESS = 65598
    const val DITHER = 65599

    /** Same as [CVBS_MIRROR] / [CVBS_CROP] for the MIPI (AHD) source. */
    const val MIPI_MIRROR = 65600
    const val MIPI_CROP = 65601

    /** AHD camera: 4 = 720p, 6 = 1080p. */
    const val AHD_MODE = 65605

    /** AVM camera: 0 auto, 1 NTSC, 2 PAL, 3 720p25, 4 720p30, 5 1080p25, 6 1080p30. */
    const val AVM_MODE = 65606

    /** Fast reverse source: 0 debug, 1 CVBS, 2 MIPI (AHD), 3 360. */
    const val SOURCE = 65607
    const val FAST_AVM = 65608
    const val CVBS_AVM = 65611

    /** USB port 0: 2 host, 1 device. */
    const val USB_MODE = 65616

    /** Jancar's sensor value (`ADDR_AHD_SENSOR_VALUE`): 0 AHD 720p25, 1 1080p25, 2 720p30, 3 1080p30. */
    const val SENSOR = 66018

    // The panel, as the kernel and the boot loader read it.
    const val ROTATION = 0x10033
    const val LCM_TYPE = 0x1019C
    const val MIPI_LANE = 0x101DA
    const val MIPI_TABLE_LEN = 0x101DB
    const val MIPI_CLK = 0x101DC
    const val WIDTH = 0x101DD
    const val HEIGHT = 0x101DE
    const val BIT = 0x101EE

    val FAST_REVERSE =
        listOf(SOURCE, AHD_MODE, AVM_MODE, SENSOR, CVBS_MIRROR, MIPI_MIRROR, SHARPNESS, DITHER, FAST_AVM, CVBS_AVM, REAR_DISPLAY) +
            (0..3).map { CVBS_CROP + it } + (0..3).map { MIPI_CROP + it }

    /** Addresses that already mean something: a profile cannot take one of them for its boot counter. */
    val KNOWN: Set<Int> =
        (
            FAST_REVERSE +
                listOf(USB_MODE, ROTATION, LCM_TYPE, MIPI_LANE, MIPI_TABLE_LEN, MIPI_CLK, WIDTH, HEIGHT, BIT)
        ).toSet()
}
