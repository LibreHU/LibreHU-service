package org.librehu.core.bt

import org.junit.Assert.assertEquals
import org.junit.Test
import org.librehu.core.bt.PhoneInternetPlan.Link
import org.librehu.core.bt.PhoneInternetPlan.Step

class PhoneInternetPlanTest {
    private var now = 0L
    private var auto = true
    private var phone: String? = "A"
    private var link = Link.OFF
    private var other = false
    private val plan = PhoneInternetPlan { now }

    private fun next() = plan.next(auto, phone, link, other)

    private fun link(l: Link) {
        link = l
        plan.onLink(l)
    }

    /** Waits as long as the plan says, then expects a connection. */
    private fun connects(after: Long) {
        assertEquals(Step.Wait(after), next())
        now += after
        assertEquals(Step.Connect, next())
        plan.connecting()
        link(Link.CONNECTING)
        assertEquals(Step.Nothing, next())
    }

    /** The phone's sharing is off: it takes the link and drops it at once. */
    private fun refused() {
        link(Link.ON)
        now += 300
        link(Link.OFF)
    }

    @Test
    fun connectsOnceThePhoneHasItsCallsAndMusic() {
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
        link(Link.ON)
        now += 60_000
        assertEquals(Step.Nothing, next())
        assertEquals(false, plan.refused)
    }

    @Test
    fun aPhoneWithItsSharingOffIsAskedLessAndLess() {
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
        refused()
        assertEquals(true, plan.refused)
        connects(15_000)
        link(Link.OFF)
        connects(60_000)
        refused()
        connects(300_000)
        refused()
        // For ever: the sharing may be switched on in the middle of a trip.
        connects(300_000)
        link(Link.ON)
        now += 60_000
        assertEquals(false, plan.refused)
    }

    @Test
    fun aLinkLostOnTheWayComesBackSoon() {
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
        link(Link.ON)
        now += 600_000
        link(Link.OFF)
        assertEquals(false, plan.refused)
        connects(15_000)
    }

    @Test
    fun aBetterNetworkTakesOver() {
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
        link(Link.ON)
        now += 60_000
        other = true
        assertEquals(Step.Disconnect, next())
        link(Link.OFF)
        now += 600_000
        assertEquals(Step.Nothing, next())
        // Out of its reach again.
        other = false
        assertEquals(Step.Connect, next())
    }

    @Test
    fun aLinkMadeByHandStays() {
        // In Android's settings, or with the button of the page: not ours to cut.
        link(Link.ON)
        other = true
        assertEquals(Step.Nothing, next())
        auto = false
        assertEquals(Step.Nothing, next())
    }

    @Test
    fun nothingWithoutAPhoneOrWhenTurnedOff() {
        phone = null
        now += 600_000
        assertEquals(Step.Nothing, next())
        phone = "A"
        auto = false
        assertEquals(Step.Nothing, next())
    }

    @Test
    fun turnedOffTheLinkOfTheServiceGoes() {
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
        link(Link.ON)
        auto = false
        assertEquals(Step.Disconnect, next())
    }

    @Test
    fun anotherPhoneStartsAfresh() {
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
        refused()
        connects(15_000)
        refused()
        phone = "B"
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
    }

    @Test
    fun aCallThatDoesNotEvenStartIsARefusalToo() {
        connects(PhoneInternetPlan.FIRST_DELAY_MS)
        link = Link.OFF
        assertEquals(Step.Wait(15_000), next())
    }
}
