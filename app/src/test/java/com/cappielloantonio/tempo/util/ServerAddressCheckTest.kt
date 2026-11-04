package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.util.ServerAddressCheck.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressCheckTest {

    private val scheduled = mutableListOf<Runnable>()
    private val check = ServerAddressCheck { task, _ -> scheduled.add(task) }

    @Test
    fun noCredentialsDoesNothing() {
        assertEquals(Action.NONE, ServerAddressCheck.decide(false, false, true, true, true))
    }

    @Test
    fun aCheckInFlightStopsASecondOne() {
        assertEquals(Action.NONE, ServerAddressCheck.decide(true, true, true, false, true))
    }

    @Test
    fun localInUseIsProbedNotPingedThroughTheSharedClient() {
        // away from home the local address has no route; testing it must not route everything there
        assertEquals(Action.PROBE_LOCAL, ServerAddressCheck.decide(true, false, true, true, false))
    }

    @Test
    fun publicInUseProbesLocalOnceTheWindowIsOpen() {
        assertEquals(Action.PROBE_LOCAL, ServerAddressCheck.decide(true, false, true, false, true))
    }

    @Test
    fun publicInUseInsideTheWindowPingsPublic() {
        assertEquals(Action.PING_IN_USE, ServerAddressCheck.decide(true, false, true, false, false))
    }

    @Test
    fun noLocalAddressPingsTheAddressInUse() {
        assertEquals(Action.PING_IN_USE, ServerAddressCheck.decide(true, false, false, false, true))
    }

    @Test
    fun runsAtOnceWhenNothingIsOutstanding() {
        var ran = false
        check.runWhenSettled({ ran = true }, 1000)
        assertTrue(ran)
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun waitsForTheAnswerThenRunsOnce() {
        var runs = 0
        check.begin()
        check.runWhenSettled({ runs++ }, 1000)
        assertEquals(0, runs)

        check.settle()
        assertEquals(1, runs)

        // the time cap firing afterwards must not run it again
        scheduled.forEach { it.run() }
        assertEquals(1, runs)
        assertFalse(check.isSettling)
    }

    @Test
    fun theTimeCapRunsItWhenNoAnswerComes() {
        var runs = 0
        check.begin()
        check.runWhenSettled({ runs++ }, 1000)

        scheduled.forEach { it.run() }
        assertEquals(1, runs)

        // a late answer must not run it a second time
        check.settle()
        assertEquals(1, runs)
    }

    // Code review of UI-D: a check that ends in a logout (the server isn't Navidrome) drops what waited
    @Test
    fun anAbandonedCheckRunsNothingThatWaited() {
        var runs = 0
        check.begin()
        check.runWhenSettled({ runs++ }, 1000)

        check.abandon()
        scheduled.forEach { it.run() }

        assertEquals(0, runs)
        // a later check runs its own tasks at once
        check.runWhenSettled({ runs++ }, 1000)
        assertEquals(1, runs)
    }

    // B19: the connection check's deadline

    @Test
    fun aLocalAddressGetsTheBaseTimeout() {
        assertEquals(2, ServerAddressCheck.pingTimeoutSeconds(2, true))
        assertEquals(7, ServerAddressCheck.pingTimeoutSeconds(7, true))
    }

    @Test
    fun aPublicAddressGetsTwiceAsLongUpToTenSeconds() {
        assertEquals(4, ServerAddressCheck.pingTimeoutSeconds(2, false))
        assertEquals(10, ServerAddressCheck.pingTimeoutSeconds(5, false))
        assertEquals(10, ServerAddressCheck.pingTimeoutSeconds(30, false))
    }

    @Test
    fun theTimeoutIsAtLeastOneSecond() {
        assertEquals(1, ServerAddressCheck.pingTimeoutSeconds(0, true))
        assertEquals(2, ServerAddressCheck.pingTimeoutSeconds(-3, false))
    }
}
