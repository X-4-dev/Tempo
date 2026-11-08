package com.cappielloantonio.tempo.library.db

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper

/** A use of a library after [LocalLibrary.close][com.cappielloantonio.tempo.library.LocalLibrary.close]: its file isn't opened again. */
class LibraryClosedException : IllegalStateException("The local library was closed")

/**
 * Room's open helper, which stays closed once closed (v1 review LIB-3). Room opens the file again for
 * any query made after [SupportSQLiteOpenHelper.close] (checked on Room 2.7.2): a sync page, the
 * listening check or a list's next page that outlived an account switch reopened the old account's
 * file and kept its connections for the rest of the process. Each such use now throws
 * [LibraryClosedException] instead.
 */
class ClosedForGood(private val delegate: SupportSQLiteOpenHelper.Factory) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        Helper(delegate.create(configuration))

    private class Helper(private val helper: SupportSQLiteOpenHelper) : SupportSQLiteOpenHelper by helper {
        private var closed = false

        // One lock for both: a close waits for an open under way, and nothing opens after it
        override val writableDatabase: SupportSQLiteDatabase
            get() = synchronized(this) {
                if (closed) throw LibraryClosedException()
                helper.writableDatabase
            }

        override val readableDatabase: SupportSQLiteDatabase
            get() = synchronized(this) {
                if (closed) throw LibraryClosedException()
                helper.readableDatabase
            }

        override fun close() = synchronized(this) {
            closed = true
            helper.close()
        }
    }
}
