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
 * delete left behind goes on the next launch.
 */
object FreshStart {
    /** Raise in a release to reset every install again. */
    const val RESET_EPOCH = 1

    private const val TAG = "FreshStart"
    private const val MARKER = "fresh_start"
    private const val KEY = "reset_epoch"
    private const val TRASH = "-fresh-start-trash-"
    private const val WORK_DATABASE = "androidx.work.workdb"

    private val backgroundDeleter: Executor by lazy {
        Executors.newSingleThreadExecutor { Thread(it, "fresh-start-delete") }
    }

    @JvmStatic
    fun runIfDue(context: Context) {
        runIfDue(context, RESET_EPOCH, { WorkManager.getInstance(it).run { cancelAllWork(); pruneWork() } }, backgroundDeleter)
    }

    /** Whether it reset. */
    @VisibleForTesting
    fun runIfDue(context: Context, epoch: Int, cancelWork: (Context) -> Unit, deleter: Executor): Boolean {
        val roots = roots(context)
        clearTrash(roots, deleter)

        val marker = context.getSharedPreferences(MARKER, Context.MODE_PRIVATE)
        if (marker.getInt(KEY, 0) >= epoch) return false

        Log.i(TAG, "Resetting the app (epoch $epoch)")
        deletePreferences(context)
        // Not WorkManager's: it is open already (androidx.startup runs before App.onCreate); cancelWork empties it
        context.getDatabasePath("x").parentFile?.listFiles()
            ?.filterNot { it.name.startsWith(WORK_DATABASE) }
            ?.forEach { it.deleteRecursively() }
        roots.forEach { moveAside(it, deleter) }
        cancelWork(context)
        // Synchronous: a crash after this must not reset twice (a crash before it resets again, which is safe)
        marker.edit().putInt(KEY, epoch).commit()
        return true
    }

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
