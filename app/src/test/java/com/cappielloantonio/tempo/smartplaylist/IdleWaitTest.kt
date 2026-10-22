package com.cappielloantonio.tempo.smartplaylist

import org.junit.Assert.assertEquals
import org.junit.Test

/** Start-up's regenerations wait for a gap, then for the local library to be idle (FOLLOWUPS 1.13, 5). */
class IdleWaitTest {
    private val posted = ArrayDeque<Pair<Long, Runnable>>()
    private var busyChecks = 0
    private var busyFor = 0
    private var ran = 0

    private val wait = IdleWait(
        post = { delayMs, task -> posted.addLast(delayMs to task) },
        busy = { busyChecks++ < busyFor },
        gapMs = 2_000, checkMs = 500, maxWaitMs = 5_000,
    )

    /** Runs the posted tasks; answers their delays. */
    private fun settle(): List<Long> {
        val delays = mutableListOf<Long>()
        while (posted.isNotEmpty()) posted.removeFirst().let { (delay, task) -> delays += delay; task.run() }
        return delays
    }

    @Test
    fun anIdleAppRunsTheWorkAfterTheGap() {
        wait.then { ran++ }

        assertEquals(0, ran)
        assertEquals(listOf(2_000L), settle())
        assertEquals(1, ran)
    }

    @Test
    fun aBusyAppPutsTheWorkOffUntilItIsIdle() {
        busyFor = 2

        wait.then { ran++ }

        assertEquals(listOf(2_000L, 500L, 500L), settle())
        assertEquals(1, ran)
    }

    @Test
    fun anAppThatStaysBusyGetsTheWorkAfterTheLongestWait() {
        busyFor = Int.MAX_VALUE

        wait.then { ran++ }

        // 2 s gap, then 500 ms checks until 5 s in all
        assertEquals(listOf(2_000L) + List(6) { 500L }, settle())
        assertEquals(1, ran)
    }
}
