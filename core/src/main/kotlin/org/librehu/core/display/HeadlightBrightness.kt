package org.librehu.core.display

/** Screen brightness (0..255) for each state of the headlights; null = never set, the screen is then left as it is. */
data class HeadlightLevels(
    val day: Int? = null,
    val night: Int? = null,
) {
    operator fun get(lightsOn: Boolean): Int? = if (lightsOn) night else day

    fun with(
        lightsOn: Boolean,
        level: Int,
    ) = if (lightsOn) copy(night = level) else copy(day = level)
}

/**
 * One brightness for the headlights on, another for the headlights off, both learnt from what the user sets: the level
 * changed by hand is the one of the current state, and comes back with that state. Android itself keeps a single
 * brightness.
 */
class HeadlightBrightness(
    private val now: () -> Long,
) {
    var levels = HeadlightLevels()

    /** Levels written by the service itself and until when Android may still report them. */
    private val own = HashMap<Int, Long>()

    /**
     * The headlights went from [was] (null: not known yet) to [on] with the screen at [current]. The level to write now,
     * null to leave the screen as it is.
     */
    fun onLights(
        was: Boolean?,
        on: Boolean,
        current: Int,
    ): Int? {
        // Never set by hand in the state left: what was on screen is what the user expects to find again.
        if (was != null && was != on && levels[was] == null && current >= 0) levels = levels.with(was, current)
        return levels[on]?.takeIf { it != current }
    }

    /** [level] is about to be written by the service. */
    fun written(level: Int) {
        val t = now()
        own.values.removeAll { it < t }
        own[level] = t + OWN_WRITE_MS
    }

    /** Android reports the brightness [level]. True when it is a choice of the user that changed [levels]. */
    fun onChanged(
        lightsOn: Boolean?,
        level: Int,
    ): Boolean {
        if (lightsOn == null || level < 0) return false
        if ((own[level] ?: Long.MIN_VALUE) >= now()) return false
        // Another level: the user is at it, and coming back to a level of the service is their choice as well.
        own.clear()
        val new = levels.with(lightsOn, level)
        if (new == levels) return false
        levels = new
        return true
    }

    companion object {
        /** Longest time between a write of the service and Android's report of it (`settings put` as root included). */
        const val OWN_WRITE_MS = 5_000L
    }
}
