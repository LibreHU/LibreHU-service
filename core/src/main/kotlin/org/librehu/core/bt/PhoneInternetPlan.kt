package org.librehu.core.bt

/**
 * When to connect the head unit to the phone's Internet over Bluetooth (network profile, PAN). Android never does it by
 * itself: `PanProfile.isAutoConnectable()` answers false, the user has to switch "Internet access" on in the settings of
 * the phone's Bluetooth link each time.
 *
 * The phone decides: with its Bluetooth sharing off it takes the link and drops it at once, so it is asked again, less
 * and less often. Another network with Internet (Wi-Fi, cable) is faster and wins: Android would keep Bluetooth, which
 * it ranks above Wi-Fi.
 */
class PhoneInternetPlan(
    private val now: () -> Long,
) {
    enum class Link { OFF, CONNECTING, ON }

    sealed class Step {
        object Nothing : Step()

        object Connect : Step()

        object Disconnect : Step()

        /** Ask again in [ms]. */
        data class Wait(
            val ms: Long,
        ) : Step()
    }

    private var phone: String? = null
    private var failures = 0
    private var due = 0L
    private var onSince: Long? = null

    /** The link was asked for by the plan, not by the user. */
    private var ours = false

    /** The phone did not give its Internet the last time it was asked: its sharing is off. */
    var refused = false
        private set

    /**
     * What to do now. [phone]: the address of the phone linked for calls or music, null without one. [other]: a network
     * other than this one gives Internet.
     */
    fun next(
        auto: Boolean,
        phone: String?,
        link: Link,
        other: Boolean,
    ): Step {
        if (phone != this.phone) {
            this.phone = phone
            failures = 0
            refused = false
            due = now() + FIRST_DELAY_MS
        }
        return when {
            link == Link.ON -> if (ours && (other || !auto)) Step.Disconnect else Step.Nothing
            link == Link.CONNECTING || !auto || phone == null || other -> Step.Nothing
            now() < due -> Step.Wait(due - now())
            else -> Step.Connect
        }
    }

    /** A connection is asked for, by the plan or ([byUser]) with the button. Counted as a refusal until it lasts. */
    fun connecting(byUser: Boolean = false) {
        ours = !byUser
        due = now() + DELAYS_MS[failures.coerceAtMost(DELAYS_MS.lastIndex)]
        failures++
    }

    fun onLink(link: Link) {
        val t = now()
        when (link) {
            Link.CONNECTING -> Unit
            Link.ON -> {
                if (onSince == null) onSince = t
                refused = false
            }
            Link.OFF -> {
                val lasted = onSince?.let { t - it >= LASTS_MS } ?: false
                onSince = null
                ours = false
                refused = !lasted && failures > 0
                if (lasted) failures = 0
                due = maxOf(due, t + DELAYS_MS[(failures - 1).coerceIn(0, DELAYS_MS.lastIndex)])
            }
        }
    }

    companion object {
        /** After the phone's link: its calls, music and phone book first. */
        const val FIRST_DELAY_MS = 8_000L

        /** A link shorter than this is a refusal. */
        const val LASTS_MS = 10_000L

        private val DELAYS_MS = longArrayOf(15_000, 60_000, 300_000)
    }
}
