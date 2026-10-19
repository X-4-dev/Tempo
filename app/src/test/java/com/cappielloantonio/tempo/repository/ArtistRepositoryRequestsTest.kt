package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SimilarArtistID3
import com.cappielloantonio.tempo.subsonic.models.TopSongs
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private lateinit var prefs: FakePreferences
    private lateinit var mainThread: Executor
    private val repository = ArtistRepository()

    @Before
    fun setUp() {
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
        server = FakeSubsonic()
        // Local reads ask the preferences for the active library
        prefs = FakePreferences.installOn(server.app)
        Preferences.setServerId("srv-1")
        // What the server lists here is synced: the lists the server ranks show only that (plan deviation 22)
        library = InMemoryLibrary().apply {
            stored(songs = listOf("a", "b", "c", "s", "1", "2"), albums = listOf("a", "b"), artists = listOf("a", "b", "c"))
            answerInPlace()
        }
    }

    @After
    fun tearDown() {
        library.close()
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
        server.close()
    }

    private fun artistNamed(id: String, name: String? = null) = ArtistID3().apply { this.id = id; this.name = name }

    private fun artistWith(id: String, name: String?, vararg albums: AlbumID3) = ArtistWithAlbumsID3().apply {
        this.id = id
        this.name = name
        this.albums = albums.toList()
    }

    private fun album(id: String, songCount: Int = 1) = AlbumID3().apply { this.id = id; this.songCount = songCount }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    private class MixRecorder : ArtistRepository.ArtistMixCallbacks {
        val events = mutableListOf<String>()
        var first: Child? = null
        var rest: List<Child> = emptyList()

        override fun onFirst(first: Child) {
            events.add("first ${first.id}")
            this.first = first
        }

        override fun onBackfill(first: Child, rest: List<Child>) {
            events.add("backfill ${first.id}")
            this.rest = rest
        }

        override fun onEmpty() {
            events.add("empty")
        }
    }

    private fun seedArtist() = artistNamed("seed", "Seed")

    private fun info(vararg similar: Pair<String?, String?>) = ArtistInfo2().apply {
        similarArtists = similar.map { (id, name) -> SimilarArtistID3().apply { this.id = id; this.name = name } }
    }

    private fun by(artistId: String, vararg ids: String) = ids.map { Child(id = it).apply { this.artistId = artistId } }

    private fun top(artistId: String, vararg ids: String) = TopSongs().apply { songs = by(artistId, *ids) }

    @Test
    fun artistMixPlaysTheFirstTopTrackBeforeTheRelatedArtistsAnswer() {
        library.stored(songs = listOf("s1", "s2", "a1", "b1"), artists = listOf("seed", "r1", "r2"))
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), null, null, mix)

        server.only("getTopSongs").reply { it.topSongs = top("seed", "s1", "s2") }
        assertEquals(listOf("first s1"), mix.events)

        server.only("getArtistInfo2").reply { it.artistInfo2 = info("r1" to "R1", "r2" to "R2") }
        val topCalls = server.calls("getTopSongs")
        assertEquals(listOf("Seed", "R1", "R2"), topCalls.map { it.arg<String>(0) })
        assertEquals(50, topCalls[0].arg<Int>(1))
        assertEquals(10, topCalls[1].arg<Int>(1))

        topCalls[1].reply { it.topSongs = top("r1", "a1") }
        assertEquals(listOf("first s1"), mix.events)

        topCalls[2].reply { it.topSongs = top("r2", "b1") }
        assertEquals(listOf("first s1", "backfill s1"), mix.events)
        assertEquals(setOf("s2", "a1", "b1"), mix.rest.map { it.id }.toSet())
    }

    @Test
    fun artistMixFromTheArtistPageSendsNoRequestForWhatThePageHas() {
        val mix = MixRecorder()

        repository.getArtistMix(seedArtist(), by("seed", "s1", "s2"), ArtistInfo2(), mix)

        assertEquals(listOf("first s1", "backfill s1"), mix.events)
        assertEquals(listOf("s2"), mix.rest.map { it.id })
        assertTrue(server.methods().isEmpty())
    }

    @Test
    fun unsyncedTopSongsAreLeftOut() {
        library.stored(songs = listOf("s2"))
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), null, ArtistInfo2(), mix)

        server.only("getTopSongs").reply { it.topSongs = top("seed", "gone", "s2") }

        assertEquals(listOf("first s2", "backfill s2"), mix.events)
        assertTrue(mix.rest.isEmpty())
    }

    @Test
    fun unsyncedSimilarArtistsAreNotFetched() {
        library.stored(artists = listOf("r1"))
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), by("seed", "s1"), null, mix)

        server.only("getArtistInfo2").reply { it.artistInfo2 = info("gone" to "Gone", "r1" to "R1") }

        assertEquals(listOf("R1"), server.calls("getTopSongs").map { it.arg<String>(0) })
    }

    @Test
    fun aFailedRelatedArtistStillLetsTheMixFinish() {
        library.stored(songs = listOf("b1"))
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), by("seed", "s1"), info("r1" to "R1", "r2" to "R2"), mix)

        val topCalls = server.calls("getTopSongs")
        // R1 has no top songs and no synced tracks to fall back on
        topCalls[0].fail()
        assertEquals(listOf("first s1"), mix.events)

        topCalls[1].reply { it.topSongs = top("r2", "b1") }

        assertEquals(listOf("first s1", "backfill s1"), mix.events)
        assertEquals(listOf("b1"), mix.rest.map { it.id })
    }

    @Test
    fun anArtistWithoutTopTracksUsesTheirOwnSyncedTracks() {
        library.seed {
            artist(ArtistRow(id = "seed", name = "Seed"))
            album(AlbumRow(id = "x", name = "X", albumArtistId = "seed"))
            listOf("x1", "x2", "x3").forEach { song(SongRow(id = it, albumId = "x", artistId = "seed", artist = "Seed")) }
            // A guest on the artist's album: not one of theirs
            song(SongRow(id = "g1", albumId = "x", artistId = "guest", artist = "Guest"))
        }
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), null, ArtistInfo2(), mix)

        server.only("getTopSongs").reply { it.topSongs = TopSongs() }

        assertEquals(2, mix.events.size)
        assertEquals("backfill ${mix.first!!.id}", mix.events[1])
        assertEquals(setOf("x1", "x2", "x3"), (listOf(mix.first!!) + mix.rest).map { it.id }.toSet())
        // The fallback is read locally
        assertEquals(listOf("getTopSongs"), server.methods().filter { it != "getStarred2" })
    }

    @Test
    fun topSongsOfAnArtistWithTheSameNameAreLeftOut() {
        library.stored(songs = listOf("h1", "s1"))
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), null, ArtistInfo2(), mix)

        server.only("getTopSongs").reply {
            it.topSongs = TopSongs().apply { songs = by("someone-else", "h1") + by("seed", "s1") }
        }

        assertEquals(listOf("first s1", "backfill s1"), mix.events)
        assertTrue(mix.rest.isEmpty())
    }

    @Test
    fun theArtistAndArtistsWithoutAnIdAreNotRelatedArtists() {
        val mix = MixRecorder()

        repository.getArtistMix(seedArtist(), by("seed", "s1"), info("seed" to "Seed", null to "Ghost", "r1" to "R1"), mix)

        assertEquals(listOf("R1"), server.calls("getTopSongs").map { it.arg<String>(0) })
    }

    @Test
    fun noSeedTracksStartsTheMixWithARelatedArtistsSong() {
        library.stored(songs = listOf("a1", "a2"))
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), null, info("r1" to "R1"), mix)

        val topCalls = server.calls("getTopSongs")
        // The seed isn't synced, so it has no tracks of its own to fall back on
        topCalls[0].reply { it.topSongs = TopSongs() }
        assertTrue(mix.events.isEmpty())

        topCalls[1].reply { it.topSongs = top("r1", "a1", "a2") }

        assertEquals(listOf("first a1", "backfill a1"), mix.events)
        assertEquals(listOf("a2"), mix.rest.map { it.id })
    }

    @Test
    fun songsBelowTheMinimumRatingNeverPlayFirstAndAreLeftOut() {
        prefs.edit().putInt("min_star_rating", 3).apply()
        library.stored(songs = listOf("low", "s2", "r-low", "a1"), artists = listOf("r1"))
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), null, info("r1" to "R1"), mix)

        val topCalls = server.calls("getTopSongs")
        topCalls[0].reply {
            it.topSongs = TopSongs().apply { songs = by("seed", "low", "s2").also { songs -> songs[0].userRating = 1 } }
        }
        assertEquals(listOf("first s2"), mix.events)

        topCalls[1].reply {
            it.topSongs = TopSongs().apply { songs = by("r1", "r-low", "a1").also { songs -> songs[0].userRating = 1 } }
        }

        assertEquals(listOf("first s2", "backfill s2"), mix.events)
        assertEquals(listOf("a1"), mix.rest.map { it.id })
    }

    @Test
    fun noTracksAnywhereIsAnEmptyMix() {
        val mix = MixRecorder()
        repository.getArtistMix(seedArtist(), null, ArtistInfo2(), mix)

        server.only("getTopSongs").fail()

        assertEquals(listOf("empty"), mix.events)
    }

    @Test
    fun fullInfoAnswersOnlyAReply() {
        val info = repository.getArtistFullInfo("a")
        val failed = repository.getArtistFullInfo("b")

        server.calls("getArtistInfo2")[0].reply { it.artistInfo2 = ArtistInfo2() }
        server.calls("getArtistInfo2")[1].fail()

        assertTrue(info.value is ArtistInfo2)
        assertNull(failed.value)
    }

    // Emulator pass 2026-10-17, finding 8: unsynced items are hidden everywhere (plan deviation 22)
    @Test
    fun similarArtistsAreOnlyTheSyncedOnes() {
        val info = repository.getArtistFullInfo("a")

        server.only("getArtistInfo2").reply {
            it.artistInfo2 = ArtistInfo2().apply {
                biography = "Bio"
                similarArtists = listOf("b", "gone", "c").map { id -> SimilarArtistID3().apply { this.id = id } }
            }
        }

        assertEquals(listOf("b", "c"), info.value!!.similarArtists!!.map { it.id })
        assertEquals("the rest as it came", "Bio", info.value!!.biography)
    }

    @Test
    fun topSongsAnswerANewListEvenWhenEmpty() {
        val top = repository.getTopSongs("Name", 10)
        val placeholder = top.value
        val failed = repository.getTopSongs("Name", 10)
        val failedPlaceholder = failed.value

        val call = server.calls("getTopSongs")[0]
        assertEquals("Name", call.arg<String>(0))
        call.reply { it.topSongs = TopSongs() }
        server.calls("getTopSongs")[1].fail()

        assertTrue(top.value!!.isEmpty())
        assertNotSame(placeholder, top.value)
        assertTrue(failed.value!!.isEmpty())
        assertNotSame(failedPlaceholder, failed.value)
    }

    @Test
    fun shufflingAnEmptyAlbumListAnswersAnEmptyList() {
        val random = repository.getRandomSong(emptyList(), 50)

        assertEquals(emptyList<Child>(), random.value)
    }

    @Test
    fun randomSongsLeaveTheCallersAlbumListAlone() {
        // Ten albums: a shuffle of the caller's list would leave three in order one time in six
        val ids = (1..10).map { "a$it" }
        val albums = ids.map { album(it) }

        repository.getRandomSong(albums, 50)

        assertEquals(ids, albums.map { it.id })
    }
}
