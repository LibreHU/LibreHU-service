package org.librehu.core.unit

import org.librehu.core.platform.BootCounterSpec
import org.librehu.core.platform.Capability
import org.librehu.core.platform.PlatformMatch
import org.librehu.core.platform.PlatformProfile
import org.librehu.core.platform.PlatformProfiles
import org.librehu.core.platform.Support

/**
 * Boot counter of some boot loaders, kept in the MetaZone. The boot loader adds 1 at each start and the maker's Android
 * sets it back to 0 once started; another Android never does, and the start after the highest count leaves the normal
 * path ([BootCounterSpec.Overflow]).
 *
 * Where it is comes from the head unit's profile (`hardware.bootCounter`), and only once the head unit is settled
 * ([allowed]): on another one the same address may hold something else, so nothing is read nor written there.
 */
object BootCounter {
    /** The counter of [profile], null when it has none: the function is then shown as not supported. */
    fun of(profile: PlatformProfile): BootCounterSpec? =
        profile.hardware.bootCounter?.takeIf { profile.support(Capability.BOOT_COUNTER) != Support.ABSENT }

    /**
     * Whether the counter may be read and written: a profile that has one, chosen by the user or declared by the ROM; a
     * mere detection counts once the user went through the setup, which shows it to him.
     */
    fun allowed(
        match: PlatformMatch,
        setupDone: Boolean,
    ): Boolean =
        of(match.profile) != null &&
            when (match) {
                is PlatformMatch.Manual, is PlatformMatch.Declared -> true
                is PlatformMatch.Detected -> setupDone
                is PlatformMatch.Fallback -> false
            }

    /**
     * Whether the reset after each start is on by default: the counter is one LibreHU checked, that of a built-in
     * profile of the same SoC and maker. With another one (imported profile) the user turns it on, once he saw the value.
     */
    fun checked(profile: PlatformProfile): Boolean {
        val spec = of(profile) ?: return false
        return PlatformProfiles.BUILT_IN.any { it.soc == profile.soc && it.vendor == profile.vendor && it.hardware.bootCounter == spec }
    }

    /** A count to set back to 0; 0 needs nothing, and a value the boot loader never writes is left alone. */
    fun needsReset(
        value: Int,
        max: Int,
    ): Boolean = value in 1..max

    /** Arguments of the helper's `bootcount` command. */
    fun arguments(
        spec: BootCounterSpec,
        reset: Boolean,
    ): String = "bootcount ${spec.access.key} ${spec.address} ${spec.max}" + if (reset) " reset" else ""

    /** Answer of the helper's `bootcount` command. */
    sealed interface Reading {
        /** [before] found, [now] in the MetaZone (0 after a reset, else the same). */
        data class Value(
            val before: Int,
            val now: Int,
        ) : Reading

        /** Not a count: nothing was written. */
        data class Unexpected(
            val value: Int,
        ) : Reading

        data class Failed(
            val reason: String,
        ) : Reading

        data object NoRoot : Reading
    }

    /** The helper's lines `before=`, `after=` (only after a reset) and `error=`; null = no root. */
    fun parse(
        lines: Map<String, String>?,
        max: Int,
    ): Reading {
        if (lines == null) return Reading.NoRoot
        lines["error"]?.let { return Reading.Failed(it) }
        val before = lines["before"]?.toIntOrNull() ?: return Reading.Failed("no value")
        if (before !in 0..max) return Reading.Unexpected(before)
        if ("after" !in lines) return Reading.Value(before, before)
        val after = lines["after"]?.toIntOrNull()
        return if (after == 0) Reading.Value(before, 0) else Reading.Failed("still ${lines["after"]} after the reset")
    }
}
