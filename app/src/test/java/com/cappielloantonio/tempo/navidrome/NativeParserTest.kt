package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.testing.FakeNavidrome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.Reader
import java.io.StringReader

/** The native listings, read one row at a time from recorded responses. */
class NativeParserTest {
    private val songs = FakeNavidrome.resource("songs.json")
    private val albums = FakeNavidrome.resource("albums.json")
    private val artists = FakeNavidrome.resource("artists.json")

    private fun changed(block: () -> Unit): NativeApiException.ResponseChanged {
        try {
            block()
        } catch (e: NativeApiException.ResponseChanged) {
            return e
        }
        fail("expected ResponseChanged")
        throw AssertionError()
    }

    @Test
    fun aRecordedSongPageParsesWithItsGenres() {
        val page = NativeParser.songs(StringReader(songs), 1_441_246)

        assertEquals(5, page.items.size)
        assertEquals(1_441_246, page.total)
        val first = page.items[0]
        assertEquals("3DFN1T1l2KIpdEUK8T8KU8", first.row.id)
        assertEquals("The One 2", first.row.title)
        assertEquals("the one 2", first.row.sortTitle)
        assertEquals("40ujFr79poFCOAjad6Motm", first.row.albumId)
        assertEquals("Shake the Shudder", first.row.album)
        assertEquals("!!!", first.row.artist)
        assertEquals("4dMclz76o0PBF3719MKSdE", first.row.artistId)
        assertEquals("4dMclz76o0PBF3719MKSdE", first.row.albumArtistId)
        assertEquals(1, first.row.track)
        assertEquals(1, first.row.disc)
        assertEquals(2017, first.row.year)
        assertEquals(266, first.row.duration) // 266.24 s, truncated
        assertEquals(320, first.row.bitRate)
        assertEquals(44100, first.row.sampleRate)
        assertEquals(2, first.row.channels)
        assertEquals("mp3", first.row.suffix)
        assertEquals(10_716_903L, first.row.size)
        assertEquals("!!!/Shake the Shudder (2017)/01-01 The One 2.mp3", first.row.path)
        assertEquals("Dance", first.row.genre)
        assertEquals(1, first.row.libraryId)
        assertEquals(
            listOf(
                GenreRef("01T2kwzyeJQraLbr1InhLz", "Dance"),
                GenreRef("0rKahHUxOK6VrE9yiKg4ej", "Alternative Rock"),
                GenreRef("4TekKaeL2lw3G54t3rr4YA", "Indie"),
                GenreRef("38I0WSpDX37vgWCeeCsuOI", "Indie Rock"),
            ),
            first.genres
        )
        assertEquals(listOf("3DFN1T1l2KIpdEUK8T8KU8", "5LrSg1Ze9gg6SDFbF2taaF", "4jWhFu6owrSVoT4LgACrEV", "0Be75kFSGDSytnHuYvm03I", "79gkR0SgEx1jP1ziOdgMqy"), page.items.map { it.row.id })
        assertEquals(listOf(1, 6, 7, 10, 11), page.items.map { it.row.track })
    }

    @Test
    fun lyricsTagsAndParticipantsAreSkipped() {
        // The recorded lyrics hold "]}, {\"x\":[" inside their string; the rows after them still parse
        assertTrue(songs.contains("]}, {"))

        val page = NativeParser.songs(StringReader(songs), 5)

        assertEquals("What R U Up 2Day?", page.items[1].row.title)
        assertEquals(5, page.received)
    }

    @Test
    fun unknownFieldsAreIgnored() {
        val extended = songs.replaceFirst("\"album\" :", "\"newField\" : {\"a\" : [1, 2, {\"b\" : null}]}, \"album\" :")

        val page = NativeParser.songs(StringReader(extended), 5)

        assertEquals("Shake the Shudder", page.items[0].row.album)
        assertEquals(5, page.items.size)
    }

    @Test
    fun aMissingRowIsReportedNotParsed() {
        val page = NativeParser.songs(StringReader("""[{"id":"x","missing":true}]"""), 1)

        assertEquals(listOf("x"), page.missingIds)
        assertTrue(page.items.isEmpty())
        assertEquals(1, page.received)
    }

    @Test
    fun aMissingFlagAfterTheFieldsStillReportsTheRow() {
        val page = NativeParser.songs(StringReader("""[{"id":"x","title":"T","albumId":"a","missing":true},{"id":"y","title":"U","albumId":"a","missing":false}]"""), 2)

        assertEquals(listOf("x"), page.missingIds)
        assertEquals(listOf("y"), page.items.map { it.row.id })
    }

    @Test
    fun aSongWithoutAlbumIdFailsThePage() {
        val e = changed { NativeParser.songs(StringReader("""[{"id":"s1","title":"T"}]"""), 1) }

        assertTrue(e.message!!, e.message!!.contains("albumId"))
    }

