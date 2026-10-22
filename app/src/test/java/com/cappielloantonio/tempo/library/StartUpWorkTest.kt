package com.cappielloantonio.tempo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What runs once start-up has settled, instead of fixed delays (the check was 30 s in, the
 * regenerations 5 s): the listening check, then the generators that read listening data, so none is
 * one start behind.
 */
class StartUpWorkTest {
    private var setUp = true
    private var shown = true
    private var online = true
    private val log = mutableListOf<String>()
    private val settledWaits = ArrayDeque<Runnable>()
    private val checkWaits = ArrayDeque<Runnable>()
    private val laterSetUp = ArrayDeque<Runnable>()

    private val work = StartUpWork(
        whenSettled = { settledWaits.addLast(it) },
        librarySetUp = { setUp },
        whenSetUpLater = { laterSetUp.addLast(it) },
        generatorsShown = { shown },
        online = { online },
        enqueueCheck = { log += "check"; "id" },
        whenCheckDone = { _, then -> checkWaits.addLast(then) },
        regenerate = { listening -> log += if (listening) "regenerate listening" else "regenerate others" },
    )

    private fun settle() = settledWaits.removeFirst().run()

    @Test
    fun nothingRunsBeforeStartUpHasSettled() {
        work.afterStartUp()

        assertTrue(log.isEmpty())
    }

    @Test
    fun theCheckGoesFirstAndTheGeneratorsThatReadListeningWaitForIt() {
        work.afterStartUp()
        settle()

        assertEquals(listOf("check", "regenerate others"), log)

        checkWaits.removeLast().run()
        assertEquals(listOf("check", "regenerate others", "regenerate listening"), log)
    }

    @Test
    fun offlineTheGeneratorsDontWaitForACheckThatCantRun() {
        online = false

        work.afterStartUp()
        settle()

        assertEquals(listOf("check", "regenerate others", "regenerate listening"), log)
    }

    @Test
    fun withTheSmartPlaylistsHiddenOnlyTheCheckRuns() {
        shown = false

        work.afterStartUp()
        settle()

        assertEquals(listOf("check"), log)
        assertTrue("nothing waits for the check", checkWaits.isEmpty())
    }

    @Test
    fun beforeTheFirstSyncTheCheckWaitsForItAndTheGeneratorsDont() {
        // Nothing to check yet; the generators wait for the library themselves
        setUp = false

        work.afterStartUp()
        settle()
        assertEquals(listOf("regenerate others", "regenerate listening"), log)

        setUp = true
        laterSetUp.removeFirst().run()
        assertEquals(listOf("regenerate others", "regenerate listening", "check"), log)
    }
}
