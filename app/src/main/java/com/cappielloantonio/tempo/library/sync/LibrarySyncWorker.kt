package com.cappielloantonio.tempo.library.sync

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cappielloantonio.tempo.library.LibraryHealth
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient

/**
 * The library sync as a WorkManager job: a thin shell over [SyncEngine], [FullScan] and [QuickScan] (spec §6.1).
 * It runs as a foreground job with a progress notification when Android allows one, else as a plain
 * job. A retried or system-stopped run resumes where the last one stopped; only the user's Stop
 * marks the sync stopped. No sync starts by itself: the user starts the first one.
 */
class LibrarySyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val serverId = inputData.getString(SyncScheduler.KEY_SERVER_ID) ?: return Result.failure()
        val user = inputData.getString(SyncScheduler.KEY_USER) ?: return Result.failure()
        val kind = inputData.getString(SyncScheduler.KEY_KIND) ?: FULL
        showProgress(null, wait = true)

        val db = LocalLibrary.get().databaseFor(serverId, user) ?: return Result.failure()

        // Bound to this login (LIB-R1): a switch to another account sends it nothing more
        val api = NativeApi.forLogin(serverId, user, SubsonicHttpClient.nativeClient)
        LocalLibrary.syncing = true
        val outcome = try { SyncEngine(
            db = db,
            api = api,
            clock = { System.currentTimeMillis() },
            progress = { progress ->
                setProgressAsync(progressData(progress))
                showProgress(progress, wait = false)
            },
            // Stopped too once the login or the open library is another (LIB-R1): a switch closes this
            // library and cancels the job, and this covers the moment before the cancel lands
            isStopped = { isStopped || !NativeApi.isInUse(serverId, user) || LocalLibrary.get().database() !== db },
            onReady = { LocalLibrary.get().markReady(it) },
            stopIsByUser = { stoppedByUser() },
        ).use { engine -> scanFor(kind, engine, resumeFor(inputData.getBoolean(SyncScheduler.KEY_RESUME, false), runAttemptCount)) }
        } finally {
            LocalLibrary.syncing = false
        }

        afterOutcome(kind, outcome)
        return resultFor(outcome)
    }

    /**
     * Whether the user stopped the sync (Stop, or a logout) rather than the system. Android 12+ says
     * why a job was stopped; on Android 11 a cancelled job is CANCELLED, while one the system stopped
     * goes back to ENQUEUED.
     */
    private fun stoppedByUser(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return isUserStop(stopReason)
        return try {
            WorkManager.getInstance(applicationContext).getWorkInfoById(id).get()?.state == WorkInfo.State.CANCELLED
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Asks to run in the foreground with the notification. Android 12+ refuses a foreground service
     * started from the background (a sync waiting for Wi-Fi and charging often starts so): the job
     * then carries on as a plain one, which the system stops after about 10 minutes and which
     * resumes on its next run.
     */
    private fun showProgress(progress: SyncProgress?, wait: Boolean) {
        try {
            val request = setForegroundAsync(SyncNotification.foregroundInfo(applicationContext, id, progress))
            if (wait) request.get()
        } catch (e: Exception) {
            Log.w(TAG, "Running without a foreground notification", e)
        }
    }

    companion object {
        private const val TAG = "LibrarySyncWorker"
        private const val FULL = "full"
        private const val QUICK = "quick"
        private const val KEY_STAGE = "stage"
        private const val KEY_DONE = "done"
        private const val KEY_TOTAL = "total"

        @VisibleForTesting
        @JvmStatic
        fun resultFor(outcome: SyncOutcome): Result = when (outcome) {
            is SyncOutcome.Done, SyncOutcome.UpToDate -> Result.success()
            is SyncOutcome.Retry -> Result.retry()
            // WorkManager discards a cancelled job's result anyway
            is SyncOutcome.Failed, is SyncOutcome.Stopped -> Result.failure()
        }

        /** Runs the scan [kind] names on [engine]. */
        @VisibleForTesting
        @JvmStatic
        fun scanFor(kind: String, engine: SyncEngine, resume: Boolean): SyncOutcome =
            // a stopped Quick Scan isn't resumed but run again (plan deviation 9)
            if (kind == QUICK) QuickScan(engine).run() else FullScan(engine).run(resume)

        /** A retried or system-stopped run is the same request with the same input: it resumes. */
        @VisibleForTesting
        @JvmStatic
        fun resumeFor(inputResume: Boolean, runAttemptCount: Int): Boolean = inputResume || runAttemptCount > 0

        /** Only the user's Stop (a cancel) counts as stopped; the system's stops leave the sync resumable. */
        @JvmStatic
        fun isUserStop(reason: Int): Boolean = reason == WorkInfo.STOP_REASON_CANCELLED_BY_APP

        /** A finished Full Scan sets the library up; every finished scan rereads the synced libraries. */
        @JvmStatic
        fun afterOutcome(kind: String, outcome: SyncOutcome) {
            if (outcome !is SyncOutcome.Done && outcome != SyncOutcome.UpToDate) return
            if (kind == FULL && outcome is SyncOutcome.Done) LocalLibrary.get().markSetUp()
            // A finished sync wrote the file: whatever was wrong with it is past (LIB-R2)
            LibraryHealth.clear()
            LocalLibrary.get().reloadLibraries()
        }

        @JvmStatic
        fun progressData(progress: SyncProgress): Data =
            workDataOf(KEY_STAGE to progress.stage.name, KEY_DONE to progress.done, KEY_TOTAL to progress.total)

        /** The progress a running sync reported, from its WorkInfo; null before its first page. */
        @JvmStatic
        fun progressFrom(data: Data): SyncProgress? {
            val stage = Stage.values().firstOrNull { it.name == data.getString(KEY_STAGE) } ?: return null
            return SyncProgress(stage, data.getInt(KEY_DONE, 0), data.getInt(KEY_TOTAL, 0))
        }
    }
}
