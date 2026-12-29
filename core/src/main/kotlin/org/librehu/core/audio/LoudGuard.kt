package org.librehu.core.audio

/**
 * Asks before the volume goes over a threshold: it waits there for the answer, as Android's own safe volume does for
 * headphones (`SafetyWarningDialog`: a second press on the volume key is a yes too). One yes is enough until [reset]
 * (standby, start).
 *
 * @param threshold the last step without a question, null = never ask.
 * @param ask shows the question (again for another wanted volume); called from the thread of [allow].
 */
class LoudGuard(
    private val threshold: () -> Int?,
    private val now: () -> Long,
    private val ask: (Question) -> Unit,
) {
    /** The volume waits at [threshold], the user wants [wanted]. */
    data class Question(
        val threshold: Int,
        val wanted: Int,
    )

    private var accepted = false
    private var question: Question? = null
    private var askedAt = 0L

    val asking: Boolean @Synchronized get() = question != null

    /** The volume to set when the user goes from [from] to [to]. [key]: a press on a key, not a finger on a slider. */
    @Synchronized
    fun allow(
        from: Int,
        to: Int,
        key: Boolean,
    ): Int {
        val limit = threshold()
        // Already above it (volume of the last drive, threshold moved): nothing new to warn about.
        if (limit == null || accepted || to <= limit || from > limit) {
            question = null
            return to
        }
        val q = question
        if (q != null && key && now() - askedAt >= CONFIRM_AFTER_MS) return yes(maxOf(to, q.wanted))
        val new = Question(limit, if (q != null && key) q.wanted else to)
        if (q == null) askedAt = now()
        question = new
        if (new != q) ask(new)
        return limit
    }

    /** Yes: the volume to set, null when nothing is asked any more. */
    @Synchronized
    fun accept(): Int? = question?.let { yes(it.wanted) }

    private fun yes(volume: Int): Int {
        accepted = true
        question = null
        return volume
    }

    /** No, or no answer: the volume stays where it is, and the next try asks again. */
    @Synchronized
    fun refuse() {
        question = null
    }

    /** Standby or start: the next loud volume is asked about again. */
    @Synchronized
    fun reset() {
        accepted = false
        question = null
    }

    companion object {
        /** A press on the volume key this long after the question is an answer (Android: 1 s), before it the same gesture. */
        const val CONFIRM_AFTER_MS = 1_000L
    }
}
