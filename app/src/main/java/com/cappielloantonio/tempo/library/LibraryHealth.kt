package com.cappielloantonio.tempo.library

import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import android.util.Log
import androidx.annotation.StringRes
import com.cappielloantonio.tempo.R

/**
 * What went wrong with the local library's file, wherever it was noticed (code health LIB-R2,
 * LIB-R5): a full disk, a disk error, a state that couldn't be read, or a damaged file that SQLite
 * removed. Only the sync mapped a full disk before; a read or a write that hit one failed without a
 * word. The library's status line (Settings, the setup page) says the last one, until the next
 * library is opened or a sync finishes.
 */
object LibraryHealth {
    private const val TAG = "LibraryHealth"

    enum class Problem(@StringRes val text: Int) {
        DISK_FULL(R.string.library_disk_full),
        DISK_ERROR(R.string.library_problem_disk_error),
        UNREADABLE(R.string.library_problem_unreadable),
        REBUILT(R.string.library_problem_rebuilt),
    }

    @Volatile private var problem: Problem? = null

    /** The last problem, or null. */
    @JvmStatic
    fun problem(): Problem? = problem

    /** [failure] came from the library: a disk problem is kept for the status line. */
    @JvmStatic
    fun report(failure: Throwable) {
        val found = diskProblem(failure) ?: return
        Log.e(TAG, "The local library hit $found", failure)
        problem = found
    }

    /** The library's state couldn't be read when it opened. */
    @JvmStatic
    fun unreadable(failure: Throwable) {
        problem = diskProblem(failure) ?: Problem.UNREADABLE
        Log.e(TAG, "The local library's state couldn't be read", failure)
    }

    /** SQLite found the file damaged and removed it (with its -wal and -shm): it starts empty. */
    @JvmStatic
    fun rebuilt(path: String?) {
        Log.e(TAG, "The local library was damaged and removed: $path")
        problem = Problem.REBUILT
    }

    /** A library opened, or a sync finished: what was wrong is past. */
    @JvmStatic
    fun clear() {
        problem = null
    }

    private fun diskProblem(failure: Throwable): Problem? {
        var cause: Throwable? = failure
        while (cause != null) {
            if (cause is SQLiteFullException) return Problem.DISK_FULL
            if (cause is SQLiteDiskIOException) return Problem.DISK_ERROR
            cause = cause.cause
        }
        return null
    }
}
