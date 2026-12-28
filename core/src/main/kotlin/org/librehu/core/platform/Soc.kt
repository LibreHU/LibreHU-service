package org.librehu.core.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.librehu.core.Resources

/**
 * The SoC of a head unit, recognised from its fingerprint, for display and for the profiles' `soc` field. Only the
 * SoCs whose identifiers were read in a real firmware or a sourced fingerprint are named; the others are shown by
 * their raw platform name.
 */
data class SocInfo(
    /** Stable id, as in the profiles' `soc` field (`autochips-ac8257`). */
    val id: String,
    /** Maker. */
    val vendor: String,
    /** Commercial name(s). */
    val name: String,
    /** Platform name the identification was made from (`ac8257`, `ums512`…). */
    val platform: String,
)

object Socs {
    private class Known(
        val id: String,
        val vendor: String,
        val name: String,
        val platforms: Set<String>,
    )

    /** `detect/socs.json`: names read in the firmwares (build.prop) and the device trees of the head units. */
    private val table: List<Known> by lazy {
        Json.parseToJsonElement(Resources.text("detect/socs.json")).jsonArray.map { e ->
            val o = e.jsonObject

            fun text(k: String) = o.getValue(k).jsonPrimitive.content
            Known(text("id"), text("vendor"), text("name"), o.getValue("platforms").jsonArray.map { it.jsonPrimitive.content }.toSet())
        }
    }

    /** The SoC from `ro.board.platform`, then `ro.mediatek.platform`, `ro.hardware` and cpuinfo; null if none is set. */
    fun identify(fp: UnitFingerprint): SocInfo? {
        val candidates =
            listOfNotNull(
                fp.prop("ro.board.platform"),
                fp.prop("ro.mediatek.platform"),
                fp.prop("ro.hardware"),
                fp.prop("ro.boot.hardware"),
                fp.cpuHardware,
            ).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        for (c in candidates) {
            val k = table.firstOrNull { c in it.platforms } ?: continue
            return SocInfo(k.id, k.vendor, k.name, c)
        }
        val raw = candidates.firstOrNull() ?: return null
        return SocInfo("unknown-$raw", "", raw.uppercase(), raw)
    }
}
