package com.cappielloantonio.tempo.util

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.TailscaleFakes
import com.cappielloantonio.tempo.util.TailscaleStatus.State
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.SocketException

/** Whether Tailscale is off: installed, and the phone holds no tailnet address (spec, approach 2). */
@RunWith(AndroidJUnit4::class)
class TailscaleStatusTest {
    @get:Rule
    val app = AppRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        TailscaleStatus.reset()
    }

    private fun address(text: String) = InetAddress.getByName(text)

    @Test
    fun aTailnetAddressIsRecognised() {
        for (text in listOf("100.64.0.1", "100.100.100.100", "100.127.255.255", "fd7a:115c:a1e0::1", "fd7a:115c:a1e0:ab12::5")) {
            assertTrue(text, TailscaleStatus.isTailnetAddress(address(text)))
        }
    }

    @Test
    fun addressesOutsideTheTailnetAreNot() {
        for (text in listOf("100.63.255.255", "100.128.0.0", "10.0.2.15", "192.168.1.2", "127.0.0.1", "fd7a:115c:a1e1::1", "fe80::1")) {
            assertFalse(text, TailscaleStatus.isTailnetAddress(address(text)))
        }
    }

    // A carrier's CGNAT gives the mobile interface a 100.64.0.0/10 address too: only VPN
    // interfaces (Android names them tunN) can hold Tailscale's
    @Test
    fun onlyVpnInterfacesAreRead() {
        assertTrue(TailscaleStatus.isVpnInterface("tun0"))
        assertTrue(TailscaleStatus.isVpnInterface("tun12"))
        for (name in listOf("rmnet_data0", "rmnet0", "ccmni1", "wlan0", "eth0", "lo", "dummy0")) {
            assertFalse(name, TailscaleStatus.isVpnInterface(name))
        }
    }

    @Test
    fun withoutTailscaleInstalledItsNotInstalled() {
        TailscaleStatus.addresses = { listOf(address("100.64.0.5")) }

        assertEquals(State.NOT_INSTALLED, TailscaleStatus.state(context))
    }

    @Test
    fun installedWithATailnetAddressIsConnected() {
        TailscaleFakes.installed()
        TailscaleFakes.on()

        assertEquals(State.CONNECTED, TailscaleStatus.state(context))
    }

    @Test
    fun installedWithoutATailnetAddressIsOff() {
        TailscaleFakes.installed()
        TailscaleFakes.off()

        assertEquals(State.OFF, TailscaleStatus.state(context))
    }

    @Test
    fun addressesThatCantBeReadAreUnknown() {
        TailscaleFakes.installed()
        TailscaleFakes.online()
        TailscaleStatus.addresses = { throw SocketException("no") }

        assertEquals(State.UNKNOWN, TailscaleStatus.state(context))
        assertFalse(TailscaleStatus.blocksServer(context))
    }

    @Test
    fun offButOfflineDoesntBlock() {
        TailscaleFakes.installed()
        TailscaleFakes.off()

        TailscaleFakes.online()
        assertTrue(TailscaleStatus.blocksServer(context))

        TailscaleFakes.offline()
        assertFalse(TailscaleStatus.blocksServer(context))
    }

    @Test
    fun onlineWithTailscaleOnDoesntBlock() {
        TailscaleFakes.installed()
        TailscaleFakes.on()
        TailscaleFakes.online()

        assertFalse(TailscaleStatus.blocksServer(context))
    }

    @Test
    fun openIntentIsNullWithoutTailscale() {
        assertNull(TailscaleStatus.openIntent(context))
    }

    @Test
    fun openIntentStartsTailscaleInANewTask() {
        TailscaleFakes.installed()

        val intent = TailscaleStatus.openIntent(context)
        assertNotNull(intent)
        intent!!
        assertEquals(TailscaleStatus.PACKAGE, intent.component?.packageName ?: intent.`package`)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
