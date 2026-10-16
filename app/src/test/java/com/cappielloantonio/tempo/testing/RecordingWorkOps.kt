package com.cappielloantonio.tempo.testing

import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import com.cappielloantonio.tempo.library.sync.SyncScheduler
import com.cappielloantonio.tempo.library.sync.WorkOps
import java.util.UUID

/**
 * Stands in for WorkManager (not initialised under Robolectric, and `work-testing` isn't approved):
 * records what the app enqueues and cancels, and answers `observe` with LiveData the test sets.
 * [install] puts it in [SyncScheduler.work]; [close] puts the real one back.
 */
class RecordingWorkOps : WorkOps, AutoCloseable {
    class Enqueued(val name: String, val policy: ExistingWorkPolicy, val request: OneTimeWorkRequest)

    val enqueued = mutableListOf<Enqueued>()
    val cancelled = mutableListOf<String>()
    private val infos = mutableMapOf<String, MutableLiveData<List<WorkInfo>>>()
    private var previous: WorkOps? = null

    fun install(): RecordingWorkOps = apply {
        previous = SyncScheduler.work
        SyncScheduler.work = this
    }

    /** The LiveData `observe` answers for [name]; set its value to stand for a running or waiting sync. */
    fun infos(name: String): MutableLiveData<List<WorkInfo>> = infos.getOrPut(name) { MutableLiveData(emptyList()) }

    override fun enqueueUnique(name: String, policy: ExistingWorkPolicy, request: OneTimeWorkRequest) {
        enqueued += Enqueued(name, policy, request)
    }

    override fun cancelUnique(name: String) {
        cancelled += name
    }

    override fun observe(name: String): LiveData<List<WorkInfo>> = infos(name)

    override fun cancelIntent(id: UUID): PendingIntent = PendingIntent.getBroadcast(
        ApplicationProvider.getApplicationContext(), 0, Intent("cancel-$id"), PendingIntent.FLAG_IMMUTABLE
    )

    override fun close() {
        previous?.let { SyncScheduler.work = it }
    }

    companion object {
        /** A WorkInfo in [state] (the constructor WorkManager itself uses). */
        @JvmStatic
        fun info(state: WorkInfo.State, runAttemptCount: Int = 0, progress: androidx.work.Data = androidx.work.Data.EMPTY): WorkInfo =
            WorkInfo(UUID.randomUUID(), state, emptySet(), androidx.work.Data.EMPTY, progress, runAttemptCount, 0)
    }
}
