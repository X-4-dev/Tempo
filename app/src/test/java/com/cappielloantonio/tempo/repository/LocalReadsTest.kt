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

    /** Sound genres switched on: Jazz › Bebop, Electronic › Techno, Blues; Polka in the tree with no song. */
    private fun soundLibrary() = library().also { lib ->
        lib.seed {
            album(AlbumRow(id = "a1", name = "A1"))
            song(SongRow(id = "s1", albumId = "a1", title = "One"))
            song(SongRow(id = "s2", albumId = "a1", title = "Two"))
            song(SongRow(id = "s3", albumId = "a1", title = "Three"))
            genre("g-rock", "Rock") // a file genre left from before the switch
            genreTree(Triple("Jazz", null, false), Triple("Bebop", "Jazz", false), Triple("Electronic", null, false), Triple("Techno", "Electronic", true),
                Triple("Blues", null, false), Triple("Polka", null, false))
            soundGenres("s1", "Bebop", "Jazz")
            soundGenres("s2", "Techno", "Electronic")
            soundGenres("s3", "Techno", "Electronic")
            soundSource()
        }
        lib.db.syncDao().recountGenres()
    }

    @Test
    fun withSoundGenresTheLibrarySampleIsTheFamiliesMostSongsFirst() {
        soundLibrary()

        val sample = answers(GenreRepository().getGenres(true, 15)).last()!!

        // Families only (no Bebop, no Techno), none without songs (Polka, Blues), no shuffle
        assertEquals(listOf("Electronic", "Jazz"), sample.map { it.genre })
    }

    @Test
    fun withSoundGenresTheTreeIsRead() {
        soundLibrary()

        val tree = answers(GenreRepository().getGenreTree()).last()!!

        assertEquals(setOf("Jazz", "Bebop", "Electronic", "Techno", "Blues", "Polka"), tree.map { it.name }.toSet())
    }

    @Test
    fun beforeTheSwitchThereIsNoTree() {
        library().seed { genre("g1", "Rock"); genreTree(Triple("Jazz", null, false)) }

        assertEquals(emptyList<Any>(), answers(GenreRepository().getGenreTree()).last())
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

        assertEquals(listOf(emptyList<Int>()), answers(AlbumRepository().getDecades()))
        assertEquals(listOf(emptyList<Any>()), answers(AlbumRepository().getAlbums("random", 5, null, null)))
        assertEquals(listOf(null), answers(ArtistRepository().getArtistInfo("ar1")))
    }

    @Test
    fun withoutAlbumsThereAreNoDecades() {
        library()

        assertEquals(listOf(emptyList<Int>()), answers(AlbumRepository().getDecades()))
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

    // Code health DATA-6: the decade page's albums came without their stars, unlike the same sample
    // read for Library and Home
    @Test
    fun aDecadesAlbumsCarryTheirStarsAsTheRandomSampleDoes() {
        val library = library()
        library.albums(AlbumRow(id = "y1", name = "Starred one", albumArtistId = "ar1", maxYear = 1994),
            AlbumRow(id = "y2", name = "Other", albumArtistId = "ar1", maxYear = 1995))
        com.cappielloantonio.tempo.library.read.LocalStarred.remember(
            com.cappielloantonio.tempo.subsonic.models.Starred2().apply {
                albums = listOf(com.cappielloantonio.tempo.subsonic.models.AlbumID3().apply { id = "y1"; starred = java.util.Date(2_000) })
            })

        var decade: List<com.cappielloantonio.tempo.subsonic.models.AlbumID3>? = null
        AlbumRepository().getRandomAlbumsOfYears(1990, 1999, 10, emptySet(), { decade = it }, {})
        library.idle()
        val random = answers(AlbumRepository().getAlbums("random", 10, null, null)).last()!!

        assertEquals(java.util.Date(2_000), random.single { it.id == "y1" }.starred)
        assertEquals(java.util.Date(2_000), decade!!.single { it.id == "y1" }.starred)
        assertEquals(null, decade!!.single { it.id == "y2" }.starred)
    }

    @Test
    fun aFailedLocalReadFailsWithoutAskingTheServer() {
        val library = library()
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE album_genre")
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE song_genre")
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE genre")

        // As a failed request answers: null (DATA-1b)
        assertEquals(listOf(null), answers(GenreRepository().getGenres(false, -1)))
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

    // The album page's Play, Shuffle and taps go through the minimum rating (owner, 2026-11-12),
    // which judges a song by the rating it carries: the local copy's, with no server needed
    @Test
    fun anAlbumsSongsCarryTheUsersRatings() {
        val library = library()
        library.albumWithSongs("a1", *songsOfA1())
        library.seed { facts("s2") { rating = 2 } }

        val songs = albumAnswers("a1")[0]!!.songs!!

        assertEquals(mapOf("s1" to null, "s2" to 2, "s3" to null), songs.associate { it.id to it.userRating })
    }

    // An album list's and an artist's shuffle, and the album sheet, read their songs here
    @Test
    fun theTracksOfAlbumsCarryTheUsersRatings() {
        val library = library()
        library.albumWithSongs("a1", *songsOfA1())
        library.seed { facts("s3") { rating = 5 } }
        var read: List<List<Child>>? = null

        AlbumRepository.getTracksByAlbum(listOf("a1")) { read = it }
        library.idle()

        assertEquals(mapOf("s1" to null, "s2" to null, "s3" to 5), read!!.single().associate { it.id to it.userRating })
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

    @Test
    fun starredAlbumSyncReadsTheLibraryOnce() {
        // DATA-9: one read for every starred album, each group still in the starred order
        library().albumWithSongs("a1", *songsOfA1())
        library!!.albumWithSongs("a0", SongRow(id = "z1", albumId = "a0", title = "Z", track = 1))
        library!!.holdReads()

        val groups = StarredSyncRepository().getGroups(com.cappielloantonio.tempo.util.StarredSync.Kind.ALBUMS)
        server.calls("getStarred2")[0].reply {
            it.starred2 = com.cappielloantonio.tempo.subsonic.models.Starred2().apply {
                albums = listOf("a0", "aNew", "a1").map { id -> AlbumID3().apply { this.id = id; name = "N$id" } }
            }
        }

        assertEquals(1, library!!.heldReads)
        library!!.runHeldRead()
        assertEquals(
            listOf("Na0: z1", "NaNew: ", "Na1: s1,s2,s3"),
            groups.value!!.map { group -> "${group.name}: " + group.songs.joinToString(",") { it.id } },
        )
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
        pageDrawn()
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

        page.getSongsByPage()
        library!!.idle()

        val after = list.value!!.map { it.id }
        assertTrue(after.size > before.size)
        assertEquals(before, after.take(before.size))
        assertEquals(after.size, after.toSet().size)
        assertTrue(after.all { it.startsWith("Jazz") })
        assertEquals(0, server.count("getRandomSongs"))
    }

    @Test
    fun aGenreSampleLeavesOutTheSongsAlreadyShown() {
        library().genreWithSongs("Jazz", 30)
        val every = answers(SongRepository().getRandomSampleWithGenre(30, null, null, "Jazz")).last()!!.map { it.id }
        val shown = every.drop(5).toSet()

        val rest = answers(SongRepository().getRandomSampleWithGenre(30, null, null, "Jazz", shown) { }).last()!!

        assertEquals(every.take(5).toSet(), rest.map { it.id }.toSet())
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
    fun anUnknownGenreGivesNoSongs() {
        library().genreWithSongs("Jazz", 5)

        assertEquals(emptyList<Child>(), answers(SongRepository().getRandomSampleWithGenre(10, null, null, "Polka")).last())
    }

    private fun decadePage(year: Int) = songListPage().apply {
        this.year = year
        title = com.cappielloantonio.tempo.util.Constants.MEDIA_BY_YEAR
        pageDrawn()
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
            if (page.hasMorePages()) page.getSongsByPage()
            library!!.idle()
        }

        val albums = list.value!!.map { it.albumId }
        assertEquals(60, albums.size)
        assertEquals(60, albums.toSet().size)
        assertFalse(page.hasMorePages())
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
    fun discoverKeepsOneCopyOfARecording() {
        library().seed {
            album(AlbumRow(id = "al", name = "Al"))
            listOf("r1", "r2", "r3").forEach { song(SongRow(id = it, albumId = "al", title = it)) }
            sameAudio("r1", "r2")
        }

        val ids = answers(SongRepository().getRandomSample(10, null, null)).last()!!.map { it.id }

        assertEquals(2, ids.size)
        assertTrue("r3" in ids)
        assertEquals(1, ids.count { it == "r1" || it == "r2" })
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

    // Sorted with the read, on the library's thread: Home and the New releases page each sorted
    // them on the main thread (code health VM-3)
    @Test
    fun newReleasesWithoutAnAddedDateComeLast() {
        val thisYear = Calendar.getInstance().get(Calendar.YEAR)
        library().albums(
            AlbumRow(id = "undated", name = "Undated", maxYear = thisYear, createdAt = 0),
            AlbumRow(id = "march", name = "March", maxYear = thisYear, createdAt = 1_000),
            AlbumRow(id = "may", name = "May", maxYear = thisYear, createdAt = 2_000),
        )

        val albums = answers(AlbumRepository().getAlbums("byYear", 500, thisYear, thisYear)).last()!!

        assertEquals(listOf("may", "march", "undated"), albums.map { it.id })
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
        assertEquals("not stored: null", listOf(null), answers(AlbumRepository().getAlbum("nope")))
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
    fun theArtistPagesInfoAndTopSongsReadLocally() {
        library().mixLibrary()

        val info = answers(ArtistRepository().getArtistFullInfo("ar1")).last()!!
        val top = answers(ArtistRepository().getTopSongs("ar1", 10)).last()!!

        assertEquals("Bio of one", info.biography)
        assertEquals(listOf("ar2"), info.similarArtists!!.map { it.id })
        assertEquals(listOf("s2", "s1"), top.map { it.id })
        assertNoMetadataRequests()
    }

    /** Artists ar1–ar3 with an album each in library 1 (ar3's in library 2), and "Sounds like" lists for ar1 and its album. */
    private fun InMemoryLibrary.soundsLikeLibrary() = seed {
        listOf("ar1" to 1, "ar2" to 1, "ar3" to 2).forEach { (id, lib) ->
            artist(ArtistRow(id = id, name = "R$id", sortName = "r$id"))
            album(AlbumRow(id = "al-$id", name = "Album $id", albumArtistId = id, libraryId = lib))
        }
        artistSoundsLike("ar1", listOf("ar3", "ar2"))
        albumSoundsLike("al-ar1", listOf("al-ar3", "al-ar2"))
    }

    @Test
    fun soundsLikeReadsTheLocalCopyAndAsksNothing() {
        library().soundsLikeLibrary()

        assertEquals(listOf("ar3", "ar2"), answers(ArtistRepository().getSoundsLikeArtists("ar1")).last()!!.map { it.id })
        assertEquals(listOf("al-ar3", "al-ar2"), answers(AlbumRepository().getSoundsLikeAlbums("al-ar1")).last()!!.map { it.id })
        assertEquals(emptyList<String>(), libraryRequests())
    }

    // Before a first Full Scan has read the listing (or on a server without it), no section: null, so
    // the page's KeyedRequest asks again on its next read rather than keeping "none" (code review)
    @Test
    fun soundsLikeArtistsWaitForTheirStage() {
        library(ready = Stage.values().toSet() - Stage.ARTIST_SOUNDS_LIKE).soundsLikeLibrary()

        assertEquals(listOf(null), answers(ArtistRepository().getSoundsLikeArtists("ar1")))
        assertEquals(listOf("al-ar3", "al-ar2"), answers(AlbumRepository().getSoundsLikeAlbums("al-ar1")).last()!!.map { it.id })
    }

    @Test
    fun soundsLikeAlbumsWaitForTheirStage() {
        library(ready = Stage.values().toSet() - Stage.ALBUM_SOUNDS_LIKE).soundsLikeLibrary()

        assertEquals(listOf(null), answers(AlbumRepository().getSoundsLikeAlbums("al-ar1")))
        assertEquals(listOf("ar3", "ar2"), answers(ArtistRepository().getSoundsLikeArtists("ar1")).last()!!.map { it.id })
    }

    // With a library chosen, an artist counts by its albums: before they're synced there's nothing to count by
    @Test
    fun soundsLikeArtistsAndMoreLikeThisWaitForTheAlbums() {
        library(ready = Stage.values().toSet() - Stage.ALBUMS).soundsLikeLibrary()

        assertEquals(listOf(null), answers(ArtistRepository().getSoundsLikeArtists("ar1")))
        assertEquals(listOf(null), answers(ArtistRepository().getArtistFullInfo("ar1")))
    }

    @Test
    fun soundsLikeAndMoreLikeThisReadTheChosenLibrary() {
        val library = library()
        library.soundsLikeLibrary()
        library.db.syncDao().replaceArtistData(listOf(com.cappielloantonio.tempo.navidrome.ArtistDataItem("ar1", null, listOf("ar3", "ar2"), emptyList(), 1, 1)), 1)
        // One call: replaceLibraries replaces the whole list
        library.db.syncDao().replaceLibraries(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Audiobooks")))
        com.cappielloantonio.tempo.library.LocalLibrary.get().reloadLibraries()
        Preferences.setActiveMusicFolderId("1")

        assertEquals(listOf("ar2"), answers(ArtistRepository().getSoundsLikeArtists("ar1")).last()!!.map { it.id })
        assertEquals(listOf("al-ar2"), answers(AlbumRepository().getSoundsLikeAlbums("al-ar1")).last()!!.map { it.id })
        assertEquals(listOf("ar2"), answers(ArtistRepository().getArtistFullInfo("ar1")).last()!!.similarArtists!!.map { it.id })
    }

    @Test
    fun beforeTheArtistDataIsSyncedTheArtistPageHasNoInfoAndAsksNothing() {
        library(ready = setOf(Stage.GENRES, Stage.ARTISTS, Stage.ALBUMS, Stage.SONGS)).mixLibrary()

        // None yet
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
