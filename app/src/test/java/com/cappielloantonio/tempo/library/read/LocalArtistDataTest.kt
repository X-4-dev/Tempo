package com.cappielloantonio.tempo.library.read

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.sync.RowWriter
import com.cappielloantonio.tempo.navidrome.AlbumItem
import com.cappielloantonio.tempo.navidrome.ArtistDataItem
import com.cappielloantonio.tempo.navidrome.ArtistRef
import com.cappielloantonio.tempo.navidrome.GenreRef
import com.cappielloantonio.tempo.navidrome.SongFacts
import com.cappielloantonio.tempo.navidrome.SongItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import kotlin.random.Random

/**
 * Instant mixes and artist info from the synced artist data alone (spec 6.3): top songs and similar
 * artists where there are some, the song's genre, mood, year and BPM to lean towards it, and local
 * genre and mood matches where there's no data.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalArtistDataTest {
    private lateinit var db: LibraryDatabase
    private val random = Random(7)

    private val electronic = GenreRef("g1", "Electronic")
    private val punk = GenreRef("g2", "Punk")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        library()
    }

    @After
    fun tearDown() {
        db.close()
    }

    /**
     * Album artists A (electronic, the seed), B and C (A's similar artists), D (electronic, no data),
     * E (punk, unrelated). f1 is a track by X, who isn't an album artist, on A's album.
     */
    private fun library() {
        val dao = db.syncDao()
        val writer = RowWriter(dao)
        dao.upsertArtists(listOf("A", "B", "C", "D", "E").map { ArtistRow(id = it, name = "Artist $it", sortName = it) })
        writer.albums(
            listOf(
                album("alA", "A", 2010, electronic),
                album("alB", "B", 2011, electronic, punk),
                album("alC", "C", 1990, punk),
                album("alD", "D", 2012, electronic),
                album("alE", "E", 2000, punk),
            ), 1
        )
        writer.songs(
            listOf(
                song("a1", "alA", "A", 2010, 120, listOf(electronic), "happy"),
                song("a2", "alA", "A", 2010, 121, listOf(electronic), "happy"),
                song("a3", "alA", "A", 2010, 119, listOf(electronic)),
                song("a4", "alA", "A", 2009, 118, listOf(electronic)),
                song("a5", "alA", "A", 2011, 125, listOf(electronic)),
                song("f1", "alA", "X", 2010, 120, listOf(electronic)),
                song("b1", "alB", "B", 2011, 122, listOf(electronic), "happy"),
                song("b2", "alB", "B", 1980, 60, listOf(punk)),
                song("c1", "alC", "C", 1990, 180, listOf(punk)),
                song("c2", "alC", "C", 1991, 175, listOf(punk)),
                song("d1", "alD", "D", 2012, 124, listOf(electronic)),
                song("d2", "alD", "D", 2012, 126, listOf(electronic)),
                song("e1", "alE", "E", 2000, 190, listOf(punk), "angry"),
                song("e2", "alE", "E", 2001, 185, listOf(punk), "angry"),
            ), 1
        )
        dao.replaceArtistData(
            listOf(
                ArtistDataItem("A", "Bio A", listOf("ghost", "B", "C"), listOf("a2", "a1", "zzz-unknown"), 1, 1),
                // B's top songs put the punk track first: a song mix leans the other way
                ArtistDataItem("B", "Bio B", emptyList(), listOf("b2", "b1"), 1, 1),
                ArtistDataItem("C", null, emptyList(), emptyList(), 1, 1),
                ArtistDataItem("E", null, emptyList(), listOf("e1", "e2"), 1, 1),
            ), 1
        )
    }

    private fun album(id: String, artistId: String, year: Int, vararg genres: GenreRef) = AlbumItem(
        AlbumRow(id = id, name = "Album $id", albumArtistId = artistId, albumArtist = "Artist $artistId", minYear = year, maxYear = year, genre = genres.first().name),
        genres.toList(), listOf(ArtistRef(artistId, "Artist $artistId")),
    )

    private fun song(id: String, albumId: String, artistId: String, year: Int, bpm: Int, genres: List<GenreRef>, mood: String? = null): SongItem {
        val albumArtist = albumId.removePrefix("al")
        return SongItem(
            SongRow(id = id, albumId = albumId, title = "Song $id", artist = "Artist $artistId", artistId = artistId, albumArtistId = albumArtist, year = year, genre = genres.first().name),
            genres, SongFacts(bpm = bpm, moods = listOfNotNull(mood)),
        )
    }

    private fun ids(songs: List<com.cappielloantonio.tempo.subsonic.models.Child>) = songs.map { it.id }

    @Test
    fun artistMixUsesTopSongsAndSimilarArtistsTopSongs() {
        val mix = ids(LocalArtistData.artistMix(db, "A", random))

        assertEquals("a2", mix.first()) // the artist's first top song
        assertTrue(mix.toString(), mix.containsAll(listOf("a1", "b1", "b2", "c1", "c2")))
        // Only the artist's own tracks and its similar artists'
        assertTrue(mix.toString(), mix.all { it[0] in "abcf" })
        assertEquals(mix.size, mix.toSet().size)
    }

    @Test
    fun ignoresSimilarAndTopSongIdsThatArentSynced() {
        val mix = ids(LocalArtistData.artistMix(db, "A", random))
        val info = LocalArtistData.artistInfo(db, "A")!!

        assertFalse(mix.contains("zzz-unknown"))
        assertEquals(listOf("B", "C"), info.similarArtists!!.map { it.id })
        assertEquals(listOf("a2", "a1"), ids(LocalArtistData.topSongs(db, "A", 10)))
    }

    @Test
    fun anArtistWithoutDataMixesItsOwnTracksAndLocalMatches() {
        val mix = ids(LocalArtistData.artistMix(db, "D", random))

        assertTrue(mix.toString(), mix.containsAll(listOf("d1", "d2")))
        // Electronic like D: A's and B's electronic tracks, never the punk ones
        assertTrue(mix.toString(), mix.any { it[0] == 'a' })
        assertTrue(mix.toString(), mix.none { it in setOf("b2", "c1", "c2", "e1", "e2") })
    }

    @Test
    fun aSongMixPutsTheSeedFirstAndFavoursSharedGenreAndMood() {
        val ingredients = LocalArtistData.songIngredients(db, "a1", includeSeed = true, random = random)!!

        assertEquals("a1", ingredients.seed.first().id)
        // B's server order is b2, b1; b1 shares a1's genre, mood, year and tempo
        assertEquals(listOf("b1", "b2"), ids(ingredients.related.first()))
        assertEquals("a1", LocalArtistData.songMix(db, "a1", 20, includeSeed = true, random = random).first().id)
    }

    @Test
    fun aSongMixSeedsFromTheAlbumArtistWhenTheTrackArtistIsntSynced() {
        val mix = ids(LocalArtistData.songMix(db, "f1", 20, includeSeed = true, random = random))

        assertEquals("f1", mix.first())
        // A's ingredients: its top songs and its similar artists B and C
        assertTrue(mix.toString(), mix.containsAll(listOf("a2", "b1", "c1")))
    }

    @Test
    fun similarToATrackLeavesTheSeedOut() {
        val mix = ids(LocalArtistData.songMix(db, "a1", 20, includeSeed = false, random = random))

        assertTrue(mix.isNotEmpty())
        assertFalse(mix.toString(), mix.contains("a1"))
    }

    @Test
    fun aSongMixIsCutToTheCount() {
        assertEquals(5, LocalArtistData.songMix(db, "a1", 5, includeSeed = true, random = random).size)
    }

    @Test
    fun anAlbumMixFavoursTheAlbumsGenres() {
        val ingredients = LocalArtistData.albumIngredients(db, "alA", random)!!

        // Electronic and from 2010: b1 (electronic, 2011) before b2 (punk, 1980)
        assertEquals(listOf("b1", "b2"), ids(ingredients.related.first()))
        val mix = LocalArtistData.albumMix(db, "alA", 3, random)
        assertEquals(3, mix.size)
    }

    @Test
    fun artistInfoGivesTheBioAndSyncedSimilarArtistsInOrder() {
        val info = LocalArtistData.artistInfo(db, "A")!!

        assertEquals("Bio A", info.biography)
        assertEquals(listOf("B", "C"), info.similarArtists!!.map { it.id })
        assertEquals("Artist B", info.similarArtists!!.first().name)
    }

    @Test
    fun artistInfoIsNullWithoutARow() {
        assertNull(LocalArtistData.artistInfo(db, "D"))
    }

    @Test
    fun topSongsKeepTheServersOrderAndDropUnsyncedIds() {
        assertEquals(listOf("a2", "a1"), ids(LocalArtistData.topSongs(db, "A", 10)))
        assertEquals(listOf("a2"), ids(LocalArtistData.topSongs(db, "A", 1)))
        assertEquals(emptyList<String>(), ids(LocalArtistData.topSongs(db, "D", 10)))
    }

    @Test
    fun localMatchesComeFromAcrossALargeGenre() {
        // Ids are random base62, as Navidrome's: spread them over the alphabet, 600 electronic songs by F
        val alphabet = ('0'..'9') + ('A'..'Z') + ('a'..'z')
        val ids = (0 until 600).map { "${alphabet[it % 62]}${alphabet[it / 62]}-f" }
        db.syncDao().upsertArtists(listOf(ArtistRow(id = "F", name = "Artist F", sortName = "F")))
        RowWriter(db.syncDao()).albums(listOf(album("alF", "F", 2012, electronic)), 1)
        RowWriter(db.syncDao()).songs(ids.map { song(it, "alF", "F", 2012, 124, listOf(electronic)) }, 1)

        // D has no data: its mixes are local matches. Over several mixes they reach both ends of the ids
        val picked = (1..12).flatMap { seed -> ids(LocalArtistData.artistMix(db, "D", Random(seed))) }.filter { it.endsWith("-f") }

        assertTrue(picked.toString(), picked.any { it[0] < 'K' })
        assertTrue(picked.toString(), picked.any { it[0] > 'p' })
    }

    @Test
    fun localMatchesSpreadOverIdsThatArentBase62() {
        // Another server's ids (hex): starting points must follow the ids there are, not an alphabet
        // they don't use (points in A–Z and g–z all landed on the same two runs)
        val ids = (0 until 600).map { String.format("%04x-f", it * 109) }
        db.syncDao().upsertArtists(listOf(ArtistRow(id = "F", name = "Artist F", sortName = "F")))
        RowWriter(db.syncDao()).albums(listOf(album("alF", "F", 2012, electronic)), 1)
        RowWriter(db.syncDao()).songs(ids.map { song(it, "alF", "F", 2012, 124, listOf(electronic)) }, 1)

        val picked = (1..12).flatMap { seed -> ids(LocalArtistData.artistMix(db, "D", Random(seed))) }.filter { it.endsWith("-f") }

        // Uniform starts put about 1 in 8 picks at ids beginning 0 or a
        val clustered = picked.count { it[0] == '0' || it[0] == 'a' }
        assertTrue("$clustered of ${picked.size}: $picked", clustered * 3 < picked.size)
    }

    @Test
    fun aBigArtistsOwnTracksAreSampledNotReadWhole() {
        assertEquals(2, db.browseDao().songsOfArtist("A", 2).size)
        assertTrue(db.browseDao().songsOfArtist("A", 2).all { it.albumId == "alA" })
        assertEquals(6, db.browseDao().songsOfArtist("A", 100).size) // a1–a5 and f1 on A's album
    }

    @Test
    fun mixedSongsCarryTheirLocalRating() {
        // The minimum-rating filter reads userRating, as it did on the server's answers
        val rowid = db.syncDao().rowidsOf(listOf("b1")).single().songRowid
        db.syncDao().setSongRating(rowid, 1)

        val related = LocalArtistData.artistIngredients(db, "A", random).related.flatten()

        assertEquals(1, related.first { it.id == "b1" }.userRating)
        assertNull(related.first { it.id == "b2" }.userRating)
    }

    @Test
    fun unknownSongsAlbumsAndArtistsGiveNothing() {
        assertEquals(emptyList<String>(), ids(LocalArtistData.songMix(db, "nope", 20, includeSeed = true, random = random)))
        assertEquals(emptyList<String>(), ids(LocalArtistData.albumMix(db, "nope", 20, random)))
        assertEquals(emptyList<String>(), ids(LocalArtistData.artistMix(db, "nope", random)))
    }
}
