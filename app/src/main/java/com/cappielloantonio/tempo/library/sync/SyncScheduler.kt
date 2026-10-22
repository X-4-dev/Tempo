package com.cappielloantonio.tempo.library.sync

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.LiveData
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.util.Preferences
import java.util.UUID
import java.util.concurrent.TimeUnit

/** What the scheduler asks of WorkManager (tests stand in for it: it isn't initialised under Robolectric). */
interface WorkOps {
    fun enqueueUnique(name: String, policy: ExistingWorkPolicy, request: OneTimeWorkRequest)
    fun cancelUnique(name: String)
    fun observe(name: String): LiveData<List<WorkInfo>>
    fun cancelIntent(id: UUID): PendingIntent
}

/**
 * Starts, stops and watches the library sync: one unique job per server and user (spec §6.1). A
 * second "Sync now" keeps the one already queued; "Sync now anyway" replaces it with one that
 * needs only a connection.
 */
object SyncScheduler {
    private const val TAG = "SyncScheduler"
    const val KEY_SERVER_ID = "server_id"
    const val KEY_USER = "user"
    const val KEY_KIND = "kind"
    const val KEY_RESUME = "resume"

    private object WorkManagerOps : WorkOps {
        // WorkManager is looked up on each call, never when this class loads
        private fun manager() = WorkManager.getInstance(App.getContext())

        override fun enqueueUnique(name: String, policy: ExistingWorkPolicy, request: OneTimeWorkRequest) {
            manager().enqueueUniqueWork(name, policy, request)
        }

        override fun cancelUnique(name: String) {
            try {
                manager().cancelUniqueWork(name)
            } catch (e: RuntimeException) {
                // WorkManager not initialised (or no context yet): nothing can be running
                Log.w(TAG, "Couldn't cancel $name", e)
            }
        }

        override fun observe(name: String): LiveData<List<WorkInfo>> = manager().getWorkInfosForUniqueWorkLiveData(name)

        override fun cancelIntent(id: UUID): PendingIntent = manager().createCancelPendingIntent(id)
    }

    @VisibleForTesting
    @JvmStatic
    var work: WorkOps = WorkManagerOps

    @JvmStatic
    fun uniqueName(serverId: String, user: String): String = "library-sync-$serverId-$user"

    @JvmStatic
    fun buildRequest(kind: String, resume: Boolean, anyway: Boolean, serverId: String, user: String, setting: String?): OneTimeWorkRequest =
        OneTimeWorkRequest.Builder(LibrarySyncWorker::class.java)
            .setConstraints(if (anyway) SyncConstraints.anyway() else SyncConstraints.forSetting(setting))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(KEY_SERVER_ID to serverId, KEY_USER to user, KEY_KIND to kind, KEY_RESUME to resume))
            .build()

    /**
     * Queues a sync of the signed-in server and user. Remembers what it queued, since WorkInfo
     * doesn't expose a request's input: "Sync now anyway" queues the same again.
     */
    @JvmStatic
    fun enqueue(context: Context, kind: String, resume: Boolean, anyway: Boolean) {
        val serverId = Preferences.getServerId() ?: return
        val user = Preferences.getUser() ?: return
        val setting = Preferences.getLibrarySyncNetwork()
        val request = buildRequest(kind, resume, anyway, serverId, user, setting)
        work.enqueueUnique(uniqueName(serverId, user), if (anyway) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
        Preferences.setLibrarySyncWaiting(if (anyway) SyncConstraints.ANY else setting, kind, resume)
    }

    /** "Sync now anyway": the sync that was waiting, again, needing only a connection. */
    @JvmStatic
    fun enqueueAnyway(context: Context) =
        enqueue(context, Preferences.getLibrarySyncWaitingKind(), Preferences.getLibrarySyncWaitingResume(), true)

    /**
     * Queues the listening check for the signed-in login (StartUpWork calls it once start-up has
     * settled); one already queued is kept. It needs a connection. Answers the request's id, null
     * without a login.
     */
    @JvmStatic
    @JvmOverloads
    fun enqueueListeningCheck(context: Context?, delayMs: Long = 0): UUID? {
        val serverId = Preferences.getServerId() ?: return null
        val user = Preferences.getUser() ?: return null
        val request = OneTimeWorkRequest.Builder(ListeningCheckWorker::class.java)
            .setConstraints(SyncConstraints.anyway())
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_SERVER_ID to serverId, KEY_USER to user))
            .build()
        work.enqueueUnique(listeningCheckName(serverId, user), ExistingWorkPolicy.KEEP, request)
        return request.id
    }

    /** The signed-in login's listening check jobs; null without a login. */
    @JvmStatic
    fun observeListeningCheck(): LiveData<List<WorkInfo>>? {
        val serverId = Preferences.getServerId() ?: return null
        val user = Preferences.getUser() ?: return null
        return work.observe(listeningCheckName(serverId, user))
    }

    private fun listeningCheckName(serverId: String, user: String) = "listening-check-$serverId-$user"

    @JvmStatic
    fun cancel(context: Context?, serverId: String, user: String) = work.cancelUnique(uniqueName(serverId, user))

    @JvmStatic
    fun observe(context: Context?, serverId: String, user: String): LiveData<List<WorkInfo>> = work.observe(uniqueName(serverId, user))
}
