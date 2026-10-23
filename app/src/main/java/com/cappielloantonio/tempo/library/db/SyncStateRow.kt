package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Where the last or running sync stands; a single row. */
@Keep
@Entity(tableName = "sync_state")
data class SyncStateRow(
    @PrimaryKey @ColumnInfo(name = "id") var id: Int = 1,
    /** "full" or "quick". */
    @ColumnInfo(name = "kind") var kind: String? = null,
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
    /** "RUNNING", "DONE", "DONE_PARTIAL", "STOPPED", "FAILED" or "UP_TO_DATE". */
    @ColumnInfo(name = "result") var result: String? = null,
    /** A SyncOutcome.Reason name. */
    @ColumnInfo(name = "failure_reason") var failureReason: String? = null,
    /** The failure's detail, without credentials. */
    @ColumnInfo(name = "error") var error: String? = null,
    @ColumnInfo(name = "full_scan_done") var fullScanDone: Boolean = false,
    @ColumnInfo(name = "last_success_kind") var lastSuccessKind: String? = null,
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
)
