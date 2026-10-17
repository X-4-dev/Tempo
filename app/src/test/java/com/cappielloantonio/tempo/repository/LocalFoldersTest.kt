package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.LiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * The folder view built from the local copy (plan deviation 26), as Navidrome's Subsonic folder
 * view is on the owner's server: the index is the album artists grouped by Navidrome's letters, an
 * artist's folder lists its albums, an album's folder its songs.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalFoldersTest {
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

    /** An album artist: [sort] is Navidrome's orderArtistName (lower case, article stripped, accents folded). */
    private fun InMemoryLibrary.albumArtist(id: String, name: String, sort: String, lib: Int = 1) = seed {
        artist(ArtistRow(id = id, name = name, sortName = sort))
        album(AlbumRow(id = "al-$id-$lib", name = "Album of $name", albumArtistId = id, libraryId = lib))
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

    @Test
    fun theIndexIsTheAlbumArtistsByFirstLetter() {
        library.albumArtist("beatles", "The Beatles", "beatles")
        library.albumArtist("abba", "ABBA", "abba")
        library.albumArtist("10cc", "10cc", "10cc")
        library.albumArtist("zappa", "Frank Zappa", "zappa frank")
        library.albumArtist("x", "X", "x")
        library.albumArtist("edith", "Édith Piaf", "edith piaf")
        library.albumArtist("disney", "[Disney]", "[disney]")
        library.albumArtist("bfe", "B FROM E", "b from e")
        library.albumArtist("korean", "이문세", "이문세")
        // Credited on tracks only: not an album artist, not in the index
        library.seed { artist(ArtistRow(id = "guest", name = "Guest", sortName = "guest")) }

        val index = last(DirectoryRepository().getIndexes(null, null))!!

        assertEquals(
            listOf(
                "#" to listOf("10cc", "이문세"),
                "A" to listOf("ABBA"),
                "B" to listOf("B FROM E", "The Beatles"),
                "E" to listOf("Édith Piaf"),
                "X-Z" to listOf("X", "Frank Zappa"),
                "[Unknown]" to listOf("[Disney]"),
            ),
            index.indices!!.map { group -> group.name to group.artists!!.map { it.name } },
        )
        assertEquals("beatles", index.indices!![2].artists!![1].id)
        assertEquals(0, server.count("getIndexes"))
    }

    @Test
    fun anArtistsFolderListsItsAlbumsAsFolders() {
        library.seed {
            artist(ArtistRow(id = "miles", name = "Miles Davis", sortName = "miles davis"))
            album(AlbumRow(id = "late", name = "Tutu", sortName = "tutu", albumArtistId = "miles", maxYear = 1986, coverArt = "al-late"))
            album(AlbumRow(id = "jan", name = "Zebra", sortName = "zebra", albumArtistId = "miles", maxYear = 1957, date = "1957-01-10"))
            album(AlbumRow(id = "dec", name = "Ahead", sortName = "ahead", albumArtistId = "miles", maxYear = 1957, date = "1957-12-01"))
            // Credited through the album_artist join (a split album)
            album(AlbumRow(id = "split", name = "Split", sortName = "split", albumArtistId = "other", maxYear = 1990), artists = listOf("miles"))
            artist(ArtistRow(id = "other", name = "Other", sortName = "other"))
        }

        val folder = last(DirectoryRepository().getMusicDirectory("miles"))!!

        assertEquals("miles", folder.id)
        assertEquals("Miles Davis", folder.name)
        val children = folder.children!!
        // Navidrome's order: by year, then release date
        assertEquals(listOf("jan", "dec", "late", "split"), children.map { it.id })
        assertTrue(children.all { it.isDir })
        assertEquals("Tutu", children[2].title)
        assertEquals("al-late", children[2].coverArtId)
        assertEquals(1986, children[2].year)
        assertEquals("miles", children[2].parentId)
    }

    @Test
    fun anAlbumsFolderListsItsSongs() {
        library.seed {
            artist(ArtistRow(id = "ar", name = "Artist", sortName = "artist"))
            album(AlbumRow(id = "al", name = "Album", albumArtistId = "ar"))
            song(SongRow(id = "d2t1", albumId = "al", title = "Two-one", disc = 2, track = 1))
            song(SongRow(id = "d1t2", albumId = "al", title = "One-two", disc = 1, track = 2))
            song(SongRow(id = "d1t1", albumId = "al", title = "One-one", disc = 1, track = 1))
        }

        val folder = last(DirectoryRepository().getMusicDirectory("al"))!!

        assertEquals("Album", folder.name)
        assertEquals("ar", folder.parentId)
        assertEquals(listOf("d1t1", "d1t2", "d2t1"), folder.children!!.map { it.id })
        assertTrue(folder.children!!.none { it.isDir })
        assertTrue(folder.children!!.all { it.parentId == "al" })
    }

    @Test
    fun aFolderThatIsNotSyncedAnswersNothing() {
        assertEquals(null, last(DirectoryRepository().getMusicDirectory("nope")))
    }

    @Test
    fun playingAFolderQueuesEverySongUnderIt() {
        library.seed {
            artist(ArtistRow(id = "ar", name = "Artist", sortName = "artist"))
            // Played as the folder screens list them: subfolders by title (FolderOrder)
            album(AlbumRow(id = "b", name = "Beta", albumArtistId = "ar", maxYear = 1990))
            album(AlbumRow(id = "a", name = "Alpha", albumArtistId = "ar", maxYear = 2000))
            song(SongRow(id = "b1", albumId = "b", title = "B1", track = 1))
            song(SongRow(id = "a2", albumId = "a", title = "A2", track = 2))
            song(SongRow(id = "a1", albumId = "a", title = "A1", track = 1))
        }
        var artistSongs: List<Child>? = null
        var albumSongs: List<Child>? = null

        DirectoryRepository().getFolderSongs("ar") { artistSongs = it }
        DirectoryRepository().getFolderSongs("b") { albumSongs = it }
        library.idle()

        assertEquals(listOf("a1", "a2", "b1"), artistSongs!!.map { it.id })
        assertEquals(listOf("b1"), albumSongs!!.map { it.id })
    }

    @Test
    fun theFolderViewSendsNoRequest() {
        library.albumArtist("abba", "ABBA", "abba")

        last(DirectoryRepository().musicFolders)
        last(DirectoryRepository().getIndexes(null, null))
        last(DirectoryRepository().getMusicDirectory("abba"))
        last(DirectoryRepository().getMusicDirectory("al-abba-1"))
        DirectoryRepository().getFolderSongs("abba") { }
        library.idle()

        assertEquals(emptyList<String>(), server.methods().filter { it != "getStarred2" })
    }

    @Test
    fun theFolderViewShowsOnlyTheActiveLibrary() {
        library.albumArtist("both", "Both", "both", lib = 1)
        library.albumArtist("both", "Both", "both", lib = 2)
        library.albumArtist("music", "Music only", "music only", lib = 1)
        library.albumArtist("books", "Books only", "books only", lib = 2)
        library.db.syncDao().replaceLibraries(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Books")))
        LocalLibrary.get().reloadLibraries()
        Preferences.setActiveMusicFolderId("2")

        val active = last(DirectoryRepository().getIndexes(null, null))!!
        val folderOne = last(DirectoryRepository().getIndexes("1", null))!!
        val bothFolder = last(DirectoryRepository().getMusicDirectory("both"))!!

        assertEquals(listOf("Books only", "Both"), active.indices!!.flatMap { g -> g.artists!!.map { it.name } })
        assertEquals("a music folder's own index", listOf("Both", "Music only"), folderOne.indices!!.flatMap { g -> g.artists!!.map { it.name } })
        assertEquals(listOf("al-both-2"), bothFolder.children!!.map { it.id })
        assertFalse(bothFolder.children!!.any { it.id == "al-both-1" })
    }
}
