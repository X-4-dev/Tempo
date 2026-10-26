package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.LiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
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
import java.util.Calendar
import java.util.Date

/** The Library pages and Home's Flashback read the local copy only: nothing is asked of the server. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalReadsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private var library: InMemoryLibrary? = null
    private var database: com.cappielloantonio.tempo.testing.FakeDatabase? = null

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        prefs = FakePreferences.installOn(server.app)
        Preferences.setServerId("srv-1")
    }

    private lateinit var prefs: FakePreferences

    @After
    fun tearDown() {
        library?.close()
        database?.close()
        server.close()
        FreshProcess.reset()
    }

    /** Requests sent, but for getStarred2: stars are user fields, which the server still gives. */
    private fun libraryRequests() = server.methods().filter { it != "getStarred2" }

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
        assertEquals(emptyList<String>(), libraryRequests())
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
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun anArtistThatIsNotSyncedIsNotAvailable() {
        library().albums(AlbumRow(id = "a1", name = "A", albumArtistId = "ar1"))

        assertEquals(listOf(null), answers(ArtistRepository().getArtistInfo("unknown")))
        assertTrue("getArtist answers nothing for it", answers(ArtistRepository().getArtist("unknown")).isEmpty())
        assertEquals(emptyList<String>(), libraryRequests())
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
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun flashbackDecadesComeFromTheLocalCopy() {
        library().albums(*(1968..2003).map { AlbumRow(id = "y$it", name = "Y$it", maxYear = it) }.toTypedArray())

        assertEquals(listOf(1960, 1970, 1980, 1990, 2000), answers(AlbumRepository().getDecades()).last())
        assertEquals(0, server.count("getAlbumList2"))
    }

    // Flashback offered every decade between the oldest and newest album, empty ones too (UI refresh §5.1)
    @Test
    fun flashbackOffersOnlyDecadesThatHaveAlbums() {
        library().albums(
            AlbumRow(id = "a", name = "A", maxYear = 1959),
            AlbumRow(id = "b", name = "B", maxYear = 1961),
            AlbumRow(id = "c", name = "C", maxYear = 1995),
            AlbumRow(id = "d", name = "D", maxYear = 1850),
            AlbumRow(id = "e", name = "E", maxYear = 0),
        )

        assertEquals(listOf(1950, 1960, 1990), answers(AlbumRepository().getDecades()).last())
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

    // 1900 is a fallback year some tags carry; the collection's oldest recordings are from the 1920s
    @Test
    fun flashbackOffersNothingBeforeThe1920s() {
        library().albums(
            AlbumRow(id = "fallback", name = "F", maxYear = 1900),
            AlbumRow(id = "tens", name = "T", maxYear = 1919),
            AlbumRow(id = "twenties", name = "W", maxYear = 1920),
            AlbumRow(id = "fifties", name = "L", maxYear = 1955),
        )

        assertEquals(listOf(1920, 1950), answers(AlbumRepository().getDecades()).last())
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
        assertEquals(emptyList<String>(), libraryRequests())
    }

    // ---- Album pages and lookups (Task 4.1) ----

    private fun InMemoryLibrary.albumWithSongs(id: String, vararg songs: SongRow) = seed {
        artist(ArtistRow(id = "ar1", name = "Artist", sortName = "artist"))
        album(AlbumRow(id = id, name = "Local $id", albumArtistId = "ar1", maxYear = 2000, songCount = songs.size))
        songs.forEach { song(it) }
    }

    private fun songsOfA1() = arrayOf(
        SongRow(id = "s3", albumId = "a1", title = "Disc two", disc = 2, track = 1),
        SongRow(id = "s2", albumId = "a1", title = "Second", disc = 1, track = 2),
        SongRow(id = "s1", albumId = "a1", title = "First", disc = 1, track = 1),
    )

    private fun albumAnswers(id: String): MutableList<AlbumWithSongsID3?> {
        val seen = mutableListOf<AlbumWithSongsID3?>()
        AlbumRepository().getAlbumWithSongs(id) { seen += it }
        library!!.idle()
        return seen
    }

    @Test
    fun anAlbumPageShowsTheLocalCopyAtOnce() {
        library().albumWithSongs("a1", *songsOfA1())

        val seen = albumAnswers("a1")

        // Answered before the server has replied
        assertEquals(1, seen.size)
        assertEquals("Local a1", seen[0]!!.name)
        assertEquals(listOf("s1", "s2", "s3"), seen[0]!!.songs!!.map { it.id })
    }

    @Test
    fun theRefreshBringsOnlyUserFields() {
        library().albumWithSongs("a1", *songsOfA1())
        val starredAt = Date(1_700_000_000_000)

        val seen = albumAnswers("a1")
        server.only("getAlbum").reply {
            it.album = AlbumWithSongsID3().apply {
                id = "a1"; name = "Server title"; starred = starredAt; userRating = 4; playCount = 9
                songs = listOf(Child(id = "s2", title = "Renamed", starred = starredAt), Child(id = "extra", title = "Extra"))
            }
        }

        assertEquals(2, seen.size)
        val merged = seen[1]!!
        assertEquals("Local a1", merged.name)
        assertEquals(listOf("s1", "s2", "s3"), merged.songs!!.map { it.id })
        assertEquals("Second", merged.songs!![1].title)
        assertEquals(starredAt, merged.starred)
        assertEquals(4, merged.userRating)
        assertEquals(9L, merged.playCount)
        assertEquals(starredAt, merged.songs!![1].starred)
    }

    @Test
    fun aRefreshThatFailsKeepsTheLocalCopyAlone() {
        library().albumWithSongs("a1", *songsOfA1())

        val failed = albumAnswers("a1")
        server.only("getAlbum").fail()
        val refused = albumAnswers("a1")
        server.last("getAlbum").refuse(70, "Album not found")

        assertEquals(1, failed.size)
        assertEquals(1, refused.size)
        assertEquals("nothing deleted", "Local a1", albumAnswers("a1")[0]!!.name)
    }

    @Test
    fun anAlbumThatIsNotSyncedIsNotAvailable() {
        library().albumWithSongs("a1", *songsOfA1())

        assertEquals(listOf<AlbumWithSongsID3?>(null), albumAnswers("new"))
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun tracksOfAlbumsSkipAlbumsThatAreNotSynced() {
        library().albumWithSongs("a1", *songsOfA1())
        library!!.albumWithSongs("a0", SongRow(id = "z1", albumId = "a0", title = "Z", track = 1))
        val albums = listOf("a1", "aNew", "a0").map { id -> AlbumID3().apply { this.id = id } }

        var answer: List<Child>? = null
        AlbumRepository().getTracksOfAlbums(albums) { answer = it }
        library!!.idle()
        val tracks = answers(AlbumRepository().getAlbumTracks("a1")).last()!!

        assertEquals("album by album in the given order", listOf("s1", "s2", "s3", "z1"), answer!!.map { it.id })
        assertEquals(listOf("s1", "s2", "s3"), tracks.map { it.id })
        assertEquals(0, server.count("getAlbum"))
    }

    // Each read waits for its own stage: while the songs stage runs, an album's songs are only partly
    // written (Phase 4 mutation check: a read gated on the album stage passed every test)
    @Test
    fun albumSongReadsWaitForTheSongStage() {
        library(ready = setOf(Stage.GENRES, Stage.ARTISTS, Stage.ALBUMS)).albumWithSongs("a1", *songsOfA1())

        var answer: List<Child>? = null
        AlbumRepository().getTracksOfAlbums(listOf(AlbumID3().apply { id = "a1" })) { answer = it }
        library!!.idle()

        assertEquals(emptyList<Child>(), answer)
    }

    // ---- Artist songs and Shuffle (Task 4.2) ----

    @Test
    fun anArtistsSongsComeLocallyWithoutCompilationStrangers() {
        library().seed {
            artist(ArtistRow(id = "ar1", name = "Miles", sortName = "miles"))
            artist(ArtistRow(id = "va", name = "Various", sortName = "various"))
            album(AlbumRow(id = "own", name = "Own", albumArtistId = "ar1", maxYear = 1959))
            album(AlbumRow(id = "comp", name = "Comp", albumArtistId = "va", maxYear = 1970), artists = listOf("va", "ar1"))
            song(SongRow(id = "o1", albumId = "own", title = "O1", artistId = "ar1", artist = "Miles", track = 1))
            song(SongRow(id = "o2", albumId = "own", title = "O2", artistId = "ar1", artist = "Miles", track = 2))
            song(SongRow(id = "c1", albumId = "comp", title = "C1", artistId = "other", artist = "Stranger", track = 1))
            song(SongRow(id = "c2", albumId = "comp", title = "C2", artistId = "ar1", artist = "Miles", track = 2))
        }

        val songs = answers(ArtistRepository().getArtistAllSongs("ar1")).last()!!

        // Albums newest first, as the artist page lists them; the stranger's track left out
        assertEquals(listOf("c2", "o1", "o2"), songs.map { it.id })
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun shuffleDrawsFromTheArtistsLocalSongs() {
        library().seed {
            artist(ArtistRow(id = "ar1", name = "Miles", sortName = "miles"))
            artist(ArtistRow(id = "ar2", name = "Other", sortName = "other"))
            (1..3).forEach { a ->
                album(AlbumRow(id = "a$a", name = "A$a", albumArtistId = "ar1", maxYear = 1950 + a, songCount = 30))
                (1..30).forEach { t -> song(SongRow(id = "a$a-$t", albumId = "a$a", title = "T$t", artistId = "ar1", track = t)) }
            }
            album(AlbumRow(id = "x", name = "X", albumArtistId = "ar2", songCount = 30))
            (1..30).forEach { t -> song(SongRow(id = "x-$t", albumId = "x", title = "X$t", artistId = "ar2", track = t)) }
        }
        val artist = ArtistID3().apply { id = "ar1"; name = "Miles" }

        val shuffled = answers(ArtistRepository().getRandomSong(artist, 50)).last()!!

        assertEquals(50, shuffled.size)
        assertEquals(50, shuffled.map { it.id }.toSet().size)
        assertTrue(shuffled.all { it.id.startsWith("a") })
        // 50 x 4 = 200 songs wanted, more than the artist's 90: every album is drawn from
        assertEquals(setOf("a1", "a2", "a3"), shuffled.map { it.albumId }.toSet())
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun shuffleOfAnArtistWithoutAlbumsAnswersEmpty() {
        library().seed { artist(ArtistRow(id = "ar1", name = "Miles", sortName = "miles")) }

        assertEquals(listOf(emptyList<Child>()), answers(ArtistRepository().getRandomSong(ArtistID3().apply { id = "ar1" }, 50)))
        assertEquals(listOf(emptyList<Child>()), answers(ArtistRepository().getRandomSong(ArtistID3().apply { id = "unknown" }, 50)))
        assertEquals(emptyList<String>(), libraryRequests())
    }

    // ---- Genre, genres and decade song lists (Task 4.3) ----

    private val pageOwner = object : androidx.lifecycle.LifecycleOwner {
        val registry = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).apply { currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
    }

    private fun songListPage() = com.cappielloantonio.tempo.viewmodel.SongListPageViewModel(androidx.test.core.app.ApplicationProvider.getApplicationContext())

    /** A genre named [name] with [count] songs `<prefix>1…`, on albums of ten songs. */
    private fun InMemoryLibrary.genreWithSongs(name: String, count: Int, prefix: String = name) = seed {
        genre("g-$name", name)
        (1..(count + 9) / 10).forEach { album(AlbumRow(id = "$prefix-al$it", name = "$prefix $it"), genres = listOf("g-$name")) }
        (1..count).forEach { song(SongRow(id = "$prefix$it", albumId = "$prefix-al${(it + 9) / 10}", title = "$prefix $it", genre = name), genres = listOf("g-$name")) }
    }

    private fun genrePage(name: String) = songListPage().apply {
        genre = com.cappielloantonio.tempo.subsonic.models.Genre().apply { genre = name }
        title = com.cappielloantonio.tempo.util.Constants.MEDIA_BY_GENRE
        clearSongList()
    }

    @Test
    fun aGenrePageDrawsItsSongsLocally() {
        library().genreWithSongs("Jazz", 600)
        library!!.genreWithSongs("Rock", 50)
        val page = genrePage("Jazz")

        val seen = answers(page.songList).filterNotNull()

        assertEquals("the first page in one read", 1, seen.size)
        assertEquals(500, seen[0].size)
        assertEquals(500, seen[0].map { it.id }.toSet().size)
        assertTrue(seen[0].all { it.id.startsWith("Jazz") })
        assertTrue(page.hasMorePages())
        assertEquals(0, server.count("getRandomSongs"))
    }

    @Test
    fun aGenrePageMorePagesAddOnlyNewSongs() {
        library().genreWithSongs("Jazz", 600)
        val page = genrePage("Jazz")
        val list = page.songList
        answers(list)
        val before = list.value!!.map { it.id }

        page.getSongsByPage(pageOwner)
        library!!.idle()

        val after = list.value!!.map { it.id }
        assertTrue(after.size > before.size)
        assertEquals(before, after.take(before.size))
        assertEquals(after.size, after.toSet().size)
        assertTrue(after.all { it.startsWith("Jazz") })
        assertEquals(0, server.count("getRandomSongs"))
    }

    @Test
    fun severalGenresGiveEachGenresSongsOnce() {
        library().seed {
            genre("g-rock", "Rock"); genre("g-jazz", "Jazz")
            album(AlbumRow(id = "al", name = "Al"))
            song(SongRow(id = "r1", albumId = "al", title = "R1"), genres = listOf("g-rock"))
            song(SongRow(id = "r2", albumId = "al", title = "R2"), genres = listOf("g-rock"))
            song(SongRow(id = "j1", albumId = "al", title = "J1"), genres = listOf("g-jazz"))
            song(SongRow(id = "both", albumId = "al", title = "Both"), genres = listOf("g-rock", "g-jazz"))
        }

        val songs = answers(SongRepository().getSongsByGenres(arrayListOf("Jazz", "Rock"))).last()!!.map { it.id }

        assertEquals(4, songs.size)
        assertEquals(setOf("j1", "both"), songs.take(2).toSet())
        assertEquals(setOf("r1", "r2"), songs.drop(2).toSet())
        assertEquals(0, server.count("getSongsByGenre"))
    }

    @Test
    fun aGenreSampleThatCannotBeReadReportsAFailure() {
        library().genreWithSongs("Jazz", 30)
        library!!.db.openHelper.writableDatabase.execSQL("DROP TABLE song_genre")
        var failed = false

        val sample = answers(SongRepository().getRandomSampleWithGenre(25, null, null, "Jazz") { failed = true })

        assertTrue(failed)
        assertTrue(sample.isEmpty())
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun aGenreSampleWithYearsKeepsThoseYears() {
        library().seed {
            genre("g-jazz", "Jazz")
            album(AlbumRow(id = "al", name = "Al"))
            (1990..2009).forEach { y -> song(SongRow(id = "s$y", albumId = "al", title = "S$y", year = y), genres = listOf("g-jazz")) }
        }

        val songs = answers(SongRepository().getRandomSampleWithGenre(100, 2000, 2004, "Jazz")).last()!!

        assertEquals((2000..2004).map { "s$it" }.toSet(), songs.map { it.id }.toSet())
    }

    @Test
    fun noGenresAndUnknownGenresGiveNoSongs() {
        library().genreWithSongs("Jazz", 5)

        assertEquals(emptyList<Child>(), answers(SongRepository().getSongsByGenres(arrayListOf())).last())
        assertEquals(emptyList<Child>(), answers(SongRepository().getSongsByGenres(arrayListOf("Polka"))).last())
        assertEquals(emptyList<Child>(), answers(SongRepository().getRandomSampleWithGenre(10, null, null, "Polka")).last())
    }

    private fun decadePage(year: Int) = songListPage().apply {
        this.year = year
        title = com.cappielloantonio.tempo.util.Constants.MEDIA_BY_YEAR
        clearSongList()
    }

    @Test
    fun aDecadePageTakesOneSongFromEachOfItsAlbums() {
        library().seed {
            (1995..2014).forEach { y ->
                album(AlbumRow(id = "y$y", name = "Y$y", maxYear = y))
                (1..3).forEach { t -> song(SongRow(id = "y$y-$t", albumId = "y$y", title = "T$t", track = t)) }
            }
        }

        val songs = answers(decadePage(2000).songList).filterNotNull().last()

        assertEquals((2000..2009).map { "y$it" }.toSet(), songs.map { it.albumId }.toSet())
        assertEquals(10, songs.size)
        assertEquals(0, server.count("getAlbumList2"))
        assertEquals(0, server.count("getAlbum"))
    }

    @Test
    fun aDecadePageNeverRepeatsAnAlbum() {
        library().seed {
            (1..60).forEach { n ->
                album(AlbumRow(id = "d$n", name = "D$n", maxYear = 2000 + n % 10))
                (1..2).forEach { t -> song(SongRow(id = "d$n-$t", albumId = "d$n", title = "T$t", track = t)) }
            }
        }
        val page = decadePage(2000)
        val list = page.songList
        answers(list)

        repeat(5) {
            if (page.hasMorePages()) page.getSongsByPage(pageOwner)
            library!!.idle()
        }

        val albums = list.value!!.map { it.albumId }
        assertEquals(60, albums.size)
        assertEquals(60, albums.toSet().size)
        assertFalse(page.hasMorePages())
    }

    // ---- Search (Task 4.4) ----

    private fun InMemoryLibrary.searchable() = seed {
        artist(ArtistRow(id = "ar1", name = "Miles Davis", sortName = "miles davis"))
        artist(ArtistRow(id = "ar2", name = "Davide Café", sortName = "davide cafe"))
        artist(ArtistRow(id = "ar3", name = "Queen", sortName = "queen"))
        album(AlbumRow(id = "al1", name = "Kind of Blue", sortName = "kind of blue", albumArtistId = "ar1"))
        album(AlbumRow(id = "al2", name = "Davis Sessions", sortName = "davis sessions", albumArtistId = "ar1"))
        song(SongRow(id = "s1", albumId = "al1", title = "So What", sortTitle = "so what", artistId = "ar1"))
        song(SongRow(id = "s2", albumId = "al2", title = "Davis Blues", sortTitle = "davis blues", artistId = "ar1"))
        song(SongRow(id = "s3", albumId = "al2", title = "Avid", sortTitle = "avid", artistId = "ar1"))
    }

    private fun searching(): SearchingRepository {
        if (database == null) database = com.cappielloantonio.tempo.testing.FakeDatabase()
        return SearchingRepository()
    }

    private fun searchFor(query: String): MutableList<com.cappielloantonio.tempo.subsonic.models.SearchResult3> {
        val seen = mutableListOf<com.cappielloantonio.tempo.subsonic.models.SearchResult3>()
        searching().search3(query, { seen += it }, { throw AssertionError("failed") })
        library!!.idle()
        return seen
    }

    @Test
    fun searchFindsLocalArtistsAlbumsAndSongsByWordStart() {
        library().searchable()

        val result = searchFor("dav").single()

        assertEquals(listOf("ar2", "ar1"), result.artists!!.map { it.id })
        assertEquals(listOf("al2"), result.albums!!.map { it.id })
        // "Avid" doesn't start a word with "dav"
        assertEquals(listOf("s2"), result.songs!!.map { it.id })
    }

    @Test
    fun searchAnswersAtMostTwentyOfEach() {
        library().seed {
            (1..30).forEach { n ->
                artist(ArtistRow(id = "ar$n", name = "Blue $n", sortName = "blue %02d".format(n)))
                album(AlbumRow(id = "al$n", name = "Blue $n", sortName = "blue %02d".format(n), albumArtistId = "ar$n"))
                song(SongRow(id = "s$n", albumId = "al$n", title = "Blue $n", sortTitle = "blue %02d".format(n)))
            }
        }

        val result = searchFor("blue").single()

        assertEquals(20, result.artists!!.size)
        assertEquals(20, result.albums!!.size)
        assertEquals(20, result.songs!!.size)
        assertEquals("in name order", (1..20).map { "s$it" }, result.songs!!.map { it.id })
    }

    @Test
    fun searchIgnoresAccents() {
        library().searchable()

        assertEquals(listOf("ar2"), searchFor("cafe").single().artists!!.map { it.id })
        assertEquals(listOf("ar2"), searchFor("CAFÉ").single().artists!!.map { it.id })
    }

    @Test
    fun punctuationOnlySearchFindsNothingWithoutAsking() {
        library().searchable()

        val result = searchFor("\"*?!").single()

        assertTrue(result.artists.isNullOrEmpty() && result.albums.isNullOrEmpty() && result.songs.isNullOrEmpty())
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun aCancelledSearchNeverAnswers() {
        val library = library()
        library.searchable()
        library.holdReads()
        val seen = mutableListOf<Any>()

        searching().search3("dav", { seen += it }, { seen += "failed" }).cancel()
        searching().getSuggestions("dav") { seen.add(it) }.cancel()
        while (library.heldReads > 0) library.runHeldRead()

        assertTrue(seen.isEmpty())
    }

    @Test
    fun suggestionsComeLocallyFiveOfEach() {
        library().seed {
            (1..8).forEach { n ->
                artist(ArtistRow(id = "ar$n", name = "Artist Blue $n", sortName = "artist blue $n"))
                album(AlbumRow(id = "al$n", name = "Album Blue $n", sortName = "album blue $n", albumArtistId = "ar$n"))
                song(SongRow(id = "s$n", albumId = "al$n", title = "Song Blue $n", sortTitle = "song blue $n"))
            }
            // The same name as an album: suggested once
            song(SongRow(id = "dup", albumId = "al1", title = "Album Blue 1", sortTitle = "album blue 1"))
        }
        var suggestions: List<String>? = null

        searching().getSuggestions("blue") { suggestions = it }
        library!!.idle()

        assertEquals((1..5).map { "Artist Blue $it" } + (1..5).map { "Album Blue $it" } + (1..4).map { "Song Blue $it" }, suggestions)
        assertEquals(emptyList<String>(), libraryRequests())
    }

    @Test
    fun aSearchThatCannotBeReadFails() {
        library().searchable()
        library!!.db.openHelper.writableDatabase.execSQL("DROP TABLE artist_fts")
        var failed = false

        searching().search3("dav", { throw AssertionError("answered") }, { failed = true })
        library!!.idle()

        assertTrue(failed)
    }

    @Test
    fun searchSendsNoRequest() {
        library().searchable()

        searchFor("davis")
        searching().getSuggestions("davis") { }
        library!!.idle()

        assertEquals(0, server.count("search3"))
        assertEquals(emptyList<String>(), libraryRequests())
    }

    // ---- Home's Discover, Recently added and New releases (Task 4.5) ----

    @Test
    fun discoverIsRandomLocalSongs() {
        library().seed {
            album(AlbumRow(id = "al", name = "Al"))
            (1..30).forEach { song(SongRow(id = "s$it", albumId = "al", title = "S$it")) }
        }

        val songs = answers(SongRepository().getRandomSample(10, null, null)).last()!!

        assertEquals(10, songs.size)
        assertEquals(10, songs.map { it.id }.toSet().size)
        assertTrue(songs.all { it.id.startsWith("s") })
        assertEquals(0, server.count("getRandomSongs"))
    }

    @Test
    fun recentlyAddedIsTheNewestLocalAlbums() {
        library().albums(*(1..30).map { AlbumRow(id = "a$it", name = "A$it", createdAt = it * 1000L) }.toTypedArray())

        val albums = answers(AlbumRepository().getAlbums("newest", 20, null, null)).last()!!

        assertEquals((30 downTo 11).map { "a$it" }, albums.map { it.id })
        assertEquals(0, server.count("getAlbumList2"))
    }

    @Test
    fun newReleasesAreThisYearsLocalAlbumsNewestFirst() {
        val thisYear = Calendar.getInstance().get(Calendar.YEAR)
        library().albums(
            AlbumRow(id = "older", name = "Older", maxYear = thisYear, createdAt = 1_000),
            AlbumRow(id = "newer", name = "Newer", maxYear = thisYear, createdAt = 2_000),
            AlbumRow(id = "lastYear", name = "Last year", maxYear = thisYear - 1, createdAt = 3_000),
            AlbumRow(id = "undated", name = "Undated", maxYear = 0, createdAt = 4_000),
        )

        val albums = answers(AlbumRepository().getAlbums("byYear", 500, thisYear, thisYear)).last()!!

        assertEquals(listOf("newer", "older"), albums.map { it.id })
        assertEquals(0, server.count("getAlbumList2"))
    }

    @Test
    fun seeAllRecentlyAddedListsFiveHundred() {
        library().albums(*(1..600).map { AlbumRow(id = "a$it", name = "A$it", createdAt = it.toLong()) }.toTypedArray())

        val albums = answers(AlbumRepository().getAlbums("newest", 500, null, null)).last()!!

        assertEquals(500, albums.size)
        assertEquals("a600", albums.first().id)
    }

    @Test
    fun homesRankedSectionsStillAskTheServer() {
        library()

        AlbumRepository().getAlbums("frequent", 20, null, null)
        AlbumRepository().getAlbums("recent", 20, null, null)
        // Before any listening check: the local copy is asked first, then the server
        library!!.idle()

        assertEquals(listOf("frequent", "recent"), server.calls("getAlbumList2").map { it.arg<String>(0) })
    }

    // Starred albums kept for offline use: the starred list from the server, their tracks from the local copy
    @Test
    fun eachStarredAlbumIsAGroupOfItsLocalTracksInTheStarredOrder() {
        library().albumWithSongs("a1", *songsOfA1())
        library!!.albumWithSongs("a0", SongRow(id = "z1", albumId = "a0", title = "Z", track = 1))

        val groups = StarredSyncRepository().getGroups(com.cappielloantonio.tempo.util.StarredSync.Kind.ALBUMS)
        server.only("getStarred2").reply {
            it.starred2 = com.cappielloantonio.tempo.subsonic.models.Starred2().apply {
                albums = listOf(AlbumID3().apply { id = "a1"; name = "A" }, AlbumID3().apply { id = "a0"; name = "B" })
            }
        }
        library!!.idle()

        assertEquals(listOf("A: s1,s2,s3", "B: z1"), groups.value!!.map { g -> "${g.name}: " + g.songs.joinToString(",") { it.id } })
        assertEquals(0, server.count("getAlbum"))
    }

    @Test
    fun goToAlbumReadsTheLocalCopy() {
        library().albumWithSongs("a1", *songsOfA1())

        assertEquals("Local a1", answers(AlbumRepository().getAlbum("a1")).last()!!.name)
        assertTrue("not stored: no answer", answers(AlbumRepository().getAlbum("nope")).isEmpty())
        assertEquals(emptyList<String>(), libraryRequests())
    }

    // The player's year and genres line reads this album: every genre, as the album page has them
    @Test
    fun goToAlbumCarriesTheAlbumsGenres() {
        library().seed {
            genre("g1", "Tango"); genre("g2", "Jazz"); genre("g3", "Latin")
            album(AlbumRow(id = "a1", name = "A", genre = "Jazz"), genres = listOf("g1", "g2", "g3"))
        }

        assertEquals(listOf("Jazz", "Latin", "Tango"), answers(AlbumRepository().getAlbum("a1")).last()!!.genres!!.map { it.name })
    }

    // ---- Instant mixes and the artist page: the synced artist data only (offline artist data, Task 5)

    private val metadataMethods = listOf("getSimilarSongs2", "getSimilarSongs", "getArtistInfo2", "getTopSongs")

    private fun assertNoMetadataRequests() = metadataMethods.forEach { assertEquals(it, 0, server.count(it)) }

    /** ar1 (s1, s2) and its similar artist ar2 (t1, t2), all rock; ar1's bio and top songs s2, s1, ar2's t1. */
    private fun InMemoryLibrary.mixLibrary() = apply {
        seed {
            genre("g1", "Rock")
            artist(ArtistRow(id = "ar1", name = "One", sortName = "one"))
            artist(ArtistRow(id = "ar2", name = "Two", sortName = "two"))
            album(AlbumRow(id = "al1", name = "First", albumArtistId = "ar1", maxYear = 2000), genres = listOf("g1"))
            album(AlbumRow(id = "al2", name = "Second", albumArtistId = "ar2", maxYear = 2001), genres = listOf("g1"))
            song(SongRow(id = "s1", albumId = "al1", artistId = "ar1", albumArtistId = "ar1", title = "S1", year = 2000), listOf("g1"))
            song(SongRow(id = "s2", albumId = "al1", artistId = "ar1", albumArtistId = "ar1", title = "S2", year = 2000), listOf("g1"))
            song(SongRow(id = "t1", albumId = "al2", artistId = "ar2", albumArtistId = "ar2", title = "T1", year = 2001), listOf("g1"))
            song(SongRow(id = "t2", albumId = "al2", artistId = "ar2", albumArtistId = "ar2", title = "T2", year = 2001), listOf("g1"))
        }
        db.syncDao().replaceArtistData(
            listOf(
                com.cappielloantonio.tempo.navidrome.ArtistDataItem("ar1", "Bio of one", listOf("ar2"), listOf("s2", "s1"), 1, 1),
                com.cappielloantonio.tempo.navidrome.ArtistDataItem("ar2", null, emptyList(), listOf("t1"), 1, 1),
            ), 1
        )
    }

    @Test
    fun theArtistMixReadsLocally() {
        library().mixLibrary()
        val events = mutableListOf<String>()

        ArtistRepository().getArtistMix(ArtistID3().apply { id = "ar1"; name = "One" }, object : ArtistRepository.ArtistMixCallbacks {
            override fun onFirst(first: Child) {
                events += "first ${first.id}"
            }

            override fun onBackfill(first: Child, rest: List<Child>) {
                events += "rest ${rest.map { it.id }.sorted()}"
            }

            override fun onEmpty() {
                events += "empty"
            }
        })
        library!!.idle()

        assertEquals(listOf("first s2", "rest [s1, t1, t2]"), events)
        assertNoMetadataRequests()
    }

    @Test
    fun theArtistMixLeavesOutSongsBelowTheMinimumRating() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        library().mixLibrary().seed { facts("s2") { rating = 1 } }
        val events = mutableListOf<String>()

        ArtistRepository().getArtistMix(ArtistID3().apply { id = "ar1" }, object : ArtistRepository.ArtistMixCallbacks {
            override fun onFirst(first: Child) {
                events += "first ${first.id}"
            }

            override fun onBackfill(first: Child, rest: List<Child>) {
                events += "rest ${rest.map { it.id }.sorted()}"
            }

            override fun onEmpty() {
                events += "empty"
            }
        })
        library!!.idle()

        // s2, the first top song, is rated 1: it neither plays first nor at all
        assertEquals(listOf("first s1", "rest [t1, t2]"), events)
    }

    @Test
    fun theSongInstantMixReadsLocally() {
        library().mixLibrary()

        val mix = answers(SongRepository().getInstantMix("s1", 20)).last()!!

        // Its callers (Continuous Play, the player's mix button) add it after the song playing: the
        // seed in it played twice (emulator check 2026-10-23)
        assertEquals(setOf("s2", "t1", "t2"), mix.map { it.id }.toSet())
        assertNoMetadataRequests()
    }

    @Test
    fun theAlbumInstantMixReadsLocally() {
        library().mixLibrary()
        val mixes = mutableListOf<List<*>>()

        AlbumRepository().getInstantMix(AlbumID3().apply { id = "al1"; artistId = "ar1" }, 20, object : com.cappielloantonio.tempo.interfaces.MediaCallback {
            override fun onLoadMedia(media: List<*>) {
                mixes += media
            }
        })
        library!!.idle()

        assertEquals(setOf("s1", "s2", "t1", "t2"), mixes.single().map { (it as Child).id }.toSet())
        assertNoMetadataRequests()
    }

    @Test
    fun similarToATrackReadsLocally() {
        library().mixLibrary()
        val answers = mutableListOf<List<Child>>()

        SongRepository().getSimilarToTrack(Child(id = "s1", artistId = "ar1"), 20) { answers += it }
        library!!.idle()

        assertEquals(setOf("s2", "t1", "t2"), answers.single().map { it.id }.toSet())
        assertNoMetadataRequests()
    }

    @Test
    fun theArtistPagesInfoAndTopSongsReadLocally() {
        library().mixLibrary()

        val info = answers(ArtistRepository().getArtistFullInfo("ar1")).last()!!
        val top = answers(ArtistRepository().getTopSongs("ar1", 10)).last()!!

        assertEquals("Bio of one", info.biography)
        assertEquals(listOf("ar2"), info.similarArtists!!.map { it.id })
        assertEquals(listOf("s2", "s1"), top.map { it.id })
        assertNoMetadataRequests()
    }

    @Test
    fun beforeTheArtistDataIsSyncedTheArtistPageHasNoInfoAndAsksNothing() {
        library(ready = setOf(Stage.GENRES, Stage.ARTISTS, Stage.ALBUMS, Stage.SONGS)).mixLibrary()

        assertEquals(listOf(null), answers(ArtistRepository().getArtistFullInfo("ar1")))
        assertNoMetadataRequests()
    }

    @Test
    fun theRefreshGoesThroughTheBackgroundLane() {
        library().albumWithSongs("a1", *songsOfA1())

        albumAnswers("a1")

        assertTrue(server.only("getAlbum").isSentInBackground)
    }

    @Test
    fun anArtistsUserFieldsAreRefreshed() {
        library().albumWithSongs("a1", *songsOfA1())
        val starredAt = Date(1_700_000_000_000)
        val local = answers(ArtistRepository().getArtist("ar1")).last()!!

        val seen = mutableListOf<ArtistID3>()
        ArtistRepository().refreshArtistFields(local) { seen += it }
        server.only("getArtist").reply { it.artist = ArtistWithAlbumsID3().apply { id = "ar1"; name = "Server"; starred = starredAt } }

        assertTrue(server.only("getArtist").isSentInBackground)
        assertEquals(1, seen.size)
        assertEquals("Artist", seen[0].name)
        assertEquals(starredAt, seen[0].starred)
    }
}
