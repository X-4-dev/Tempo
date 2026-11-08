package com.cappielloantonio.tempo.util

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.work.WorkManager
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Resets the whole app once per [RESET_EPOCH], as an uninstall and reinstall would: preferences,
 * databases, files, caches and the external files (downloads included) on every volume. Runs first
 * in `App.onCreate`, before anything reads a preference or opens a database.
 *
 * Big folders are moved aside at once and deleted on a background thread; whatever an interrupted
 * delete left behind goes on the next launch, also found on the background thread (a launch that
 * resets nothing reads only the epoch on the main thread).
 *
 * At 1.0.0 the epoch is a baseline, not a pending wipe: a new install has nothing to reset and only stores it.
 */
object FreshStart {
    /** Raise in a release to reset every install again. */
    const val RESET_EPOCH = 1

    private const val TAG = "FreshStart"
    private const val MARKER = "fresh_start"
    private const val KEY = "reset_epoch"
    private const val TRASH = "-fresh-start-trash-"

    private val backgroundDeleter: Executor by lazy { AppExecutors.lowPriority() }

    @JvmStatic
    fun runIfDue(context: Context) {
        runIfDue(context, RESET_EPOCH, { WorkManager.getInstance(it).run { cancelAllWork(); pruneWork() } }, backgroundDeleter)
    }

    /** Whether it reset. */
    @VisibleForTesting
    fun runIfDue(context: Context, epoch: Int, cancelWork: (Context) -> Unit, deleter: Executor): Boolean {
        val marker = context.getSharedPreferences(MARKER, Context.MODE_PRIVATE)
        if (marker.getInt(KEY, 0) >= epoch) {
            // Nothing to reset: only the epoch is read here. Finding the volumes and an interrupted
            // delete's leftovers reads the disk, so it waits for the background lane (code health ST-1)
            deleter.execute { clearTrash(roots(context), deleter) }
            return false
        }

        // No marker and no settings: a new install. Nothing to delete, and no WorkManager to start
        // before the first frame (v1 review UTIL-5)
        if (marker.getInt(KEY, 0) == 0 && !hasOtherPreferences(context)) {
            marker.edit().putInt(KEY, epoch).commit()
            return false
        }

        val roots = roots(context)
        clearTrash(roots, deleter)

        Log.i(TAG, "Resetting the app (epoch $epoch)")
        deletePreferences(context)
        context.getDatabasePath("x").parentFile?.listFiles()?.forEach { it.deleteRecursively() }
        roots.forEach { moveAside(it, deleter) }
        cancelWork(context)
        // Synchronous: a crash after this must not reset twice (a crash before it resets again, which is safe)
        marker.edit().putInt(KEY, epoch).commit()
        return true
    }

    private fun hasOtherPreferences(context: Context): Boolean =
        File(context.dataDir, "shared_prefs").list()?.any { it.endsWith(".xml") && it != "$MARKER.xml" } == true

    private fun roots(context: Context): List<File> =
        listOfNotNull(context.filesDir, context.cacheDir) +
            context.getExternalFilesDirs(null).filterNotNull() +
            context.externalCacheDirs.filterNotNull()

    private fun deletePreferences(context: Context) {
        File(context.dataDir, "shared_prefs").listFiles()
            ?.map { it.name }
            ?.filter { it.endsWith(".xml") }
            ?.map { it.removeSuffix(".xml") }
            ?.filter { it != MARKER }
            ?.forEach { context.deleteSharedPreferences(it) }
    }

    /** Moves the directory's children into a sibling trash directory, then deletes that on [deleter]. */
    private fun moveAside(dir: File, deleter: Executor) {
        val children = dir.listFiles()?.takeIf { it.isNotEmpty() } ?: return
        val parent = dir.parentFile
        val trash = parent?.let { File(it, ".${dir.name}$TRASH${System.nanoTime()}") }
        if (trash == null || !trash.mkdirs()) {
            children.forEach { child -> deleter.execute { child.deleteRecursively() } }
            return
        }
        for (child in children) {
            if (!child.renameTo(File(trash, child.name))) deleter.execute { child.deleteRecursively() }
        }
        deleter.execute { trash.deleteRecursively() }
    }

    private fun clearTrash(roots: List<File>, deleter: Executor) {
        roots.mapNotNull { it.parentFile }.distinct()
            .flatMap { parent -> parent.listFiles()?.filter { it.isDirectory && it.name.contains(TRASH) } ?: emptyList() }
            .forEach { trash -> deleter.execute { trash.deleteRecursively() } }
    }
}
