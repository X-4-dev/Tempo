package com.cappielloantonio.tempo.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

/** The app's one view of the network (code health NET-4). */
@RunWith(AndroidJUnit4::class)
class NetworkMonitorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val connectivity get() = shadowOf(context.getSystemService(ConnectivityManager::class.java))

    private fun capabilities(vararg transports: Int, unmetered: Boolean = true): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        val shadow = shadowOf(capabilities)
        transports.forEach { shadow.addTransportType(it) }
        shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (unmetered) shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return capabilities
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun oneCallbackForEveryListenerAndNoneOnceTheLastHasGone() {
        val first = NetworkMonitor.Listener { _, _ -> }
        val second = NetworkMonitor.Listener { _, _ -> }

        NetworkMonitor.listen(context, first)
        NetworkMonitor.listen(context, second)
        assertEquals(1, connectivity.networkCallbacks.size)

        NetworkMonitor.unlisten(context, first)
        assertEquals(1, connectivity.networkCallbacks.size)
        NetworkMonitor.unlisten(context, second)
        assertTrue(connectivity.networkCallbacks.isEmpty())
    }

    @Test
    fun changesReachTheListenersOnTheMainThreadWithWhatCameBefore() {
        val heard = mutableListOf<Pair<NetworkMonitor.State, NetworkMonitor.State>>()
        val listener = NetworkMonitor.Listener { before, now -> heard += before to now }
        NetworkMonitor.listen(context, listener)
        try {
            val callback = connectivity.networkCallbacks.single()
            val mobile = mock(Network::class.java)

            callback.onCapabilitiesChanged(mobile, capabilities(NetworkCapabilities.TRANSPORT_CELLULAR, unmetered = false))
            assertTrue("not until the main thread runs it", heard.isEmpty())
            idle()
            callback.onLost(mobile)
            idle()

            val (_, onMobile) = heard[0]
            assertTrue(onMobile.online)
            assertFalse(onMobile.unmetered)
            assertTrue(onMobile.isCellular)
            assertEquals(mobile, onMobile.network)
            val (before, lost) = heard[1]
            assertEquals(onMobile, before)
            assertFalse(lost.online)
            assertEquals(NetworkMonitor.TRANSPORT_NONE, lost.transport)
        } finally {
            NetworkMonitor.unlisten(context, listener)
        }
    }

    @Test
    fun aLateLossOfTheNetworkLeftBehindDoesntMarkTheAppOffline() {
        // UTIL-11: Wi-Fi to mobile, then Wi-Fi's onLost after mobile's onAvailable
        val heard = mutableListOf<NetworkMonitor.State>()
        val listener = NetworkMonitor.Listener { _, now -> heard += now }
        NetworkMonitor.listen(context, listener)
        try {
            val callback = connectivity.networkCallbacks.single()
            val wifi = mock(Network::class.java)
            val mobile = mock(Network::class.java)
            callback.onCapabilitiesChanged(wifi, capabilities(NetworkCapabilities.TRANSPORT_WIFI))
            callback.onCapabilitiesChanged(mobile, capabilities(NetworkCapabilities.TRANSPORT_CELLULAR, unmetered = false))
            callback.onLost(wifi)
            idle()

            assertEquals(2, heard.size)
            assertTrue(heard.last().online)
            assertEquals(mobile, heard.last().network)

            callback.onLost(mobile)
            idle()
            assertFalse(heard.last().online)
        } finally {
            NetworkMonitor.unlisten(context, listener)
        }
    }

    @Test
    fun theStateIsReadAsItIsNow() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val active = manager.activeNetwork!!

        connectivity.setNetworkCapabilities(active, capabilities(NetworkCapabilities.TRANSPORT_WIFI))
        val wifi = NetworkMonitor.state(context)
        assertTrue(wifi.online)
        assertTrue(wifi.isWifi)
        assertEquals(active, wifi.network)

        connectivity.setNetworkCapabilities(active, capabilities(NetworkCapabilities.TRANSPORT_CELLULAR))
        assertTrue(NetworkMonitor.state(context).isCellular)

        connectivity.setNetworkCapabilities(active, ShadowNetworkCapabilities.newInstance())
        assertFalse("no internet capability", NetworkMonitor.state(context).online)
    }

    @Test
    fun theLiveStateStartsAtTheNetworkAndFollowsIt() {
        val seen = mutableListOf<NetworkMonitor.State>()
        val observer = androidx.lifecycle.Observer<NetworkMonitor.State> { seen += it }

        val app = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.App::class.java)
        app.`when`<Context> { com.cappielloantonio.tempo.App.getContext() }.thenReturn(context)
        NetworkMonitor.live.observeForever(observer)
        try {
            assertEquals(1, seen.size)
            // The default network itself (UTIL-11: another one's loss leaves the app online)
            connectivity.networkCallbacks.single().onLost(context.getSystemService(ConnectivityManager::class.java).activeNetwork!!)
            idle()
            assertFalse(seen.last().online)
        } finally {
            NetworkMonitor.live.removeObserver(observer)
            app.close()
        }
        assertTrue(connectivity.networkCallbacks.isEmpty())
    }
}
