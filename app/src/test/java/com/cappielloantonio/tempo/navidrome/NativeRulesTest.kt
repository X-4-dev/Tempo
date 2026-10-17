package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.testing.FakeNavidrome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.StringReader

/** Cover ids, content types and times derived for synced rows, as Subsonic gives them. */
class NativeRulesTest {
    @Test
    fun anAlbumCoverCarriesItsImageHash() {
        assertEquals("al-38wfC1Sk0YC2yP8P1lbbOh_3e4ca3ecd9cac21e", NativeRules.albumCover("38wfC1Sk0YC2yP8P1lbbOh", "3e4ca3ecd9cac21e"))
    }

    // Plan Task 1.10 step 4 (2026-10-17): of 2,000 albums, the 20 without an image hash are the 20
    // the server sends no coverArt for; the other 1,980 match
    @Test
    fun anAlbumWithoutAHashHasNoCover() {
        assertNull(NativeRules.albumCover("a1", null))
        assertNull(NativeRules.albumCover("a1", ""))
    }

    @Test
    fun aSongCoverIsItsAlbumAndDisc() {
        assertEquals("dc-40ujFr79poFCOAjad6Motm:1", NativeRules.songCover("40ujFr79poFCOAjad6Motm", 1))
        assertEquals("dc-a1:2", NativeRules.songCover("a1", 2))
    }

    // Step 4: the server's artist coverArt is ar-<id>_<imageHash> (31,234 of 35,187 artists), none
    // without an image (3,953); the bare ar-<id> matched none of them
    @Test
    fun anArtistCoverCarriesItsImageHash() {
        assertEquals("ar-4dMclz76o0PBF3719MKSdE_7e6ee8b27fc877f1", NativeRules.artistCover("4dMclz76o0PBF3719MKSdE", "7e6ee8b27fc877f1"))
    }

    @Test
    fun anArtistWithoutAHashHasNoCover() {
        assertNull(NativeRules.artistCover("r1", null))
        assertNull(NativeRules.artistCover("r1", ""))
    }

    @Test
    fun theServersContentTypeWinsOverTheSuffix() {
        assertEquals("audio/x-flac", NativeRules.contentType("flac", "audio/x-flac"))
        assertEquals("audio/flac", NativeRules.contentType("flac", " "))
    }

    @Test
    fun contentTypeFollowsTheSuffixInAnyCase() {
        assertEquals("audio/flac", NativeRules.contentType("FLAC", null))
        assertEquals("audio/mpeg", NativeRules.contentType("mp3", null))
        assertEquals("audio/ogg", NativeRules.contentType("opus", null))
        assertEquals("audio/mp4", NativeRules.contentType("m4a", null))
        assertEquals("audio/x-aiff", NativeRules.contentType("aif", null))
    }

    @Test
    fun anUnknownSuffixHasNoContentType() {
        assertNull(NativeRules.contentType("xyz", null))
        assertNull(NativeRules.contentType(null, null))
    }

    @Test
    fun timesWithNanosecondsAndOffsetsParse() {
        // date -u -d 2026-10-11T21:43:12Z +%s = 1791754992
        assertEquals(1_791_754_992_123L, NativeRules.epochMillis("2026-10-11T21:43:12.123456789Z"))
        assertEquals(1_791_754_992_000L, NativeRules.epochMillis("2026-10-11T23:43:12+02:00"))
    }

    @Test
    fun aZeroTimeIsZero() {
        assertEquals(0L, NativeRules.epochMillis("0001-01-01T00:00:00Z"))
        assertEquals(0L, NativeRules.epochMillis(null))
        assertEquals(0L, NativeRules.epochMillis(""))
        assertEquals(0L, NativeRules.epochMillis("yesterday"))
    }

    @Test
    fun parsedRowsCarryTheirDerivedFields() {
        val song = NativeParser.songs(StringReader(FakeNavidrome.resource("songs.json")), 5).items[0].row
        val album = NativeParser.albums(StringReader(FakeNavidrome.resource("albums.json")), 3).items[0].row
        val artists = NativeParser.artists(StringReader(FakeNavidrome.resource("artists.json")), 3).items.map { it.row }

        assertEquals("dc-40ujFr79poFCOAjad6Motm:1", song.coverArt)
        assertEquals("audio/mpeg", song.contentType) // the server sends no contentType: from suffix mp3
        assertEquals(1_783_936_285_088L, song.createdAt) // 2026-07-13T09:51:25.088601204Z
        assertEquals("al-38wfC1Sk0YC2yP8P1lbbOh_3e4ca3ecd9cac21e", album.coverArt)
        assertEquals(1_791_232_623_593L, album.importedAt) // 2026-10-05T20:37:03.593273295Z
        assertEquals(1_783_936_285_246L, album.createdAt) // 2026-07-13T09:51:25.246415117Z
        assertEquals("ar-002KIq3zJmBjWTV46f5YSf_edab92e0af2e4423", artists[0].coverArt)
        assertNull("no image hash", artists[1].coverArt)
    }

    @Test
    fun aSongCoverFollowsItsDiscWhicheverFieldComesFirst() {
        val page = NativeParser.songs(StringReader("""[{"discNumber":2,"id":"s1","title":"T","albumId":"a1"},{"id":"s2","albumId":"a1","title":"U","discNumber":3}]"""), 2)

        assertEquals(listOf("dc-a1:2", "dc-a1:3"), page.items.map { it.row.coverArt })
    }
}