    @Test
    fun anAlbumWithoutNameFailsThePage() {
        val e = changed { NativeParser.albums(StringReader("""[{"id":"a1","name":null}]"""), 1) }

        assertTrue(e.message!!, e.message!!.contains("name"))
    }

    @Test
    fun aCutOffBodyFailsThePage() {
        changed { NativeParser.songs(StringReader(songs.substring(0, songs.length / 2)), 5) }
    }

    @Test
    fun aWrongTypeWhereANumberBelongsFailsThePage() {
        changed { NativeParser.songs(StringReader("""[{"id":"s1","title":"T","albumId":"a","trackNumber":"x"}]"""), 1) }
        changed { NativeParser.songs(StringReader("""[{"id":"s1","title":"T","albumId":"a","trackNumber":1.5e99}]"""), 1) }
        changed { NativeParser.songs(StringReader("""{"error":"not a list"}"""), 1) }
    }

    @Test
    fun aReaderFailureIsNotAChangedResponse() {
        val failure = TransportFailure(IOException("connection reset"))
        val text = songs
        val breaking = object : Reader() {
            private var position = 0
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                if (position > text.length / 2) throw failure
                val n = minOf(length, 64, text.length - position)
                text.toCharArray(position, position + n).copyInto(buffer, offset)
                position += n
                return n
            }

            override fun close() {}
        }

