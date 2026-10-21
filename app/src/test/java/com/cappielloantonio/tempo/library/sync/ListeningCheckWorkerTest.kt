package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic

/** The listening check runs only when a generator needs listening data, and only for the login it was queued for (spec §12.2). */
class ListeningCheckWorkerTest {
    private lateinit var app: MockedStatic<App>
    private val gate = ListeningCheckWorker.gate
    private val ran = mutableListOf<String>()

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        FakePreferences.installOn(app).edit().putString("server_id", "s1").putString("user", "u1").apply()
    }

    @After
    fun tearDown() {
        ListeningCheckWorker.gate = gate
        app.close()
    }

    private fun run(server: String? = "s1", user: String? = "u1") =
        ListeningCheckWorker.runIfWanted(server, user) { s, u -> ran += "$s/$u" }

    @Test
    fun withTheGateClosedNothingIsAsked() {
        ListeningCheckWorker.gate = { false }

        run()

        assertEquals(emptyList<String>(), ran)
    }

    @Test
    fun withTheGateOpenTheCheckRuns() {
        ListeningCheckWorker.gate = { true }

        run()

        assertEquals(listOf("s1/u1"), ran)
    }

    @Test
    fun aCheckQueuedForAnotherLoginDoesntRun() {
        ListeningCheckWorker.gate = { true }

        run(user = "someone")

        assertEquals(emptyList<String>(), ran)
    }

    @Test
    fun theGateIsClosedUntilStartUpOpensIt() {
        assertEquals(false, gate())
    }
}
