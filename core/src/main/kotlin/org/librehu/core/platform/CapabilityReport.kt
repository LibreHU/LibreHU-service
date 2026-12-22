package org.librehu.core.platform

/** Rights of the service on this ROM. */
data class RomTraits(
    /** Installed in /system (LibreHU's ROMs): system rights without root. */
    val systemApp: Boolean,
    val root: Boolean,
)

/** Final state of every capability: the profile's, limited by the rights, the ambiguity and what the service saw. */
object CapabilityReport {
    /** What each capability needs beyond the profile; [Capability.MCU_LINK] is also satisfied by a system app. */
    val NEEDS: Map<Capability, Support> =
        mapOf(
            Capability.BOOT_LOGO to Support.NEEDS_ROOT,
            Capability.BOOT_COUNTER to Support.NEEDS_ROOT,
            Capability.QUICK_BOOT to Support.NEEDS_ROOT,
            Capability.PICTURE to Support.NEEDS_ROOT,
            Capability.FAST_REVERSE to Support.NEEDS_ROOT,
            Capability.MCU_LINK to Support.NEEDS_ROOT,
        )

    fun build(
        match: PlatformMatch,
        rom: RomTraits,
        runtime: Map<Capability, CapabilityStatus> = emptyMap(),
        profiles: List<PlatformProfile> = emptyList(),
    ): Map<Capability, CapabilityStatus> {
        val p = match.profile
        val ambiguousMcu =
            match is PlatformMatch.Detected &&
                match.alternatives.any { alt -> profiles.firstOrNull { it.id == alt }?.mcuProfile != p.mcuProfile }
        return Capability.entries.associateWith { c ->
            runtime[c]?.let { return@associateWith it }
            var s = CapabilityStatus(p.support(c), if (p.support(c) == Support.ABSENT) "not on ${p.id}" else "")
            val need = NEEDS[c]
            if (s.usable && need != null) {
                val ok = rom.root || (c == Capability.MCU_LINK && rom.systemApp)
                if (!ok) s = CapabilityStatus(need, if (c == Capability.MCU_LINK) "root or system app" else "root")
            }
            if (c == Capability.MCU_LINK && s.support == Support.AVAILABLE && ambiguousMcu) {
                s = CapabilityStatus(Support.EXPERIMENTAL, "several platforms match with different MCUs: ${(match as PlatformMatch.Detected).alternatives.joinToString()}")
            }
            if (c == Capability.MCU_LINK && s.usable && p.mcuMode != McuMode.NATIVE) {
                s = CapabilityStatus(Support.NEEDS_SYSTEM, "MCU mode ${p.mcuMode} on ${p.id}")
            }
            s
        }
    }
}

/** What AIDL 11 (`getPlatformInfo`, `getCapabilities`) and the bridge publish; turned into Bundles by the binder. */
object PlatformInfo {
    fun kind(match: PlatformMatch): String =
        when (match) {
            is PlatformMatch.Detected -> "detected"
            is PlatformMatch.Declared -> "rom"
            is PlatformMatch.Manual -> "manual"
            is PlatformMatch.Fallback -> "generic"
        }

    fun platformInfo(
        match: PlatformMatch,
        fp: UnitFingerprint,
    ): Map<String, Any> {
        val p = match.profile
        val soc = Socs.identify(fp)
        return buildMap {
            put("id", p.id)
            put("name", p.name)
            put("soc", p.soc)
            put("socName", soc?.let { "${it.vendor} ${it.name}".trim() } ?: "")
            put("vendor", p.vendor)
            put("level", p.level.name)
            put("kind", kind(match))
            put("alternatives", (match as? PlatformMatch.Detected)?.alternatives?.toTypedArray() ?: emptyArray<String>())
            put("source", (match as? PlatformMatch.Declared)?.source ?: (match as? PlatformMatch.Fallback)?.reason ?: "")
            put("mcuProfile", match.mcuProfileId ?: "")
            put("mcuMode", p.mcuMode.name)
            put("fingerprintHash", fp.hash())
        }
    }

    /** One entry per capability key: "SUPPORT" or "SUPPORT:reason". */
    fun capabilityMap(r: Map<Capability, CapabilityStatus>): Map<String, String> =
        r.entries.associate { (c, s) -> c.key to if (s.reason.isEmpty()) s.support.name else "${s.support.name}:${s.reason}" }
}
