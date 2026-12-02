package org.librehu.core.platform

/**
 * What a ROM says about the head unit it was built for, so that the service takes its profile without guessing: a
 * custom ROM knows its device (LibreHU's LineageOS for the Jancar UJC201 declares `jancar-ujc201`). Three ways, read
 * in this order by the app:
 * 1. the system property [PROP_PLATFORM] (`ro.librehu.platform=jancar-ujc201` in the device tree's props);
 * 2. a runtime resource overlay (RRO) on LibreHU Service that sets the string `librehu_rom_platform`;
 * 3. a full profile in [FILE_VENDOR] or [FILE_SYSTEM] (read-only partitions), for a platform LibreHU does not know.
 * [PROP_MCU] may also name the MCU profile to use when it differs from the platform's.
 */
data class RomDeclaration(
    val platformId: String?,
    val mcuProfileId: String? = null,
    /** Where it was read: the property name, `overlay` or the file path. */
    val source: String,
    /** The profile shipped by the ROM itself, already checked ([PlatformProfiles.fromJson]). */
    val profile: PlatformProfile? = null,
) {
    companion object {
        const val PROP_PLATFORM = "ro.librehu.platform"
        const val PROP_MCU = "ro.librehu.mcu"
        const val FILE_VENDOR = "/vendor/etc/librehu/platform.json"
        const val FILE_SYSTEM = "/system/etc/librehu/platform.json"
        const val SOURCE_OVERLAY = "overlay"

        /** The declaration made through system properties, if any. */
        fun fromProps(fp: UnitFingerprint): RomDeclaration? {
            val id = fp.prop(PROP_PLATFORM)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return RomDeclaration(id, fp.prop(PROP_MCU)?.trim()?.takeIf { it.isNotEmpty() }, PROP_PLATFORM)
        }
    }
}

/** The platform chosen for this head unit, and why. */
sealed interface PlatformMatch {
    val profile: PlatformProfile

    /** MCU profile to run: the ROM's choice when it made one, else the platform's. */
    val mcuProfileId: String? get() = profile.mcuProfile

    /** Recognised from the fingerprint; [alternatives] = other profiles of the same rank (ambiguity). */
    data class Detected(
        override val profile: PlatformProfile,
        val alternatives: List<String> = emptyList(),
    ) : PlatformMatch

    /** Declared by the ROM ([RomDeclaration]). */
    data class Declared(
        override val profile: PlatformProfile,
        val source: String,
        /** MCU profile named by the ROM ([RomDeclaration.PROP_MCU]) instead of the platform's. */
        val romMcuProfile: String? = null,
    ) : PlatformMatch {
        override val mcuProfileId: String? get() = romMcuProfile ?: profile.mcuProfile
    }

    /** Chosen by the user on the Platform page. */
    data class Manual(
        override val profile: PlatformProfile,
    ) : PlatformMatch

    /** Nothing recognised: Android's standard functions only, the MCU port is never opened. */
    data class Fallback(
        val reason: String,
        override val profile: PlatformProfile = PlatformProfiles.GENERIC,
    ) : PlatformMatch
}

object PlatformMatcher {
    fun matches(
        c: Condition,
        fp: UnitFingerprint,
    ): Boolean =
        when {
            c.prop != null -> compare(fp.prop(c.prop), c)
            c.board != null -> compare(fp.boardId, c)
            c.file != null -> c.file in fp.files
            c.pkg != null -> c.pkg in fp.packages
            else -> false
        }

    private fun compare(
        value: String?,
        c: Condition,
    ): Boolean {
        if (value == null) return false
        c.equals?.let { return value == it }
        return c.regex?.matches(value) ?: false
    }

    fun matches(
        spec: MatchSpec,
        fp: UnitFingerprint,
    ): Boolean = spec.all.all { matches(it, fp) } && (spec.any.isEmpty() || spec.any.any { matches(it, fp) })

    /**
     * Order: the user's choice (if its profile still exists), then the ROM's declaration (if its profile exists and its
     * `all` conditions, the SoC ones, hold: a ROM built for another unit is not believed), then the detection, then
     * GENERIC. A declaration or a choice that cannot be followed falls back to the detection.
     */
    fun resolve(
        fp: UnitFingerprint,
        profiles: List<PlatformProfile>,
        manualId: String? = null,
        rom: RomDeclaration? = null,
    ): PlatformMatch {
        val known = profiles.filter { it.id != PlatformProfiles.GENERIC_ID }
        if (manualId == PlatformProfiles.GENERIC_ID) return PlatformMatch.Manual(PlatformProfiles.GENERIC)
        manualId?.let { id -> known.firstOrNull { it.id == id }?.let { return PlatformMatch.Manual(it) } }
        if (rom != null) {
            val declared = rom.profile ?: known.firstOrNull { it.id == rom.platformId }
            if (declared != null && declared.match.all.all { matches(it, fp) }) return PlatformMatch.Declared(declared, rom.source, rom.mcuProfileId)
        }
        val candidates =
            known
                .filter { (it.match.all.isNotEmpty() || it.match.any.isNotEmpty()) && matches(it.match, fp) }
                .sortedWith(compareByDescending<PlatformProfile> { it.priority }.thenByDescending { it.match.size }.thenBy { it.id })
        val best = candidates.firstOrNull() ?: return PlatformMatch.Fallback(noMatchReason(fp))
        val ties = candidates.drop(1).filter { it.priority == best.priority && it.match.size == best.match.size }.map { it.id }
        return PlatformMatch.Detected(best, ties)
    }

    private fun noMatchReason(fp: UnitFingerprint): String {
        val soc = Socs.identify(fp)
        return if (soc == null) "no known platform" else "no profile for ${soc.vendor} ${soc.name}".trim()
    }
}
