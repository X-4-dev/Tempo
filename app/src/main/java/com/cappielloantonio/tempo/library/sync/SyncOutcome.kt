package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage

/** Page sizes per listing: 5,000 songs, 2,000 albums, album artists and artist data rows (spec §6.4). */
data class PageSizes(val songs: Int = 5000, val albums: Int = 2000, val artists: Int = 2000, val artistData: Int = 2000)

/** How far a stage is: rows received of the total its first page announced. */
data class SyncProgress(val stage: Stage, val done: Int, val total: Int)

/** How a sync run ended. */
sealed class SyncOutcome {
    /** Finished; the stages whose removals were skipped because the library changed meanwhile. */
    data class Done(val sweepSkipped: Set<Stage>) : SyncOutcome()

    /** Navidrome hasn't scanned since the last sync: only missing artist photos were asked for. */
    object UpToDate : SyncOutcome()

    /** The user stopped it; it can resume from here. */
    data class Stopped(val stage: Stage, val done: Int, val total: Int) : SyncOutcome()

    /** A network failure or a system stop: run again later, and it resumes. */
    data class Retry(val cause: Throwable) : SyncOutcome()

    /** It can't go on without the user (or an update). */
    data class Failed(val reason: Reason, val detail: String?) : SyncOutcome()

    /** SERVER_SCANNING: Navidrome is scanning (its artist data fill included), so nothing was synced. */
    enum class Reason { RESPONSE_CHANGED, SIGN_IN_AGAIN, TOO_MANY_CHANGES, DISK_FULL, NEEDS_FULL_SCAN, SERVER_SCANNING }
}
