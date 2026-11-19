package com.cappielloantonio.tempo.testing

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.cappielloantonio.tempo.util.TailscaleStatus
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.net.InetAddress

/**
 * The phone's network and Tailscale as the Tailscale checks see them, in Robolectric tests.
 * Robolectric's network has no INTERNET capability, so it counts as offline until [online].
 */
object TailscaleFakes {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val connectivity get() = context.getSystemService(ConnectivityManager::class.java)

    private fun capabilities(internet: Boolean): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        if (internet) shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        return capabilities
    }

    @JvmStatic
    fun online() = shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities(true))

    @JvmStatic
    fun offline() = shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities(false))

    /** Tailscale installed, with a launcher activity (a bare package has no launch intent). */
    @JvmStatic
    fun installed() {
        val packages = shadowOf(context.packageManager)
        packages.installPackage(PackageInfo().apply { packageName = TailscaleStatus.PACKAGE })
        packages.addActivityIfNotPresent(launcher)
        packages.addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    /** Its activity first: Robolectric keeps a removed package's activities, and then trips on them. */
    @JvmStatic
    fun uninstalled() {
        val packages = shadowOf(context.packageManager)
        packages.removeActivity(launcher)
        packages.removePackage(TailscaleStatus.PACKAGE)
    }

    private val launcher = ComponentName(TailscaleStatus.PACKAGE, "${TailscaleStatus.PACKAGE}.MainActivity")

    /** The phone holds no tailnet address. */
    @JvmStatic
    fun off() {
        TailscaleStatus.addresses = { listOf(InetAddress.getByName("10.0.2.15")) }
    }

    /** The phone holds a tailnet address. */
    @JvmStatic
    fun on() {
        TailscaleStatus.addresses = { listOf(InetAddress.getByName("10.0.2.15"), InetAddress.getByName("100.64.0.9")) }
    }
}
