package org.librehu.service.platform

import android.content.Context
import org.librehu.core.platform.Capability
import org.librehu.core.platform.PlatformMatch
import org.librehu.core.platform.PlatformProfiles
import org.librehu.core.platform.Support
import org.librehu.service.R

/** The head unit's own profile has [c] ([PlatformStore.has] also knows the MCU picked by hand). */
fun PlatformMatch.has(c: Capability): Boolean = profile.support(c) != Support.ABSENT

/** Why a function is greyed out here: the head unit does not have it, or LibreHU does not know the head unit yet. */
fun PlatformMatch.absentReason(context: Context): String =
    if (profile.id == PlatformProfiles.GENERIC_ID) context.getString(R.string.unit_unknown) else context.getString(R.string.unit_absent, profile.name)

/** The turn signal wires, with the pins the MCU profile gives: "Turn signals (GPIO 7 / 6)", left first. */
fun turnWiresTitle(context: Context): String {
    val board = PlatformStore.get(context).mcuProfile()?.board
    val pins = listOfNotNull(board?.turnLeftGpio, board?.turnRightGpio)
    return context.getString(R.string.turn_gpio) + if (pins.isEmpty()) "" else " (GPIO ${pins.joinToString(" / ")})"
}
