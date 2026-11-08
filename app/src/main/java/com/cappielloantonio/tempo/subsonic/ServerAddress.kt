package com.cappielloantonio.tempo.subsonic

import android.content.Context
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.repository.SystemRepository
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import com.cappielloantonio.tempo.util.NetworkMonitor
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.ServerAddressCheck

/**
 * Which of the server's two addresses the app uses, its local (LAN) one or its public one, decided
 * for the whole app (v1 review NET-2). The decision lived in MainActivity, made only as it resumed:
 * playback started at home on the local address kept it after the phone left home with the screen
 * off, and every next song, retry, cover and scrobble went to an address with no route until the app
 * was opened again.
 *
 * - When the default network changes while the local address is in use, the public one is used at
 *   once (every network reaches it), and then the local one is probed in the background.
 * - When it changes while the public one is in use, the local one is probed too: arriving home
 *   moves back to it without opening the app.
 * - [decide] probes on request: the activity's check (ServerReachability, which keeps the dialogs),
 *   and PlaybackRecovery before each retry.
 *
 * The local address is only ever tested through a client of its own ([probe]), never by making it
 * the address in use first (see ServerAddressCheck). One probe at a time; callers asking meanwhile
 * get its answer. A network change drops the answer of a probe sent before it and probes again.
 * Main thread only.
 */
@MainThread
object ServerAddress {
    fun interface Answer {
        /** The local address' answer, or null when it gave none (or there is none to ask). */
        fun onAnswer(response: SubsonicResponse?)
    }

    /** Pings [address] through a client of its own, answering once on the main thread. */
    fun interface Probe {
        fun ping(address: String, answer: (SubsonicResponse?) -> Unit)
    }

    private val defaultProbe = Probe { address, answer ->
        SystemRepository().probe(App.getSubsonicClientFor(address), ServerAddressCheck.PROBE_TIMEOUT_MS) { answer(it) }
    }

    @VisibleForTesting
    @JvmStatic
    var probe: Probe = defaultProbe

    private var probing = false
    // The probe whose answer counts; a network change moves past one sent on the network left behind
    private var round = 0
    private val waiting = ArrayList<Answer>()
    private var started = false

    private val networkListener = NetworkMonitor.Listener { before, now -> onNetworkChanged(before, now) }

    /** Follows the network from now on, for the life of the process (App.onCreate). */
    @JvmStatic
    fun start(context: Context) {
        if (started) return
        started = true
        NetworkMonitor.listen(context.applicationContext, networkListener)
    }

    @VisibleForTesting
    @JvmStatic
    fun onNetworkChanged(before: NetworkMonitor.State, now: NetworkMonitor.State) {
        // Only another network: a change of the same one's capabilities (signal, metering) moves nothing
        if (before.network == now.network || localAddress() == null) return
        // Leaving the network the local address may have answered on
        use(local = false)
        // A probe under way was sent on the network left behind: its answer says nothing of this one
        if (probing) {
            probing = false
            round++
        }
        if (now.online) decide(null) else answerWaiting(null)
    }

    /**
     * Probes the local address and uses whichever address answers: the local one if it does, else
     * the public one. [answer] then gets the probe's answer, at once (null) without a local address.
     * Joins a probe already under way.
     */
    @JvmStatic
    fun decide(answer: Answer?) {
        val local = localAddress()
        if (local == null) {
            answer?.onAnswer(null)
            return
        }
        if (answer != null) waiting += answer
        if (probing) return
        probing = true
        val sent = ++round
        probe.ping(local) { response ->
            if (sent != round) return@ping
            probing = false
            // Stamped on the answer: the activity's next probe waits its window from here
            Preferences.setServerSwitchableTimer()
            // Logged out, or another login, meanwhile: the answer says nothing of the address now
            if (localAddress() == local) use(local = response != null)
            answerWaiting(response)
        }
    }

    private fun answerWaiting(response: SubsonicResponse?) {
        val answers = ArrayList(waiting)
        waiting.clear()
        for (each in answers) each.onAnswer(response)
    }

    private fun use(local: Boolean) {
        if (Preferences.isInUseServerAddressLocal() == local) return
        Preferences.switchInUseServerAddress()
        App.refreshSubsonicClient()
    }

    // The saved login's local address, if it has one and the login is proven
    private fun localAddress(): String? {
        if (Preferences.isLoginPending()) return null
        return Preferences.getLocalAddress()?.takeIf { it.isNotEmpty() }
    }

    /** Forgets a probe under way and the callers waiting on it (tests). */
    @VisibleForTesting
    @JvmStatic
    fun reset() {
        probing = false
        waiting.clear()
        probe = defaultProbe
    }
}
