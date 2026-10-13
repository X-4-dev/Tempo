package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.function.Consumer

/** One answer shared by the callers asking while it is on its way, and for a while after. */
class SharedAnswerTest {
    private var now = 0L
    private val shared = SharedAnswer<String>(30_000) { now }

    // The requests sent, for the test to answer
    private val sent = mutableListOf<Consumer<String?>>()
    private val request = SharedAnswer.Request<String> { onAnswer -> sent.add(Consumer { onAnswer.accept(it) }) }

    private val answers = mutableListOf<String?>()
    private fun ask(key: Any = "server") = shared.get(key, request) { answers.add(it) }

    @Test
    fun callersAskingTogetherShareOneRequest() {
        ask()
        ask()

        sent.single().accept("lists")

        assertEquals(listOf("lists", "lists"), answers)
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
    }

    @Test
    fun anotherServerAsksAgain() {
        ask("one")
        sent.single().accept("one's lists")

        ask("two")

        assertEquals(2, sent.size)
    }

    @Test
    fun aRequestForTheOldServerAnsweringLateLeavesTheNewOneWaiting() {
        ask("one")
        ask("two")
        assertEquals(2, sent.size)

        sent[0].accept("one's lists")
        ask("two")
        sent[1].accept("two's lists")

        // The second "two" joined the request still on its way, not a new one
        assertEquals(2, sent.size)
        assertEquals(listOf("one's lists", "two's lists", "two's lists"), answers)
    }

    @Test
    fun forgettingAsksAgain() {
        ask()
        sent.single().accept("lists")

        shared.forget()
        ask()

        assertEquals(2, sent.size)
    }
}
