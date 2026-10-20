package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.LiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The music libraries (the toolbar's library choice, Settings), from the local copy. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MusicFoldersTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Preferences.setServerId("srv-1")
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        FreshProcess.reset()
        server.close()
    }

    private fun <T> last(live: LiveData<T>): T? {
        val seen = mutableListOf<T?>()
        live.observeForever { seen += it }
        library.idle()
        return seen.lastOrNull()
    }

    @Test
    fun theMusicFoldersAreTheSyncedLibraries() {
        library.seed {
            library(1, "Music")
            album(AlbumRow(id = "a1", name = "A", libraryId = 1))
        }
        library.db.syncDao().replaceLibraries(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Empty")))
        LocalLibrary.get().reloadLibraries()

        val folders = last(DirectoryRepository().musicFolders)!!

        assertEquals(listOf("1" to "Music"), folders.map { it.id to it.name })
        assertEquals(0, server.count("getMusicFolders"))
    }
}