        try {
            NativeParser.songs(breaking, 5)
            fail("expected TransportFailure")
        } catch (e: TransportFailure) {
            assertSame(failure, e)
        }
    }

    @Test
    fun albumArtistsComeFromParticipants() {
        val page = NativeParser.albums(StringReader(albums), 149_208)

        val first = page.items[0]
        assertEquals(listOf(ArtistRef("5M3yix6dQqjVozD8bfs3eW", "#ff85f7")), first.albumArtists)
        assertEquals("38wfC1Sk0YC2yP8P1lbbOh", first.row.id)
        assertEquals("Aquamarine", first.row.name)
        assertEquals("aquamarine", first.row.sortName)
        assertEquals("5M3yix6dQqjVozD8bfs3eW", first.row.albumArtistId)
        assertEquals("#ff85f7", first.row.albumArtist)
        assertEquals("#ff85f7", first.row.albumArtistSort)
        assertEquals(2024, first.row.minYear)
        assertEquals(2024, first.row.maxYear)
        assertEquals("2024-05-12", first.row.date)
        assertEquals(1, first.row.songCount)
        assertEquals(141, first.row.duration) // 141.51 s
        assertEquals("single", first.row.releaseType)
        assertEquals(false, first.row.compilation)
        assertEquals("Breakcore", first.row.genre)
        assertEquals(1, first.row.libraryId)
        assertEquals(4, first.genres.size)
        assertEquals(GenreRef("2vThBom11ksuP0xS4Iklpe", "Breakcore"), first.genres[0])
        assertEquals(listOf(1, 1, 11), page.items.map { it.row.songCount })
    }

    @Test
    fun artistCountsComeFromAlbumArtistStats() {
        val page = NativeParser.artists(StringReader(artists), 35_187)

        val first = page.items[0].row
        assertEquals("002KIq3zJmBjWTV46f5YSf", first.id)
        assertEquals("MisterWives", first.name)
        assertEquals("misterwives", first.sortName)
        assertEquals(13, first.albumCount)
        assertEquals(80, first.songCount)
        assertEquals(listOf(1, 1), page.items.drop(1).map { it.row.albumCount })
        assertEquals(2, page.items[2].row.songCount)
    }

    @Test
    fun genresParse() {
        val page = NativeParser.genres(StringReader(FakeNavidrome.resource("genres.json")), 618)

        assertEquals(5, page.items.size)
        assertEquals("2Xzi8tUuMAKdseh9V1CQLp", page.items[0].row.id)
        assertEquals("2-Step", page.items[0].row.name)
    }

    @Test
    fun nullNumbersReadAsZeroAndNullTextAsNull() {
        val page = NativeParser.songs(StringReader("""[{"id":"s1","title":"T","albumId":"a","year":null,"bitDepth":null,"path":null,"rgTrackGain":null,"rgTrackPeak":0.98}]"""), 1)

        val row = page.items[0].row
        assertEquals(0, row.year)
        assertEquals(0, row.bitDepth)
        assertNull(row.path)
    }

    // ---- Rule fields (smart playlist generators) ------------------------------------------------

    private fun one(json: String) = NativeParser.songs(StringReader("[$json]"), 1).items.single()

    @Test
    fun aSongCarriesItsRuleFields() {
        val song = one("""{"id":"s1","title":"T","albumId":"a","bpm":120,"originalYear":1965,"compilation":true,"playCount":3,
            "playDate":"2026-10-01T10:00:00Z","rating":4,"starred":true,"starredAt":"2026-09-01T00:00:00Z",
            "tags":{"mood":["Calm","Sad"],"releasetype":["album","live"],"genre":["x"]},
            "participants":{"artist":[{"id":"a1","name":"Gotan Project"},{"id":"a2","name":"Cristina Vilallonga"}],"albumartist":[{"id":"a1","name":"Gotan Project"}],"composer":[{"id":"c","name":"C"}]}}""")

        val facts = song.facts
        assertEquals(120, facts.bpm)
        assertEquals(1965, facts.originalYear)
        assertTrue(facts.compilation)
        assertEquals(3L, facts.playCount)
        assertEquals(NativeRules.epochMillis("2026-10-01T10:00:00Z"), facts.playDate)
        assertEquals(4, facts.rating)
        assertTrue(facts.starred)
        assertEquals(NativeRules.epochMillis("2026-09-01T00:00:00Z"), facts.starredAt)
        assertEquals(listOf("Calm", "Sad"), facts.moods)
        assertEquals(listOf("album", "live"), facts.releaseTypes)
        assertEquals(listOf(ArtistRef("a1", "Gotan Project"), ArtistRef("a2", "Cristina Vilallonga")), facts.artists)
        assertEquals(listOf(ArtistRef("a1", "Gotan Project")), facts.albumArtists)
    }

    @Test
    fun aSongWithoutThemHasDefaults() {
        val facts = one("""{"id":"s1","title":"T","albumId":"a"}""").facts

        assertNull(facts.bpm)
        assertEquals(0, facts.originalYear)
        assertFalse(facts.compilation)
        assertEquals(0L, facts.playCount)
        assertEquals(0L, facts.playDate)
        assertEquals(0, facts.rating)
        assertFalse(facts.starred)
        assertEquals(0L, facts.starredAt)
        assertTrue(facts.moods.isEmpty())
        assertTrue(facts.releaseTypes.isEmpty())
        assertTrue(facts.artists.isEmpty())
        assertTrue(facts.albumArtists.isEmpty())
    }

    @Test
    fun albumTypeFallsBackToMbzAlbumType() {
        assertEquals(listOf("EP"), one("""{"id":"s1","title":"T","albumId":"a","mbzAlbumType":"EP"}""").facts.releaseTypes)
        // The tag wins when both are there, whichever comes first
        assertEquals(listOf("live"), one("""{"id":"s1","title":"T","albumId":"a","tags":{"releasetype":["live"]},"mbzAlbumType":"EP"}""").facts.releaseTypes)
    }

    @Test
    fun aRecordedSongReadsItsParticipants() {
        val first = NativeParser.songs(StringReader(songs), 5).items[0]

        assertEquals(listOf(ArtistRef("4dMclz76o0PBF3719MKSdE", "!!!")), first.facts.artists)
        assertEquals(2017, first.facts.originalYear)
        assertEquals(listOf("album"), first.facts.releaseTypes)
    }

    @Test
    fun anAlbumCarriesItsRating() {
        val album = NativeParser.albums(StringReader("""[{"id":"al","name":"N","rating":5}]"""), 1).items.single()

        assertEquals(5, album.row.rating)
        assertEquals(0, NativeParser.albums(StringReader("""[{"id":"al","name":"N"}]"""), 1).items.single().row.rating)
    }

    /**
     * Navidrome 0.65 made an album's createdAt its first scan time and moved the files' birth time,
     * which createdAt held before, to birthTime. The local "added" order keeps the birth time.
     */
    @Test
    fun anAlbumIsAddedAtItsBirthTimeWhenTheServerSendsOne() {
        fun created(json: String) = NativeParser.albums(StringReader("[$json]"), 1).items.single().row.createdAt
        val birth = NativeRules.epochMillis("2026-10-20T08:00:00Z")
        val scan = NativeRules.epochMillis("2026-10-22T09:30:00Z")

        // Either order of the two keys
        assertEquals(birth, created("""{"id":"al","name":"N","createdAt":"2026-10-22T09:30:00Z","birthTime":"2026-10-20T08:00:00Z"}"""))
        assertEquals(birth, created("""{"id":"al","name":"N","birthTime":"2026-10-20T08:00:00Z","createdAt":"2026-10-22T09:30:00Z"}"""))
        // A server before 0.65 sends no birthTime: its createdAt is the birth time
        assertEquals(scan, created("""{"id":"al","name":"N","createdAt":"2026-10-22T09:30:00Z"}"""))
        // A zero or unreadable birthTime (an album with no birth time stored) falls back to createdAt
        assertEquals(scan, created("""{"id":"al","name":"N","birthTime":"0001-01-01T00:00:00Z","createdAt":"2026-10-22T09:30:00Z"}"""))
        assertEquals(scan, created("""{"id":"al","name":"N","birthTime":null,"createdAt":"2026-10-22T09:30:00Z"}"""))
    }

    @Test
    fun parsesAnArtistDataPage() {
        val json = """[
            {"id":"ar1","biography":"A <a target='_blank' href='x'>bio</a>","similarIds":["ar2","ar3"],"topSongIds":["s1"],
             "changedAt":"2026-10-23T13:03:37.650716544Z","fetchedAt":"2026-10-23T13:29:55.2Z"},
            {"id":"ar2","biography":"","similarIds":[],"topSongIds":[],"changedAt":"2026-10-23T13:03:37Z","fetchedAt":null}
        ]"""

        val page = NativeParser.artistData(StringReader(json), 334)

        assertEquals(334, page.total)
        assertTrue(page.missingIds.isEmpty())
        val (first, second) = page.items
        assertEquals("ar1", first.artistId)
        assertEquals("A <a target='_blank' href='x'>bio</a>", first.biography)
        assertEquals(listOf("ar2", "ar3"), first.similarIds)
        assertEquals(listOf("s1"), first.topSongIds)
        assertEquals(1_792_760_617_650L, first.changedAt) // nanoseconds truncated to ms
        assertEquals(1_792_762_195_200L, first.fetchedAt)
        assertEquals("ar2", second.artistId)
        assertNull(second.biography) // the server's "" means no bio
        assertTrue(second.similarIds.isEmpty())
        assertTrue(second.topSongIds.isEmpty())
        assertEquals(1_792_760_617_000L, second.changedAt)
        assertNull(second.fetchedAt)
    }

    @Test
    fun anArtistDataRowWithoutIdIsAChangedResponse() {
        changed { NativeParser.artistData(StringReader("""[{"biography":"","similarIds":[],"topSongIds":[]}]"""), 1) }
    }

    // ---- AudioMuse instruments and sound genres (spec 2026-11-22 §3) ----

    @Test
    fun songTagsRowsKeepInstrumentsAndAudioGenresInOrder() {
        val page = NativeParser.songTagsListing(StringReader("""[{"id":"s1","moods":[],"vocals":null,"bpm":null,
            "instruments":["Drum Machine","Synthesizer"],"audioGenres":["Electronic","Techno","Minimal Techno"],
            "changedAt":"2026-11-22T13:04:53.481Z"}]"""), 1)

        val item = page.items.single()
        assertEquals(listOf("Drum Machine", "Synthesizer"), item.instruments)
        assertEquals(listOf("Electronic", "Techno", "Minimal Techno"), item.audioGenres)
    }

    @Test
    fun songTagsRowsOfAnOlderServerHaveNone() {
        val item = NativeParser.songTagsListing(StringReader("""[{"id":"s1","moods":["Calm"],"vocals":"Male","bpm":90,"changedAt":"2026-11-09T10:00:00Z"}]"""), 1).items.single()

        assertEquals(emptyList<String>(), item.instruments)
        assertEquals(emptyList<String>(), item.audioGenres)
    }

    @Test
    fun aSongReadsItsInstrumentAndAudioGenreTags() {
        val facts = one("""{"id":"s1","title":"T","albumId":"a","tags":{"instrument":["Piano"],"audiogenre":["Jazz","Bebop"]}}""").facts

        assertEquals(listOf("Piano"), facts.instruments)
        assertEquals(listOf("Jazz", "Bebop"), facts.audioGenres)
    }

    @Test
    fun theGenreTreeParses() {
        val tree = NativeParser.genreTree(StringReader("""{"changedAt": "2026-12-01T10:00:00.000Z",
            "nodes": [{"name": "Electronic", "parent": null, "level": 1, "promoted": false},
                      {"name": "Techno", "parent": "Electronic", "level": 2, "promoted": true},
                      {"name": "Minimal Techno", "parent": "Techno", "level": 3, "promoted": false}]}"""))

        assertEquals(NativeRules.epochMillis("2026-12-01T10:00:00.000Z"), tree.changedAt)
        assertEquals(listOf("Electronic", "Techno", "Minimal Techno"), tree.nodes.map { it.name })
        val techno = tree.nodes[1]
        assertEquals("techno", techno.nameKey)
        assertEquals("Electronic", techno.parent)
        assertEquals(2, techno.level)
        assertEquals(true, techno.promoted)
        assertEquals(null, tree.nodes[0].parent)
    }

    @Test
    fun aTreeBeforeAnyImportHasNoChangedAt() {
        val tree = NativeParser.genreTree(StringReader("""{"changedAt": null, "nodes": []}"""))

        assertEquals(null, tree.changedAt)
        assertEquals(emptyList<Any>(), tree.nodes)
    }
}
