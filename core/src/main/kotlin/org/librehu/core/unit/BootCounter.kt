package org.librehu.core.unit

import org.librehu.core.platform.Capability
import org.librehu.core.platform.PlatformMatch
import org.librehu.core.platform.PlatformProfile
import org.librehu.core.platform.Support

/**
 * Boot counter of Jancar's boot loader, kept in the MetaZone ([ADDRESS]). The boot loader adds 1 at each start and
 * Jancar's Android sets it back to 0 once started; another Android never does, and the sixth start in a row leaves the
 * normal path: the UJC201 looks for an update file on the memory card then on USB, the JCAC10003 starts its recovery.
 *
 * Only for these two units, once the head unit is settled ([allowed]): on another one the same address may hold
 * something else, so nothing is read nor written there.
 */
object BootCounter {
    /** MetaZone index 0x101A2. */
    const val ADDRESS = 65954

    /** Highest count the boot loaders write: at this value the next start leaves the normal path. */
    const val MAX = 5

    /** The units that have the counter, and how the root helper reaches their MetaZone. */
    enum class JancarUnit(
        val soc: String,
        /** Argument of the helper's `bootcount` command. */
        val access: String,
    ) {
        /** Autochips' framework class, on the boot class path of the AC8257 ROMs. */
        UJC201("autochips-ac8257", "framework"),

        /** No such class in the AC8227L ROMs: the driver of the MetaZone is called directly. */
        JCAC10003("autochips-ac8227l", "ioctl"),
    }

    /** The unit of [profile], null when it has no boot counter: the function is then shown as not supported. */
    fun unit(profile: PlatformProfile): JancarUnit? {
        if (profile.support(Capability.BOOT_COUNTER) == Support.ABSENT || profile.vendor != "jancar") return null
        return JancarUnit.entries.firstOrNull { it.soc == profile.soc }
    }

    /**
     * Whether the counter may be read and written: one of the two units, chosen by the user or declared by the ROM; a
     * mere detection counts once the user went through the setup, which shows it to him.
     */
    fun allowed(
        match: PlatformMatch,
        setupDone: Boolean,
    ): Boolean =
        unit(match.profile) != null &&
            when (match) {
                is PlatformMatch.Manual, is PlatformMatch.Declared -> true
                is PlatformMatch.Detected -> setupDone
                is PlatformMatch.Fallback -> false
            }

    /** A count to set back to 0; 0 needs nothing, and a value the boot loaders never write is left alone. */
    fun needsReset(value: Int): Boolean = value in 1..MAX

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
    fun parse(lines: Map<String, String>?): Reading {
        if (lines == null) return Reading.NoRoot
        lines["error"]?.let { return Reading.Failed(it) }
        val before = lines["before"]?.toIntOrNull() ?: return Reading.Failed("no value")
        if (before !in 0..MAX) return Reading.Unexpected(before)
        if ("after" !in lines) return Reading.Value(before, before)
        val after = lines["after"]?.toIntOrNull()
        return if (after == 0) Reading.Value(before, 0) else Reading.Failed("still ${lines["after"]} after the reset")
    }
}
