package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.LiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.util.Calendar

/** The Library pages and Home's Flashback read the local copy only: nothing is asked of the server. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalReadsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private var library: InMemoryLibrary? = null

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Preferences.setServerId("srv-1")
    }

    @After
    fun tearDown() {
        library?.close()
        server.close()
    }

    private fun library(ready: Set<Stage> = Stage.values().toSet()) = InMemoryLibrary(ready).also { library = it }

    /** Every value the LiveData gets, once the main looper has run. */
    private fun <T> answers(live: LiveData<T>): List<T?> {
        val seen = mutableListOf<T?>()
        live.observeForever { seen += it }
        library!!.idle()
        return seen
    }

    private fun InMemoryLibrary.albums(vararg rows: AlbumRow) = seed {
        rows.forEach { row ->
            row.albumArtistId?.let { artist(ArtistRow(id = it, name = "R$it", sortName = "r$it")) }
            album(row)
        }
    }

    @Test
    fun genresComeFromTheLocalCopy() {
        library().seed { genre("g1", "Rock"); genre("g2", "Jazz"); genre("g3", "ambient") }

        val genres = answers(GenreRepository().getGenres(false, -1)).last()!!

        assertEquals(listOf("ambient", "Jazz", "Rock"), genres.map { it.genre })
        assertEquals(0, server.count("getGenres"))
    }

    @Test
    fun beforeTheFirstSyncThereAreNoGenresAndNoRequest() {
        library(ready = emptySet()).seed { genre("g1", "Rock") }

        assertEquals(listOf(emptyList<Any>()), answers(GenreRepository().getGenres(false, -1)))
        assertTrue(server.methods().isEmpty())
    }

    @Test
    fun aGenreSampleIsRandomLocalGenres() {
        library().seed { (1..10).forEach { genre("g$it", "Genre $it") } }

        val sample = answers(GenreRepository().getGenres(true, 3)).last()!!

        assertEquals(3, sample.size)
        assertEquals(3, sample.map { it.genre }.toSet().size)
        assertTrue(sample.all { it.genre!!.startsWith("Genre ") })
    }

    @Test
    fun theArtistPagesAlbumsComeFromTheLocalCopy() {
        library().albums(
            AlbumRow(id = "old", name = "Old", albumArtistId = "ar1", maxYear = 1999),
            AlbumRow(id = "new", name = "New", albumArtistId = "ar1", maxYear = 2020),
            AlbumRow(id = "theirs", name = "Theirs", albumArtistId = "ar2", maxYear = 2010),
        )

        val albums = answers(AlbumRepository().getArtistAlbums("ar1")).last()!!

        assertEquals(listOf("new", "old"), albums.map { it.id })
        assertEquals(0, server.count("getArtist"))
    }

    @Test
    fun anArtistIsLookedUpLocally() {
        library().albums(AlbumRow(id = "a1", name = "A", albumArtistId = "ar1", maxYear = 2000))

        val artist = answers(ArtistRepository().getArtist("ar1")).last()!!

        assertEquals("Rar1", artist.name)
        assertTrue(server.methods().isEmpty())
    }

    @Test
    fun anArtistThatIsNotSyncedIsNotAvailable() {
        library().albums(AlbumRow(id = "a1", name = "A", albumArtistId = "ar1"))

        assertEquals(listOf(null), answers(ArtistRepository().getArtistInfo("unknown")))
        assertTrue("getArtist answers nothing for it", answers(ArtistRepository().getArtist("unknown")).isEmpty())
        assertTrue(server.methods().isEmpty())
    }

    @Test
    fun librarySamplesAreRandomLocalAlbums() {
        library().albums(*(1..30).map { AlbumRow(id = "a$it", name = "A$it", albumArtistId = "ar${it % 5}") }.toTypedArray())

        val albums = answers(AlbumRepository().getAlbums("random", 20, null, null)).last()!!
        val artists = answers(ArtistRepository().getRandomArtists(3)).last()!!

        assertEquals(20, albums.size)
        assertEquals(20, albums.map { it.id }.toSet().size)
        assertEquals(3, artists.size)
        assertTrue(artists.all { it.id!!.startsWith("ar") })
        assertEquals(0, server.count("getAlbumList2"))
        assertEquals(0, server.count("getArtist"))
    }

    @Test
    fun theArtistsOfAlbumsTheCallerHasAreLookedUpLocally() {
        library().albums(AlbumRow(id = "a1", name = "A", albumArtistId = "ar1"), AlbumRow(id = "a2", name = "B", albumArtistId = "ar2"))
        val albums = listOf("ar1", "ar2", "ar1", "gone").map { id -> com.cappielloantonio.tempo.subsonic.models.AlbumID3().apply { artistId = id } }

        val artists = answers(ArtistRepository().getArtistsOfAlbums(albums, 10)).last()!!

        assertEquals(listOf("ar1", "ar2"), artists.map { it.id })
        assertTrue(server.methods().isEmpty())
    }

    @Test
    fun flashbackDecadesComeFromTheLocalCopy() {
        library().albums(*(1968..2003).map { AlbumRow(id = "y$it", name = "Y$it", maxYear = it) }.toTypedArray())

        assertEquals(listOf(1960, 1970, 1980, 1990, 2000), answers(AlbumRepository().getDecades()).last())
        assertEquals(0, server.count("getAlbumList2"))
    }

    @Test
    fun implausibleYearsAddNoDecades() {
        val nextYear = Calendar.getInstance().get(Calendar.YEAR) + 1
        library().albums(
            *(1968..2003).map { AlbumRow(id = "y$it", name = "Y$it", maxYear = it) }.toTypedArray(),
            AlbumRow(id = "five", name = "V", maxYear = 5),
            AlbumRow(id = "future", name = "F", maxYear = nextYear + 70),
        )

        assertEquals(listOf(1960, 1970, 1980, 1990, 2000), answers(AlbumRepository().getDecades()).last())
    }

    // Each read waits for its own stage: genres synced is not albums synced
    @Test
    fun albumReadsWaitForTheAlbumStage() {
        library(ready = setOf(Stage.GENRES, Stage.ARTISTS)).albums(*(1968..2003).map { AlbumRow(id = "y$it", name = "Y$it", maxYear = it, albumArtistId = "ar1") }.toTypedArray())

        assertTrue(answers(AlbumRepository().getDecades()).isEmpty())
        assertEquals(listOf(emptyList<Any>()), answers(AlbumRepository().getAlbums("random", 5, null, null)))
        assertEquals(listOf(null), answers(ArtistRepository().getArtistInfo("ar1")))
    }

    @Test
    fun withoutAlbumsThereAreNoDecades() {
        library()

        assertTrue(answers(AlbumRepository().getDecades()).isEmpty())
    }

    @Test
    fun localListsShowOnlyTheActiveLibrary() {
        val library = library()
        library.albums(*(1..20).map { AlbumRow(id = "a$it", name = "A$it", albumArtistId = "ar1", maxYear = 1990 + it, libraryId = if (it % 2 == 0) 2 else 1) }.toTypedArray())
        library.db.syncDao().replaceLibraries(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Audiobooks")))
        com.cappielloantonio.tempo.library.LocalLibrary.get().reloadLibraries()
        Preferences.setActiveMusicFolderId("2")

        val random = answers(AlbumRepository().getAlbums("random", 50, null, null)).last()!!
        val artistAlbums = answers(AlbumRepository().getArtistAlbums("ar1")).last()!!

        assertEquals((1..20).filter { it % 2 == 0 }.map { "a$it" }.toSet(), random.map { it.id }.toSet())
        assertEquals(10, artistAlbums.size)
        assertTrue(artistAlbums.all { it.id!!.removePrefix("a").toInt() % 2 == 0 })
    }

    @Test
    fun aFailedLocalReadFailsWithoutAskingTheServer() {
        val library = library()
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE album_genre")
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE song_genre")
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE genre")

        // As a failed request answered: nothing
        assertTrue(answers(GenreRepository().getGenres(false, -1)).isEmpty())
        assertTrue(server.methods().isEmpty())
    }
}
