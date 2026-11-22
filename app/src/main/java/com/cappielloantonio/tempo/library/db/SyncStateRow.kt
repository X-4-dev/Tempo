package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.library.Stage

/** Where the last or running sync stands; a single row. */
@Keep
@Entity(tableName = "sync_state")
data class SyncStateRow(
    @PrimaryKey @ColumnInfo(name = "id") var id: Int = 1,
    @ColumnInfo(name = "kind") var kind: ScanKind? = null,
    @ColumnInfo(name = "scan_id") var scanId: Long = 0,
    /** A [com.cappielloantonio.tempo.library.Stage] name, "SWEEP" or "FINISH". */
    @ColumnInfo(name = "stage") var stage: String? = null,
    @ColumnInfo(name = "next_offset") var nextOffset: Int = 0,
    /** The stage's first page's total; -1 when not known yet. */
    @ColumnInfo(name = "stage_first_total") var stageFirstTotal: Int = -1,
    @ColumnInfo(name = "stage_last_total") var stageLastTotal: Int = -1,
    @ColumnInfo(name = "stage_received") var stageReceived: Int = 0,
    /** Comma-separated stage names whose count guards held. */
    @ColumnInfo(name = "sweep_ok") var sweepOk: String = "",
    @ColumnInfo(name = "scan_moved") var scanMoved: Boolean = false,
    @ColumnInfo(name = "started_at") var startedAt: Long = 0,
    @ColumnInfo(name = "finished_at") var finishedAt: Long = 0,
    @ColumnInfo(name = "last_scan_at_start") var lastScanAtStart: String? = null,
    @ColumnInfo(name = "last_scan_seen") var lastScanSeen: String? = null,
    @ColumnInfo(name = "pending_watermark") var pendingWatermark: Long = 0,
    /** The newest album importedAt of the last successful scan, in ms. */
    @ColumnInfo(name = "watermark") var watermark: Long = 0,
    @ColumnInfo(name = "ready_genres") var readyGenres: Boolean = false,
    @ColumnInfo(name = "ready_artists") var readyArtists: Boolean = false,
    @ColumnInfo(name = "ready_albums") var readyAlbums: Boolean = false,
    @ColumnInfo(name = "ready_songs") var readySongs: Boolean = false,
    @ColumnInfo(name = "result") var result: ScanResult? = null,
    /** A SyncOutcome.Reason name. */
    @ColumnInfo(name = "failure_reason") var failureReason: String? = null,
    /** The failure's detail, without credentials. */
    @ColumnInfo(name = "error") var error: String? = null,
    @ColumnInfo(name = "full_scan_done") var fullScanDone: Boolean = false,
    @ColumnInfo(name = "last_success_kind") var lastSuccessKind: ScanKind? = null,
    @ColumnInfo(name = "last_success_at") var lastSuccessAt: Long = 0,
    @ColumnInfo(name = "last_success_last_scan") var lastSuccessLastScan: String? = null,
    /** Listening data is fresh up to this time (ms): the start of the last sync that wrote it, or of the last complete listening check. */
    @ColumnInfo(name = "listening_mark") var listeningMark: Long = 0,
    /** Whether a listening check has run (album and artist loves come only from it): Home's starred and Recently played sections read the local copy from then on. */
    @ColumnInfo(name = "listening_checked", defaultValue = "0") var listeningChecked: Boolean = false,
    /** The newest artist data `changedAt` synced (ms): Quick Scan's `changedSince`. Null until a sync has read the listing. */
    @ColumnInfo(name = "artist_data_mark") var artistDataMark: Long? = null,
    @ColumnInfo(name = "ready_artist_data", defaultValue = "0") var readyArtistData: Boolean = false,
    /** A sync didn't start because Navidrome was scanning; cleared when one starts. The last result stays as it was. */
    @ColumnInfo(name = "waiting_for_scan", defaultValue = "0") var waitingForScan: Boolean = false,
    /** Quick Scan's artist data phase: the listing pass it was reading (its mark and Navidrome's lastScan) and how far it got, so a killed run carries on. */
    @ColumnInfo(name = "artist_data_pass") var artistDataPass: String? = null,
    @ColumnInfo(name = "artist_data_offset", defaultValue = "0") var artistDataOffset: Int = 0,
    /** Navidrome's `lastImport` when this sync started (spec 2026-11-09 §5.1); a Full Scan keeps it across a resume. */
    @ColumnInfo(name = "last_import_at_start") var lastImportAtStart: String? = null,
    /** The `lastImport` last read from the server, to tell when an import happened mid-sync. */
    @ColumnInfo(name = "last_import_seen") var lastImportSeen: String? = null,
    /** The `lastImport` at the start of the last successful sync: Quick Scan is up to date only while it holds. */
    @ColumnInfo(name = "last_success_last_import") var lastSuccessLastImport: String? = null,
    /** Comma-separated listing stage names whose listing answered in this Full Scan (not a 404). */
    @ColumnInfo(name = "listings_answered", defaultValue = "") var listingsAnswered: String = "",
    @ColumnInfo(name = "ready_tags", defaultValue = "0") var readyTags: Boolean = false,
    @ColumnInfo(name = "ready_artist_sounds_like", defaultValue = "0") var readyArtistSoundsLike: Boolean = false,
    @ColumnInfo(name = "ready_album_sounds_like", defaultValue = "0") var readyAlbumSoundsLike: Boolean = false,
    @ColumnInfo(name = "ready_same_audio", defaultValue = "0") var readySameAudio: Boolean = false,
    /**
     * Where the genre tables' rows come from (spec 2026-11-22 §5.3): [GENRE_SOURCE_FILE] (Navidrome's
     * file genres) until the server's sound genre tree has been imported, then [GENRE_SOURCE_SOUND]
     * (AudioMuse's `audiogenre`), for good.
     */
    @ColumnInfo(name = "genre_source", defaultValue = "0") var genreSource: Int = GENRE_SOURCE_FILE,
    /** The stored genre tree's `changedAt` (ms); null until a tree with one has been read. */
    @ColumnInfo(name = "genre_tree_changed_at") var genreTreeChangedAt: Long? = null,
) {
    companion object {
        const val GENRE_SOURCE_FILE = 0
        const val GENRE_SOURCE_SOUND = 1
    }

    /** Whether [stage] has been fully read once, so its lists can be read locally. */
    fun isReady(stage: Stage): Boolean = when (stage) {
        Stage.GENRES -> readyGenres
        Stage.ARTISTS -> readyArtists
        Stage.ALBUMS -> readyAlbums
        Stage.SONGS -> readySongs
        Stage.ARTIST_DATA -> readyArtistData
        Stage.TAGS -> readyTags
        Stage.ARTIST_SOUNDS_LIKE -> readyArtistSoundsLike
        Stage.ALBUM_SOUNDS_LIKE -> readyAlbumSoundsLike
        Stage.SAME_AUDIO -> readySameAudio
    }

    fun setReady(stage: Stage) {
        when (stage) {
            Stage.GENRES -> readyGenres = true
            Stage.ARTISTS -> readyArtists = true
            Stage.ALBUMS -> readyAlbums = true
            Stage.SONGS -> readySongs = true
            Stage.ARTIST_DATA -> readyArtistData = true
            Stage.TAGS -> readyTags = true
            Stage.ARTIST_SOUNDS_LIKE -> readyArtistSoundsLike = true
            Stage.ALBUM_SOUNDS_LIKE -> readyAlbumSoundsLike = true
            Stage.SAME_AUDIO -> readySameAudio = true
        }
    }

    /** The stage the scan is in or stopped in; null before a scan, and at its sweep and finish steps. */
    fun currentStage(): Stage? = Stage.values().firstOrNull { it.name == stage }

    /** A Full Scan that stopped, failed, or was cut off while running: one that can be resumed. */
    fun isInterruptedFullScan(): Boolean = kind == ScanKind.FULL && result?.interrupted == true
}
