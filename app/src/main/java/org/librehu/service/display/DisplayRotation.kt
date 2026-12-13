package org.librehu.service.display

import org.librehu.service.mcu.VendorTakeover
import org.librehu.service.root.RootShell

/**
 * Rotation of the picture and of the touch on LibreHU's ROMs for the UJC201 (android_device_alps_ac8257_demo): their
 * SurfaceFlinger and InputReader (patch `frameworks_native/0001-librehu-display-rotation`) read
 * `persist.librehu.display_rotation` (0, 90, 180 or 270), else the ROM's own `ro.librehu.display_rotation` (90: the
 * 720 × 1280 panel mounted in landscape). Both are read at boot: a change takes effect at the next start. A ROM
 * without that patch has no `ro.librehu.display_rotation`, and nothing is offered there.
 */
object DisplayRotation {
    const val PROP = "persist.librehu.display_rotation"
    const val ROM_PROP = "ro.librehu.display_rotation"
    val ANGLES = listOf(0, 90, 180, 270)

    /** The ROM's rotation; null when the ROM does not read [PROP]. */
    fun romDefault(): Int? = angle(VendorTakeover.systemProperty(ROM_PROP))

    /** The rotation of the next start: the user's, else the ROM's. */
    fun next(): Int? = angle(VendorTakeover.systemProperty(PROP)) ?: romDefault()

    /** Writes the rotation of the next start (root); false when it could not be written. */
    fun set(angle: Int): Boolean {
        if (angle !in ANGLES || !RootShell.isAvailable()) return false
        RootShell.run("setprop $PROP $angle") ?: return false
        return next() == angle
    }

    private fun angle(v: String?): Int? = v?.trim()?.toIntOrNull()?.takeIf { it in ANGLES }
}
