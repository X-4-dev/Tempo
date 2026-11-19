package com.cappielloantonio.tempo.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Whether Tailscale is what keeps the server out of reach (docs/superpowers/specs/
 * 2026-11-19-tailscale-off-alert-design.md): the Tailscale app is installed and the phone holds no
 * tailnet address. A connected Tailscale gives the phone an address in 100.64.0.0/10 and in
 * fd7a:115c:a1e0::/48; reading the phone's addresses needs no permission, and tells Tailscale apart
 * from any other VPN. The Android app exposes no status of its own to other apps.
 */
object TailscaleStatus {
    private const val TAG = "TailscaleStatus"

    const val PACKAGE = "com.tailscale.ipn"

    enum class State { NOT_INSTALLED, CONNECTED, OFF, UNKNOWN }

    private val TAILNET_V6_PREFIX = byteArrayOf(0xfd.toByte(), 0x7a, 0x11, 0x5c, 0xa1.toByte(), 0xe0.toByte())

    // VPN interfaces only (Android names them tunN): a carrier's CGNAT hands mobile interfaces
    // 100.64.0.0/10 addresses too, which read as Tailscale on while it was off
    private val realAddresses: () -> List<InetAddress> = {
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        interfaces.filter { it.isUp && isVpnInterface(it.name) }.flatMap { it.inetAddresses.toList() }
    }

    /** A VPN's interface: Android's VpnService names them tunN. */
    @JvmStatic
    fun isVpnInterface(name: String): Boolean = name.startsWith("tun")

    /** The phone's addresses on up VPN interfaces; tests replace it. May throw [java.net.SocketException]. */
    @VisibleForTesting
    @JvmStatic
    var addresses: () -> List<InetAddress> = realAddresses

    @VisibleForTesting
    @JvmStatic
    fun reset() {
        addresses = realAddresses
    }

    @JvmStatic
    fun state(context: Context): State {
        if (!isInstalled(context)) return State.NOT_INSTALLED
        val held = try {
            addresses()
        } catch (e: Exception) {
            // Not knowing must not say Tailscale is off (spec anti-goal)
            Log.w(TAG, "Addresses not read: $e")
            return State.UNKNOWN
        }
        return if (held.any(::isTailnetAddress)) State.CONNECTED else State.OFF
    }

    @JvmStatic
    fun isTailnetAddress(address: InetAddress): Boolean {
        val bytes = address.address
        return when (address) {
            // 100.64.0.0/10
            is Inet4Address -> bytes[0] == 100.toByte() && (bytes[1].toInt() and 0xC0) == 64
            is Inet6Address -> TAILNET_V6_PREFIX.indices.all { bytes[it] == TAILNET_V6_PREFIX[it] }
            else -> false
        }
    }

    /** Online, yet Tailscale is off: the reason a Tailscale-only server doesn't answer. */
    @JvmStatic
    fun blocksServer(context: Context): Boolean =
        NetworkMonitor.state(context).online && state(context) == State.OFF

    /** Tailscale's launch intent in a new task, or null when it isn't installed. */
    @JvmStatic
    fun openIntent(context: Context): Intent? =
        context.packageManager.getLaunchIntentForPackage(PACKAGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
