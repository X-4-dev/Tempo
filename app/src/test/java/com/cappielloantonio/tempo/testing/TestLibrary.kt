package com.cappielloantonio.tempo.testing

import android.content.Context
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import java.util.concurrent.Executor

/**
 * A test's local library (code health LIB-X2): a [LocalLibrary] built with lanes, an opener and a
 * context the test chooses, installed as the app's. The lanes can be changed mid-test (a held read,
 * answers in place), as the old `executorsForTesting` did, without a hook in the app's class.
 */
object TestLibrary {
    /** The library's lanes; each starts as the app's own. */
    object Lanes : LocalLibrary.Lanes {
        @Volatile override var reads: Executor = LocalLibrary.productionLanes.reads
        @Volatile override var writes: Executor = LocalLibrary.productionLanes.writes
        @Volatile override var searches: Executor = LocalLibrary.productionLanes.searches
        @Volatile override var main: Executor = LocalLibrary.productionLanes.main

        fun useProduction() {
            reads = LocalLibrary.productionLanes.reads
            writes = LocalLibrary.productionLanes.writes
            searches = LocalLibrary.productionLanes.searches
            main = LocalLibrary.productionLanes.main
        }
    }

    @Volatile private var opener: ((Context, String) -> LibraryDatabase)? = null
    // Tests on several threads set it: App's static mock answers only on the thread that made it
    @Volatile private var context: Context? = null
    @Volatile private var installed: LocalLibrary? = null

    /** The installed test library; made and installed when the app's isn't one. */
    @JvmStatic
    fun library(): LocalLibrary {
        val current = LocalLibrary.get()
        if (current === installed) return current
        return make()
    }

    /**
     * The app's library (a test's or the production one, whichever screens are already watching)
     * stands for one that has finished a Full Scan: screen tests that sign in without a library,
     * so Home opens. Call it on the main thread.
     */
    @JvmStatic
    fun pretendSetUp(): LocalLibrary = LocalLibrary.get().also { it.pretendSetUp() }

    private fun make(): LocalLibrary {
        val made = LocalLibrary(
            Lanes,
            LocalLibrary.Opener { context, name, reads, writes ->
                opener?.invoke(context, name) ?: LocalLibrary.Opener.ROOM.open(context, name, reads, writes)
            },
            { context ?: App.getContext() },
        )
        installed = made
        LocalLibrary.install(made)
        return made
    }

    /** Reads (and writes) on [reads], answers on [main], searches on [searches]. */
    @JvmStatic
    @JvmOverloads
    fun lanes(reads: Executor, main: Executor, searches: Executor = reads): LocalLibrary {
        val library = library()
        Lanes.reads = reads
        Lanes.writes = reads
        Lanes.searches = searches
        Lanes.main = main
        return library
    }

    /** Tests open files that allow queries on the main thread (their lanes run in place). */
    @JvmStatic
    fun opener(open: (Context, String) -> LibraryDatabase): LocalLibrary {
        opener = open
        return library()
    }

    @JvmStatic
    fun context(context: Context): LocalLibrary {
        this.context = context
        return library()
    }

    /** Back to the app's own library, lanes, opener and context, the test library closed. */
    @JvmStatic
    fun reset() {
        installed = null
        LocalLibrary.install(null)
        Lanes.useProduction()
        opener = null
        context = null
    }
}
