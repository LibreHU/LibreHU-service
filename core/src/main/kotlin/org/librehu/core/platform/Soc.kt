package org.librehu.core.platform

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
    private data class Known(
        val id: String,
        val vendor: String,
        val name: String,
        val platforms: Set<String>,
    )

    // Sources: build.prop of the analysed firmwares (vault, FIRMWARES-A-ANALYSER.md: FYT 7862 / 9863 / 7870, XY 9211A /
    // YT7260B / YT5760D / SM4250), the Jancar device tree, kamilbrk/headunits (KSW bengal), Rockchip's own names.
    private val table =
        listOf(
            Known("autochips-ac8257", "Autochips", "AC8257 / AC8259", setOf("ac8257", "ac8259")),
            Known("autochips-ac8227l", "Autochips", "AC8227L", setOf("ac8227l")),
            Known("unisoc-uis7862", "Unisoc", "UIS7862 (UMS512)", setOf("ums512")),
            Known("unisoc-uis8581a", "Unisoc", "UIS8581A (SC9863A)", setOf("sp9863a", "sc9863a")),
            Known("unisoc-uis7870", "Unisoc", "UIS7870 (UMS9620)", setOf("ums9620")),
            Known("qualcomm-bengal", "Qualcomm", "SM6115 / SM4250 (bengal)", setOf("bengal")),
            Known("rockchip-px5", "Rockchip", "PX5 (RK3368)", setOf("rk3368")),
            Known("rockchip-px6", "Rockchip", "PX6 (RK3399)", setOf("rk3399")),
            Known("rockchip-px30", "Rockchip", "PX30 (RK3326)", setOf("rk3326", "px30")),
        )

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
