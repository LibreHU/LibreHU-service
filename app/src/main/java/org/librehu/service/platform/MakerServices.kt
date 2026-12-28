package org.librehu.service.platform

import android.content.Context
import org.librehu.core.platform.MakerApps
import org.librehu.core.platform.PlatformProfiles
import org.librehu.service.mcu.VendorTakeover

/**
 * The makers' own programs on this head unit, from the profiles (`hardware.makerApps`). Those of every built-in profile
 * are looked for, not only of the one in force: two programs on the MCU's port would steal each other's bytes, even
 * when the head unit was not recognised or another one was chosen.
 */
object MakerServices {
    private fun known(context: Context): List<MakerApps> =
        (listOf(PlatformStore.get(context).match.value.profile) + PlatformProfiles.BUILT_IN).map { it.hardware.makerApps }.distinct()

    /** The maker's program whose service holds the MCU, null when none is enabled. */
    fun mcuHolder(context: Context): MakerApps? =
        known(context).firstOrNull { apps -> apps.service?.let { VendorTakeover.enabledPackages(context, listOf(it)).isNotEmpty() } ?: false }

    /** The maker's Bluetooth services that are enabled. */
    fun bluetooth(context: Context): List<String> = VendorTakeover.enabledPackages(context, known(context).mapNotNull { it.bluetooth }.distinct())

    /** Rear camera apps of the makers, this head unit's first. */
    fun cameras(context: Context): List<String> = known(context).flatMap { it.cameras }.distinct()

    /** The one installed here, else the one of this head unit's profile; null when it has none. */
    fun camera(context: Context): String? =
        cameras(context).firstOrNull { Present.app(context, it) }
            ?: PlatformStore
                .get(context)
                .hardware.makerApps.cameras
                .firstOrNull()
}
