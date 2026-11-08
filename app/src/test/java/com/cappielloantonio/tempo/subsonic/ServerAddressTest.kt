package com.cappielloantonio.tempo.subsonic

import android.net.Network
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.util.NetworkMonitor
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times

/** The app-wide choice between the server's local and public addresses (v1 review NET-2). */
@RunWith(AndroidJUnit4::class)
class ServerAddressTest {
    @get:Rule
    val app = AppRule()

    private val public = "https://music.example"
    private val local = "http://192.168.1.2:4533"
    private val probes = mutableListOf<Pair<String, (SubsonicResponse?) -> Unit>>()
    private val wifi = mock(Network::class.java)
    private val mobile = mock(Network::class.java)

    private fun on(network: Network?) = NetworkMonitor.State(online = network != null, unmetered = network == wifi, transport = -1, network = network)

    @Before
    fun setUp() {
        Preferences.setServer(public)
        Preferences.setLocalAddress(local)
        ServerAddress.probe = ServerAddress.Probe { address, answer -> probes += address to answer }
    }

    @After
    fun tearDown() {
        ServerAddress.reset()
    }

    private fun answerProbe(reachable: Boolean) {
        val (_, answer) = probes.removeAt(0)
        answer(if (reachable) SubsonicResponse() else null)
    }

    private fun refreshes(count: Int) = app.app.verify({ App.refreshSubsonicClient() }, times(count))

    @Test
    fun leavingTheNetworkOnTheLocalAddressMovesToThePublicOneAtOnce() {
        Preferences.setInUseServerAddress(local)

        ServerAddress.onNetworkChanged(on(wifi), on(mobile))

        // Before the probe answers: nothing is sent to the address with no route meanwhile
        assertEquals(public, Preferences.getInUseServerAddress())
        refreshes(1)
        assertEquals(listOf(local), probes.map { it.first })
        answerProbe(reachable = false)
        assertEquals(public, Preferences.getInUseServerAddress())
        refreshes(1)
    }

    @Test
    fun aNewNetworkWhereTheLocalAddressAnswersMovesBackToIt() {
        Preferences.setInUseServerAddress(local)

        ServerAddress.onNetworkChanged(on(wifi), on(mobile))
        answerProbe(reachable = true)

        assertEquals(local, Preferences.getInUseServerAddress())
        refreshes(2)
    }

    @Test
    fun arrivingHomeOnThePublicAddressMovesToTheLocalOne() {
        ServerAddress.onNetworkChanged(on(mobile), on(wifi))

        assertEquals(public, Preferences.getInUseServerAddress())
        answerProbe(reachable = true)
        assertEquals(local, Preferences.getInUseServerAddress())
        refreshes(1)
    }

    @Test
    fun theSameNetworkChangingItsCapabilitiesMovesNothing() {
        Preferences.setInUseServerAddress(local)

        ServerAddress.onNetworkChanged(on(wifi), on(wifi).copy(unmetered = false))

        assertEquals(local, Preferences.getInUseServerAddress())
        assertTrue(probes.isEmpty())
        refreshes(0)
    }

    @Test
    fun goingOfflineMovesToThePublicAddressWithoutAProbe() {
        Preferences.setInUseServerAddress(local)

        ServerAddress.onNetworkChanged(on(wifi), on(null))

        assertEquals(public, Preferences.getInUseServerAddress())
        assertTrue(probes.isEmpty())
    }

    @Test
    fun withoutALocalAddressNothingMovesAndADecisionAnswersAtOnce() {
        Preferences.setLocalAddress(null)
        var answered = false

        ServerAddress.onNetworkChanged(on(wifi), on(mobile))
        ServerAddress.decide { response -> answered = true; assertNull(response) }

        assertTrue(answered)
        assertTrue(probes.isEmpty())
        refreshes(0)
    }

    @Test
    fun askingDuringAProbeSharesItsAnswer() {
        val answers = mutableListOf<SubsonicResponse?>()

        ServerAddress.decide { answers += it }
        ServerAddress.decide { answers += it }

        assertEquals(1, probes.size)
        answerProbe(reachable = true)
        assertEquals(2, answers.size)
        assertTrue(answers.all { it != null })
    }

    @Test
    fun aProbeSentOnTheNetworkLeftBehindIsAskedAgain() {
        val answers = mutableListOf<SubsonicResponse?>()

        ServerAddress.decide { answers += it }
        ServerAddress.onNetworkChanged(on(wifi), on(mobile))
        assertEquals(2, probes.size)

        // The first probe answered from home: it says nothing of the network now
        answerProbe(reachable = true)
        assertEquals(public, Preferences.getInUseServerAddress())
        assertTrue(answers.isEmpty())

        answerProbe(reachable = false)
        assertEquals(public, Preferences.getInUseServerAddress())
        assertEquals(listOf<SubsonicResponse?>(null), answers)
    }

    @Test
    fun goingOfflineDuringAProbeAnswersItsCallers() {
        val answers = mutableListOf<SubsonicResponse?>()

        ServerAddress.decide { answers += it }
        ServerAddress.onNetworkChanged(on(wifi), on(null))

        assertEquals(listOf<SubsonicResponse?>(null), answers)
        answerProbe(reachable = true)
        assertEquals(public, Preferences.getInUseServerAddress())
        assertEquals(1, answers.size)
    }

    @Test
    fun anAnswerForALoginLeftMeanwhileMovesNothing() {
        ServerAddress.decide(null)
        // Logged out while the probe ran
        Preferences.setLocalAddress(null)
        Preferences.setServer(null)

        answerProbe(reachable = true)

        app.app.verify({ App.refreshSubsonicClient() }, never())
    }

    @Test
    fun aLoginStillBeingCheckedIsLeftAlone() {
        Preferences.setLoginPending(true)

        ServerAddress.onNetworkChanged(on(wifi), on(mobile))

        assertTrue(probes.isEmpty())
    }
}
