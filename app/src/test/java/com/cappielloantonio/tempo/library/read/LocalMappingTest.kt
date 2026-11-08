package com.cappielloantonio.tempo.library.read

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumArtistRow
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.util.Date

/** Local rows become the models the server's answers did, so the pages need no change; and the browse queries. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalMappingTest {
    private lateinit var db: LibraryDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun anAlbumRowBecomesTheAlbumTheServerWouldSend() {
        val row = AlbumRow(
            id = "a1", name = "Aquamarine", sortName = "aquamarine", albumArtistId = "ar1", albumArtist = "#ff85f7",
            albumArtistSort = "#ff85f7", minYear = 2023, maxYear = 2024, date = "2024-05-12", songCount = 11, duration = 2080,
            releaseType = "album", compilation = true, coverArt = "al-a1_hash", importedAt = 5_000, createdAt = 1_783_936_285_246,
            libraryId = 1, genre = "Breakcore", seenScan = 3,
        )

        val album = LocalMapping.album(row)

        assertEquals("a1", album.id)
        assertEquals("Aquamarine", album.name)
        assertEquals("aquamarine", album.sortName)
        assertEquals(2024, album.year) // max_year
        assertEquals("#ff85f7", album.artist)
        assertEquals("ar1", album.artistId)
        assertEquals("al-a1_hash", album.coverArtId)
        assertEquals(Date(1_783_936_285_246), album.created)
        assertEquals("Breakcore", album.genre)
        assertEquals(11, album.songCount)
        assertEquals(2080, album.duration)
        assertEquals(true, album.isCompilation)
        assertEquals(listOf("album"), album.releaseTypes)
        assertNull(album.starred)
    }

    @Test
    fun anAlbumWithoutAReleaseTypeHasNone() {
        assertEquals(emptyList<String>(), LocalMapping.album(AlbumRow(id = "a1", name = "A")).releaseTypes)
    }

    @Test
    fun aSongRowBecomesAPlayableChild() {
        val row = SongRow(
            id = "s1", albumId = "a1", title = "The One 2", sortTitle = "the one 2", artist = "!!!", artistId = "ar1",
            album = "Shake the Shudder", albumArtistId = "ar1", track = 1, disc = 2, year = 2017, duration = 266, bitRate = 320,
            sampleRate = 44100, bitDepth = 16, channels = 2, suffix = "mp3", contentType = "audio/mpeg", size = 10_716_903,
            path = "!!!/Shake the Shudder (2017)/01-01 The One 2.mp3", coverArt = "dc-a1:2",
            genre = "Dance", createdAt = 1_783_936_285_088, libraryId = 1,
        )

        val song = LocalMapping.song(row)

        assertEquals("s1", song.id)
        assertEquals("a1", song.parentId) // the album, as Navidrome's folder view has it
        assertFalse(song.isDir)
        assertEquals("music", song.type)
        assertEquals("The One 2", song.title)
        assertEquals("Shake the Shudder", song.album)
        assertEquals("!!!", song.artist)
        assertEquals("a1", song.albumId)
        assertEquals("ar1", song.artistId)
        assertEquals(1, song.track)
        assertEquals(2, song.discNumber)
        assertEquals(2017, song.year)
        assertEquals(266, song.duration)
        assertEquals(320, song.bitrate)
        assertEquals(44100, song.samplingRate)
        assertEquals(16, song.bitDepth)
        assertEquals("mp3", song.suffix)
        assertEquals("audio/mpeg", song.contentType)
        assertEquals(10_716_903L, song.size)
        assertEquals("!!!/Shake the Shudder (2017)/01-01 The One 2.mp3", song.path)
        assertEquals("dc-a1:2", song.coverArtId)
        assertEquals("Dance", song.genre)
        assertEquals(Date(1_783_936_285_088), song.created)
    }

    @Test
    fun anArtistAndAGenreBecomeTheirModels() {
        val artist = LocalMapping.artist(ArtistRow(id = "ar1", name = "MisterWives", albumCount = 13, songCount = 80, coverArt = "ar-ar1"))
        val genre = LocalMapping.genre(GenreRow(id = "g1", name = "Pop", songCount = 380_867, albumCount = 40_570))

        assertEquals("ar1", artist.id)
        assertEquals("MisterWives", artist.name)
        assertEquals(13, artist.albumCount)
        assertEquals("ar-ar1", artist.coverArtId)
        assertEquals("Pop", genre.genre)
        assertEquals(380_867, genre.songCount)
        assertEquals(40_570, genre.albumCount)
    }

    @Test
    fun anAlbumWithItsSongsAndAnArtistWithItsAlbums() {
        val withSongs = LocalMapping.albumWithSongs(AlbumRow(id = "a1", name = "A"), listOf(SongRow(id = "s1", albumId = "a1", title = "T")))
        val withAlbums = LocalMapping.artistWithAlbums(ArtistRow(id = "ar1", name = "R"), listOf(AlbumRow(id = "a1", name = "A"), AlbumRow(id = "a2", name = "B")))

        assertEquals("a1", withSongs.id)
        assertEquals(listOf("s1"), withSongs.songs!!.map { it.id })
        assertEquals("ar1", withAlbums.id)
        assertEquals(listOf("a1", "a2"), withAlbums.albums!!.map { it.id })
    }

    // ---- Browse queries ------------------------------------------------------------------------

    @Test
    fun anAlbumsSongsComeInDiscAndTrackOrder() {
        db.syncDao().upsertSongs(listOf(
            SongRow(id = "d2t1", albumId = "a1", title = "C", disc = 2, track = 1),
            SongRow(id = "d1t2", albumId = "a1", title = "B", disc = 1, track = 2),
            SongRow(id = "d1t1", albumId = "a1", title = "A", disc = 1, track = 1),
            SongRow(id = "other", albumId = "a2", title = "X", disc = 1, track = 1),
        ))

        assertEquals(listOf("d1t1", "d1t2", "d2t1"), db.browseDao().songsOfAlbum("a1").map { it.id })
    }

    @Test
    fun untaggedSongsComeInTheSameOrderOnTheAlbumPageAndFromSeveralAlbums() {
        // LIB-6: the album page ordered disc/track ties by title, the multi-album read by id, so
        // "play album" from search or an artist played an untagged album in another order
        db.syncDao().upsertSongs(listOf(
            SongRow(id = "s1", albumId = "a1", title = "Zebra"),
            SongRow(id = "s2", albumId = "a1", title = "apple"),
            SongRow(id = "s3", albumId = "a1", title = "Mango"),
        ))

        assertEquals(listOf("s2", "s3", "s1"), db.browseDao().songsOfAlbum("a1").map { it.id })
        assertEquals(listOf("s2", "s3", "s1"), db.browseDao().songsOfAlbums(listOf("a1")).map { it.id })
    }

    @Test
    fun anArtistsAlbumsAreNewestFirstIncludingThoseCreditedOnlyInTheJoin() {
        val dao = db.syncDao()
        dao.upsertArtists(listOf(ArtistRow(id = "ar1", name = "R"), ArtistRow(id = "ar2", name = "S")))
        dao.upsertAlbums(listOf(
            AlbumRow(id = "old", name = "Old", albumArtistId = "ar1", maxYear = 1999),
            AlbumRow(id = "new", name = "New", albumArtistId = "ar1", maxYear = 2020),
            AlbumRow(id = "split", name = "Split", albumArtistId = "ar2", maxYear = 2010),
        ))
        dao.insertIgnoreAlbumArtists(listOf(AlbumArtistRow("split", "ar1"), AlbumArtistRow("split", "ar2")))

        assertEquals(listOf("new", "split", "old"), db.browseDao().albumsOfArtist("ar1", null).map { it.id })
    }

    @Test
    fun anArtistCreditedOnlyAsParticipantIsListedInItsLibrary() {
        val dao = db.syncDao()
        dao.upsertArtists(listOf(ArtistRow(id = "ar1", name = "Guest Artist"), ArtistRow(id = "ar2", name = "Main Artist")))
        // ar1's only album names ar2 as its album artist; ar1 is credited through the album_artist join
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "Split", albumArtistId = "ar2", libraryId = 2)))
        dao.insertIgnoreAlbumArtists(listOf(AlbumArtistRow("a1", "ar1"), AlbumArtistRow("a1", "ar2")))

        assertEquals(listOf("ar1"), db.browseDao().searchArtists(FtsQuery.matchText("guest")!!, 2, 10).map { it.id })
        assertEquals(emptyList<String>(), db.browseDao().searchArtists(FtsQuery.matchText("guest")!!, 1, 10).map { it.id })
        assertEquals(listOf("ar1"), db.browseDao().searchArtists(FtsQuery.matchText("guest")!!, null, 10).map { it.id })
    }

    @Test
    fun genresAreListedByNameAndFilteredByLibrary() {
        val dao = db.syncDao()
        dao.upsertGenres(listOf(GenreRow(id = "g1", name = "rock"), GenreRow(id = "g2", name = "Jazz"), GenreRow(id = "g3", name = "Ambient")))
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "A", libraryId = 1), AlbumRow(id = "a2", name = "B", libraryId = 2)))
        dao.insertIgnoreAlbumGenres(listOf(
            com.cappielloantonio.tempo.library.db.AlbumGenreRow("a1", "g1"),
            com.cappielloantonio.tempo.library.db.AlbumGenreRow("a2", "g2"),
        ))

        assertEquals(listOf("Ambient", "Jazz", "rock"), db.browseDao().genres(null).map { it.name })
        assertEquals(listOf("rock"), db.browseDao().genres(1).map { it.name })
    }

    @Test
    fun rowsAreFetchedByIdsInChunks() {
        db.syncDao().upsertSongs((1..1_000).map { SongRow(id = "s$it", albumId = "a", title = "T") })

        assertEquals(1_000, db.browseDao().songsByIds((1..1_200).map { "s$it" }).size)
        assertEquals(1_000, db.browseDao().songsOfAlbums(listOf("a")).size)
    }
}
