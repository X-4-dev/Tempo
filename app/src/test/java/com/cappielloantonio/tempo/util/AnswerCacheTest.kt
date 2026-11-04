package com.cappielloantonio.tempo.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.function.Consumer

/** One answer shared by the callers asking while it is on its way, and for a while after (DATA-9). */
class AnswerCacheTest {
    private var now = 0L

    // The requests sent, for the test to answer
    private val sent = mutableListOf<Consumer<String?>>()
    private val handedOut = mutableListOf<Runnable>()
    private val kept = mutableListOf<String>()
    private var cache = AnswerCache<String>(30_000, { now }, Runnable::run, { onAnswer -> sent.add(Consumer { onAnswer.accept(it) }) }, { kept.add(it) })

    private val answers = mutableListOf<String?>()
    private fun ask() = cache.get { answers.add(it) }

    @After
    fun tearDown() = AccountScope.switched()

    @Test
    fun callersAskingTogetherShareOneRequest() {
        ask()
        ask()

        sent.single().accept("lists")

        assertEquals(listOf("lists", "lists"), answers)
        assertEquals(listOf("lists"), kept)
    }

    @Test
    fun anAnswerIsKeptForAWhile() {
        ask()
        sent.single().accept("lists")

        now += 29_000
        ask()
        assertEquals(1, sent.size)

        now += 2_000
        ask()
        assertEquals(2, sent.size)
    }

    @Test
    fun aFailureIsHandedOnButNotKept() {
        ask()
        ask()
        sent.single().accept(null)

        ask()

        assertEquals(listOf<String?>(null, null), answers)
        assertEquals(2, sent.size)
        assertTrue(kept.isEmpty())
    }

    @Test
    fun invalidatingAsksAgain() {
        ask()
        sent.single().accept("lists")

        cache.invalidate()
        ask()

        assertEquals(2, sent.size)
    }

    @Test
    fun anAnswerToARequestSentBeforeAnInvalidateIsDroppedAndTheWaitingAskedForAgain() {
        ask()
        cache.invalidate()
        assertEquals(2, sent.size)

        sent[0].accept("old")
        assertTrue(answers.isEmpty())
        sent[1].accept("new")

        assertEquals(listOf("new"), answers)
        assertEquals(listOf("new"), kept)
    }

    @Test
    fun anAccountSwitchClearsItOnceRegistered() {
        cache = cache.clearedOnAccountSwitch()
        ask()
        sent.single().accept("one's lists")

        AccountScope.switched()
        ask()

        assertEquals(2, sent.size)
    }

    @Test
    fun aKeptAnswerIsHandedOutThroughTheExecutor() {
        cache = AnswerCache(30_000, { now }, { handedOut.add(it) }, { onAnswer -> sent.add(Consumer { onAnswer.accept(it) }) })
        ask()
        sent.single().accept("lists")
        answers.clear()

        ask()

        assertTrue(answers.isEmpty())
        handedOut.forEach(Runnable::run)
        assertEquals(listOf("lists"), answers)
    }
}
