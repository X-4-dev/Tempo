package com.cappielloantonio.tempo.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.LiveData
import com.cappielloantonio.tempo.App
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The network the app is on: one place for it (code health NET-4). Six checks each asked Android
 * themselves before (NetworkUtil, MusicUtil's transport memo, the pre-cache's metered and network
 * checks, MediaService's and PlaybackRecovery's callbacks, MainActivity's NetworkInfo and its
 * CONNECTIVITY_ACTION receiver, both deprecated).
 *
 * [state] reads the network as it is now, so it is never stale. Changes reach [listen]ers and
 * [live]'s observers on the main thread, through one default-network callback, registered while
 * anyone listens.
 */
object NetworkMonitor {
    private const val TAG = "NetworkMonitor"

    const val TRANSPORT_NONE = -1
    const val TRANSPORT_OTHER = -2

    /**
     * @param online a network that says it reaches the internet (not "validated": a LAN server
     *   without an internet route, or behind a captive portal, is still reachable)
     * @param transport [NetworkCapabilities.TRANSPORT_WIFI], [NetworkCapabilities.TRANSPORT_CELLULAR],
     *   [TRANSPORT_OTHER] or [TRANSPORT_NONE]
     * @param network the default network, to tell a new one from the same one; null without one
     */
    data class State(val online: Boolean, val unmetered: Boolean, val transport: Int, val network: Network?) {
        val isWifi: Boolean get() = transport == NetworkCapabilities.TRANSPORT_WIFI
        val isCellular: Boolean get() = transport == NetworkCapabilities.TRANSPORT_CELLULAR
    }

    private val OFFLINE = State(online = false, unmetered = false, transport = TRANSPORT_NONE, network = null)

    fun interface Listener {
        /** The default network changed, or its capabilities did; on the main thread. */
        fun onChanged(before: State, now: State)
    }

    private fun connectivity(context: Context): ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

    /** The network now. */
    @JvmStatic
    @JvmOverloads
    fun state(context: Context = App.getContext()): State {
        val manager = connectivity(context) ?: return OFFLINE
        val network = manager.activeNetwork ?: return OFFLINE
        val capabilities = manager.getNetworkCapabilities(network) ?: return OFFLINE.copy(network = network)
        return State(
            online = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            unmetered = !manager.isActiveNetworkMetered,
            transport = transportOf(capabilities),
            network = network,
        )
    }

    private fun transportOf(capabilities: NetworkCapabilities?): Int = when {
        capabilities == null -> TRANSPORT_NONE
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkCapabilities.TRANSPORT_WIFI
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkCapabilities.TRANSPORT_CELLULAR
        else -> TRANSPORT_OTHER
    }

    // ---- Changes --------------------------------------------------------------------------------

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var registeredOn: ConnectivityManager? = null
    // Set where the callback registers, replaced on the main thread as changes come
    @Volatile private var last: State = OFFLINE

    /** [listener] hears of every change from now on, until [unlisten]. */
    @JvmStatic
    fun listen(context: Context, listener: Listener) {
        synchronized(this) {
            listeners.add(listener)
            // Once for the app; again only if Android's manager is another one (a new process' test)
            val manager = connectivity(context.applicationContext)
            if (callback == null || registeredOn !== manager) {
                unregister(context.applicationContext)
                register(context.applicationContext)
            }
        }
    }

    @JvmStatic
    fun unlisten(context: Context, listener: Listener) {
        synchronized(this) {
            listeners.remove(listener)
            if (listeners.isEmpty()) unregister(context.applicationContext)
        }
    }

    private fun register(context: Context) {
        val manager = connectivity(context) ?: return
        last = state(context)
        val registered = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // A network to use again; its capabilities follow in onCapabilitiesChanged
                val capabilities = manager.getNetworkCapabilities(network)
                changed(State(true, capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ?: !manager.isActiveNetworkMetered, transportOf(capabilities), network))
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                changed(State(
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                    transportOf(capabilities),
                    network,
                ))
            }

            override fun onLost(network: Network) {
                lost(network)
            }
        }
        try {
            manager.registerDefaultNetworkCallback(registered)
            callback = registered
            registeredOn = manager
        } catch (e: RuntimeException) {
            // Without it, state() still answers; only the changes go unheard
            Log.w(TAG, "Network callback not registered: $e")
        }
    }

    private fun unregister(context: Context) {
        val registered = callback ?: return
        val manager = registeredOn
        callback = null
        registeredOn = null
        try {
            manager?.unregisterNetworkCallback(registered)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Network callback not unregistered: $e")
        }
    }

    private fun changed(now: State) {
        main.post {
            val before = last
            last = now
            for (listener in listeners) listener.onChanged(before, now)
        }
    }

    // Offline only if the lost network is still the default: a late onLost for the network left
    // behind, after onAvailable for the new one, marked the app offline on the new one (UTIL-11)
    private fun lost(network: Network) {
        main.post {
            if (last.network != network) return@post
            val before = last
            last = OFFLINE
            for (listener in listeners) listener.onChanged(before, OFFLINE)
        }
    }

    /** The network as screens follow it: [state] when first observed, then each change. */
    @JvmStatic
    val live: LiveData<State> = object : LiveData<State>() {
        private val follow = Listener { _, now -> value = now }

        override fun onActive() {
            value = state()
            listen(App.getContext(), follow)
        }

        override fun onInactive() {
            unlisten(App.getContext(), follow)
        }
    }
}
