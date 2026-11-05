package com.cappielloantonio.tempo.library

import android.content.Context
import androidx.work.WorkInfo
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.library.sync.LibrarySyncWorker
import com.cappielloantonio.tempo.library.sync.SyncConstraints
import com.cappielloantonio.tempo.library.sync.SyncNotification
import com.cappielloantonio.tempo.library.sync.SyncOutcome
import com.cappielloantonio.tempo.library.sync.SyncProgress
import java.text.DateFormat
import java.text.NumberFormat
import java.time.ZoneId
import java.util.Date
import java.util.TimeZone

/** What the sync job is doing now: running (with its last progress), or waiting for its setting, or neither. */
data class LiveStatus(val syncing: Boolean, val progress: SyncProgress?, val waitingSetting: String?)

/** The status line of Settings › Local library. */
object SyncStatusText {
    private val idle = LiveStatus(syncing = false, progress = null, waitingSetting = null)

    /**
     * From the job's WorkInfos: running shows the progress it reported; queued before its first run
     * waits for [waitingSetting]; queued again after a run is a retry in backoff, shown as running
     * at the stored progress rather than as waiting.
     */
    @JvmStatic
    fun liveStatus(infos: List<WorkInfo>?, state: SyncStateRow?, waitingSetting: String?): LiveStatus {
        val info = infos?.firstOrNull { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } ?: return idle
        return when {
            info.state == WorkInfo.State.RUNNING -> LiveStatus(true, LibrarySyncWorker.progressFrom(info.progress) ?: storedProgress(state), null)
            info.runAttemptCount > 0 -> LiveStatus(true, storedProgress(state), null)
            else -> LiveStatus(false, null, waitingSetting)
        }
    }

    private fun storedProgress(state: SyncStateRow?): SyncProgress? {
        val stage = state?.currentStage() ?: return null
        if (state.stageFirstTotal < 0) return null
        return SyncProgress(stage, state.stageReceived, state.stageFirstTotal)
    }

    /**
     * The last sync on one line; a second only when something needs doing (waiting for its network,
     * why it failed, removals skipped, Navidrome still scanning). The counts live behind Size
     * (owner, 2026-10-30).
     */
    @JvmStatic
    fun describe(
        context: Context,
        state: SyncStateRow?,
        live: LiveStatus,
        zone: ZoneId,
        serverVersion: String?,
    ): String {
        if (live.syncing) return SyncNotification.text(context, live.progress)

        val lines = mutableListOf<String>()
        live.waitingSetting?.let { setting -> SyncConstraints.waitingFor(setting)?.let { lines += context.getString(it) } }

        lines += lastSyncLine(context, state, zone)
        when (state?.result) {
            ScanResult.FAILED -> lines += failure(context, state, serverVersion)
            ScanResult.DONE_PARTIAL -> lines += context.getString(R.string.library_sweep_skipped)
            else -> {}
        }
        // A sync that waited for Navidrome's scan left the last result as it was: not a failure
        if (state?.waitingForScan == true) lines += context.getString(R.string.library_server_scanning)
        // A problem with the library's file, wherever it was met (LIB-R2, LIB-R5)
        LibraryHealth.problem()?.let { problem ->
            val text = context.getString(problem.text)
            if (text !in lines) lines += text
        }
        return lines.joinToString("\n")
    }

    /**
     * The status's first line, also atop Sync now: never synced, where a stopped sync got to, or
     * the last sync's time and kind, with "failed" or "stopped" when it didn't finish.
     */
    @JvmStatic
    fun lastSyncLine(context: Context, state: SyncStateRow?, zone: ZoneId): String = when (state?.result) {
        null -> context.getString(R.string.library_never_synced)
        ScanResult.STOPPED, ScanResult.RUNNING -> stopped(context, state, zone, NumberFormat.getIntegerInstance())
        ScanResult.FAILED -> lastSync(context, state.kind, state.finishedAt, R.string.library_result_failed, zone)
        else -> lastSync(context, state.lastSuccessKind, state.lastSuccessAt, null, zone)
    }

    /** A sync that stopped, or that was interrupted and isn't queued: where it got to. */
    private fun stopped(context: Context, state: SyncStateRow, zone: ZoneId, numbers: NumberFormat): String {
        val stage = state.currentStage()
        if (stage == null || state.stageFirstTotal < 0) {
            // A stopped sync never finished, so it has no finish time: when it started
            val at = if (state.finishedAt > 0) state.finishedAt else state.startedAt
            return lastSync(context, state.kind, at, R.string.library_result_stopped, zone)
        }
        return context.getString(R.string.library_stopped_at, SyncNotification.stageName(context, stage), numbers.format(state.stageReceived), numbers.format(state.stageFirstTotal))
    }

    /** A null [result] is a finished sync, which says nothing more. */
    private fun lastSync(context: Context, kind: ScanKind?, at: Long, result: Int?, zone: ZoneId): String {
        val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).apply { timeZone = TimeZone.getTimeZone(zone) }
        val kindName = context.getString(if (kind == ScanKind.QUICK) R.string.library_quick_scan else R.string.library_full_scan)
        if (result == null) return context.getString(R.string.library_last_sync_done, format.format(Date(at)), kindName)
        return context.getString(R.string.library_last_sync, format.format(Date(at)), kindName, context.getString(result))
    }

    private fun failure(context: Context, state: SyncStateRow, serverVersion: String?): String = when (state.failureReason) {
        SyncOutcome.Reason.RESPONSE_CHANGED.name ->
            context.getString(R.string.library_response_changed, serverVersion ?: context.getString(R.string.login_server_type_unknown))
        SyncOutcome.Reason.SIGN_IN_AGAIN.name -> context.getString(R.string.library_sign_in_again)
        SyncOutcome.Reason.TOO_MANY_CHANGES.name -> context.getString(R.string.library_too_many_changes, state.error ?: "?")
        SyncOutcome.Reason.DISK_FULL.name -> context.getString(R.string.library_disk_full)
        SyncOutcome.Reason.NEEDS_FULL_SCAN.name -> context.getString(R.string.library_needs_full_scan)
        else -> state.error ?: context.getString(R.string.library_result_failed)
    }
}
