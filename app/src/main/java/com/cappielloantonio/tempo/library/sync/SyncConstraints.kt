package com.cappielloantonio.tempo.library.sync

import androidx.work.Constraints
import androidx.work.NetworkType
import com.cappielloantonio.tempo.R

/** What a library sync waits for, from Settings › Local library › "Sync on" (spec §6.2). */
object SyncConstraints {
    const val WIFI_CHARGING = "wifi_charging"
    const val WIFI = "wifi"
    const val ANY = "any"

    /** Wi-Fi and charging (the default, also for an unknown value), Wi-Fi only, or any network. */
    @JvmStatic
    fun forSetting(setting: String?): Constraints = when (setting) {
        WIFI -> Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()
        ANY -> anyway()
        else -> Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build()
    }

    /** "Sync now anyway": a connection is enough. */
    @JvmStatic
    fun anyway(): Constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** The "Waiting for…" text of a sync held back by [setting]; null for any network. */
    @JvmStatic
    fun waitingFor(setting: String?): Int? = when (setting) {
        WIFI -> R.string.library_waiting_wifi
        ANY -> null
        else -> R.string.library_waiting_wifi_charging
    }
}
