package com.cappielloantonio.tempo.sonic

import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.AccountScope

/**
 * A journey being picked in the song menu (spec 2026-11-09 T9): "Start a journey here" remembers
 * the song, and every other song's menu then offers "Journey here", which plays AudioMuse's path
 * between the two. Kept for the session only; another account's song is never sent to the next
 * account's server.
 */
object SonicJourney {
    /** Songs asked of `findSonicPath`. */
    const val SIZE = 25

    @JvmStatic
    @Volatile
    var start: Child? = null

    init {
        AccountScope.onSwitch { start = null }
    }
}
