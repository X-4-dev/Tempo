package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child

/** Which of a queue's songs "Save as playlist" saves: all of them in track order, or from the current song on. */
object QueuePlaylistSelection {
    /**
     * [rows] in track order; with [fromCurrent], from the row being played: the first row holding
     * [currentId] at or after [playerIndex] (mapping only drops rows, so a song's row sits at or
     * after its place on the player). The whole list when there is no such row.
     */
    @JvmStatic
    fun select(rows: List<Child>, fromCurrent: Boolean, currentId: String?, playerIndex: Int): List<Child> {
        if (!fromCurrent || currentId == null) return rows
        val start = (maxOf(playerIndex, 0) until rows.size).firstOrNull { rows[it].id == currentId } ?: return rows
        return rows.subList(start, rows.size)
    }

    /** "From current song only" is offered for the current queue once it is past its first song. */
    @JvmStatic
    fun offersFromCurrent(isCurrentQueue: Boolean, currentTrackOrder: Int?): Boolean =
        isCurrentQueue && currentTrackOrder != null && currentTrackOrder > 0
}
