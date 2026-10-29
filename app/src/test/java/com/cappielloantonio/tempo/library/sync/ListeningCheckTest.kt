package com.cappielloantonio.tempo.library.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.navidrome.TokenStore
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The start-up listening check: recent plays, loves and (daily) ratings into the local copy (spec §12.2). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@OptIn(ExperimentalOkHttpApi::class)
class ListeningCheckTest {
    private val fake = FakeNavidrome()
    private val library = InMemoryLibrary()
    private val db get() = library.db
    private var now = 5_000L
    private val mark = 1_000L

    private val api = NativeApi(
        client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane()),
        baseUrl = { fake.baseUrl },
        credentials = { Credentials("test", "test") },
        tokens = object : TokenStore {
            @Volatile var token: String? = "test-token"
            override fun get() = token
            override fun set(token: String?) {
                this.token = token
            }
        },
        subsonicParams = { mapOf("u" to "test", "p" to "test", "v" to "1.16.1", "c" to "tempo", "f" to "json") },
        serverVersion = { "0.58.0" },
    )

    private val subsonic = object : ListeningSubsonic {
        var recent: List<RecentAlbum> = emptyList()
        var starred = StarredIds(emptyMap(), emptyMap(), emptyMap())
        val recentAsked = mutableListOf<Int>()

        override fun recentAlbums(offset: Int, size: Int): List<RecentAlbum> {
            recentAsked += offset
            return recent.drop(offset).take(size)
        }

        override fun starred(): StarredIds = starred
    }

    private var ratingsDue = false
    private val ratingsDoneAt = mutableListOf<Long>()

    private fun check(ratingsPage: Int = 500) = ListeningCheck(
        db, api, subsonic, { now }, { ratingsDue }, { ratingsDoneAt += it }, songBatch = 50, ratingsPage = ratingsPage,
    )

    @After
    fun tearDown() {
        library.close()
        fake.close()
    }

    /** Albums r1..rN with one stored song each, after a Full Scan that set the mark. */
    private fun synced(vararg albums: String) = library.seed {
        albums.forEach {
            album(AlbumRow(id = it, name = it))
            song(SongRow(id = "$it-s", albumId = it, title = "Song $it"))
        }
        db.syncDao().saveState(SyncStateRow(fullScanDone = true, listeningMark = mark))
    }

    private fun serverSong(id: String, album: String, fill: com.google.gson.JsonObject.() -> Unit = {}) =
        fake.song(id, album).apply(fill).also { fake.songs += it }

    private fun fact(songId: String, column: String): String? =
        db.query("SELECT $column FROM song_facts f JOIN song s ON s.rowid = f.song_rowid WHERE s.id = ?", arrayOf(songId)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private fun listeningMark() = db.syncDao().state()!!.listeningMark

    @Test
    fun recentPlaysUpdateCountsAndDates() {
        synced("r1", "r2", "r3")
        serverSong("r1-s", "r1") { addProperty("playCount", 5); addProperty("playDate", "2026-10-01T10:00:00Z") }
        serverSong("r2-s", "r2") { addProperty("playCount", 2) }
        serverSong("r3-s", "r3") { addProperty("playCount", 9) }
        subsonic.recent = listOf(RecentAlbum("r1", mark + 10), RecentAlbum("r2", mark + 5), RecentAlbum("r3", mark - 1))

        assertEquals(ListeningCheck.Outcome.DONE, check().run())

        assertEquals("5", fact("r1-s", "play_count"))
        assertEquals(NativeRules.epochMillis("2026-10-01T10:00:00Z").toString(), fact("r1-s", "play_date"))
        assertEquals("2", fact("r2-s", "play_count"))
        assertNull("r3 was played before the mark", fact("r3-s", "play_count"))
        val asked = fake.requests("/api/song").flatMap { it.requestUrl!!.queryParameterValues("album_id") }
        assertEquals(setOf("r1", "r2"), asked.toSet())
        assertEquals(now, listeningMark())
    }

    @Test
    fun recentAlbumsArePagedUntilOneIsNotNewer() {
        synced("r1")
        subsonic.recent = (1..120).map { RecentAlbum("x$it", mark + 1_000 - it) } + RecentAlbum("old", mark - 5)

        check().run()

        // Pages of 50 until the first album not newer than the mark: offsets 0, 50, 100
        assertEquals(listOf(0, 50, 100), subsonic.recentAsked)
    }

    @Test
    fun anAlbumPlayedExactlyAtTheMarkIsNotFetched() {
        synced("r1")
        subsonic.recent = listOf(RecentAlbum("r1", mark))

        check().run()

        assertTrue(fake.requests("/api/song").isEmpty())
    }

    @Test
    fun lovesAreReplaced() {
        synced("x", "y")
        library.seed {
            facts("x-s") { starred = true; starredAt = 7 }
            lovedArtist("old-artist")
        }
        subsonic.starred = StarredIds(mapOf("y-s" to 4_000L), mapOf("y" to 3_000L), mapOf("new-artist" to 2_000L))

        check().run()

        assertEquals("0", fact("x-s", "starred"))
        assertEquals("1", fact("y-s", "starred"))
        assertEquals("4000", fact("y-s", "starred_at"))
        val loved = db.query("SELECT artist_id, starred_at FROM loved_artist", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) } }
        assertEquals(listOf("new-artist" to 2_000L), loved)
        val albums = db.query("SELECT album_id, starred_at FROM loved_album", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) } }
        assertEquals(listOf("y" to 3_000L), albums)
    }

    // ---- Home reads its listening sections from the local copy once a check has run (FOLLOWUPS 1.13, 2)

    @Test
    fun aCheckMarksTheListeningDataChecked() {
        synced("x")
        assertEquals(false, db.syncDao().state()!!.listeningChecked)

        check().run()

        assertEquals(true, db.syncDao().state()!!.listeningChecked)
    }

    @Test
    fun aCheckThatFoundNothingNewSaysSo() {
        synced("x", "y")
        library.seed {
            facts("x-s") { starred = true; starredAt = 7 }
            lovedAlbum("y", 8)
            lovedArtist("ar", 9)
        }
        subsonic.starred = StarredIds(mapOf("x-s" to 7L), mapOf("y" to 8L), mapOf("ar" to 9L))

        val check = check()
        check.run()

        assertEquals(false, check.lovesChanged)
        assertEquals(false, check.playsChanged)
    }

    @Test
    fun aCheckSaysWhetherLovesOrPlaysChanged() {
        // Apart: new plays mustn't reshuffle Home's starred rows, new loves its Recently played
        synced("x", "y")
        serverSong("x-s", "x") { addProperty("playCount", 1); addProperty("playDate", "2026-10-01T10:00:00Z") }

        subsonic.recent = listOf(RecentAlbum("x", mark + 1))
        check().apply { run() }.let {
            assertEquals(true, it.playsChanged)
            assertEquals(false, it.lovesChanged)
        }

        subsonic.recent = emptyList()
        subsonic.starred = StarredIds(emptyMap(), mapOf("y" to 1L), emptyMap())
        check().apply { run() }.let {
            assertEquals(false, it.playsChanged)
            assertEquals(true, it.lovesChanged)
        }

        subsonic.starred = StarredIds(emptyMap(), emptyMap(), mapOf("ar" to 1L))
        assertEquals(true, check().apply { run() }.lovesChanged)

        subsonic.starred = StarredIds(mapOf("y-s" to 1L), emptyMap(), mapOf("ar" to 1L))
        assertEquals(true, check().apply { run() }.lovesChanged)
    }

    @Test
    fun aPlayTempoAlreadyStoredChangesNothing() {
        // LocalListening wrote it when it was played: the check finds the same Recently played
        synced("x")
        val playedAt = NativeRules.epochMillis("2026-10-01T10:00:00Z")
        library.seed { facts("x-s") { playCount = 1; playDate = playedAt } }
        serverSong("x-s", "x") { addProperty("playCount", 1); addProperty("playDate", "2026-10-01T10:00:00Z") }
        subsonic.recent = listOf(RecentAlbum("x", mark + 1))

        assertEquals(false, check().apply { run() }.playsChanged)
    }

    @Test
    fun aCompleteRatingsPassClearsRatingsTheServerDropped() {
        synced("a", "b")
        library.seed {
            facts("a-s") { rating = 3 }
            facts("b-s") { rating = 2 }
        }
        serverSong("b-s", "b") { addProperty("rating", 4) }
        ratingsDue = true

        assertEquals(ListeningCheck.Outcome.DONE, check().run())

        assertEquals("0", fact("a-s", "rating"))
        assertEquals("4", fact("b-s", "rating"))
        assertEquals(listOf(now), ratingsDoneAt)
    }

    private fun albumRating(id: String) = db.browseDao().album(id)?.rating

    @Test
    fun aCompleteRatingsPassRefreshesAlbumRatingsToo() {
        // Album ratings were read by the full sync only: one set elsewhere later never reached the
        // search's Rated 4+ (emulator pass 2026-10-29)
        synced("a", "b")
        db.syncDao().setAlbumRating("a", 3)
        fake.albums += fake.album("b").apply { addProperty("rating", 4) }
        ratingsDue = true

        assertEquals(ListeningCheck.Outcome.DONE, check().run())

        assertEquals("dropped on the server", 0, albumRating("a"))
        assertEquals(4, albumRating("b"))
        assertTrue(fake.requests("/api/album").all { it.requestUrl!!.queryParameter("has_rating") == "true" })
    }

    @Test
    fun aPartialAlbumRatingsPassClearsNoAlbum() {
        synced("a", "b", "c")
        db.syncDao().setAlbumRating("a", 3)
        fake.albums += fake.album("b").apply { addProperty("rating", 4) }
        fake.albums += fake.album("c").apply { addProperty("rating", 5) }
        ratingsDue = true
        fake.failLater("/api/album", answered = 1, code = 504)

        assertEquals(ListeningCheck.Outcome.PARTIAL, check(ratingsPage = 1).run())

        assertEquals("the first page is kept", 4, albumRating("b"))
        assertEquals("nothing is cleared", 3, albumRating("a"))
        assertTrue(ratingsDoneAt.isEmpty())
    }

    @Test
    fun aFailedAlbumPassStillClearsTheSongRatingsTheCompleteSongPassDropped() {
        synced("a", "b")
        library.seed { facts("a-s") { rating = 3 } }
        serverSong("b-s", "b") { addProperty("rating", 4) }
        db.syncDao().setAlbumRating("a", 3)
        ratingsDue = true
        fake.failLater("/api/album", answered = 0, code = 504)

        assertEquals(ListeningCheck.Outcome.PARTIAL, check().run())

        assertEquals("dropped on the server", "0", fact("a-s", "rating"))
        assertEquals("4", fact("b-s", "rating"))
        assertEquals("no album rating cleared", 3, albumRating("a"))
        assertTrue(ratingsDoneAt.isEmpty())
    }

    @Test
    fun aPartialRatingsPassClearsNothing() {
        synced("a", "b", "c")
        library.seed { facts("a-s") { rating = 3 } }
        serverSong("b-s", "b") { addProperty("rating", 4) }
        serverSong("c-s", "c") { addProperty("rating", 5) }
        ratingsDue = true
        fake.failLater("/api/song", answered = 1, code = 504)

        assertEquals(ListeningCheck.Outcome.PARTIAL, check(ratingsPage = 1).run())

        assertEquals("the first page is kept", "4", fact("b-s", "rating"))
        assertEquals("nothing is cleared", "3", fact("a-s", "rating"))
        assertTrue(ratingsDoneAt.isEmpty())
        assertEquals("the mark covers the plays and loves, which completed", now, listeningMark())
    }

    @Test
    fun ratingsRunOnlyWhenDue() {
        synced("a")
        ratingsDue = false

        check().run()

        assertTrue(fake.requests("/api/song").none { it.requestUrl!!.queryParameter("has_rating") == "true" })
        assertTrue(ratingsDoneAt.isEmpty())
    }

    @Test
    fun songsNotStoredAreSkipped() {
        synced("r1")
        serverSong("r1-s", "r1") { addProperty("playCount", 1) }
        serverSong("r1-new", "r1") { addProperty("playCount", 1) }
        subsonic.recent = listOf(RecentAlbum("r1", mark + 1))

        check().run()

        assertEquals("1", fact("r1-s", "play_count"))
        assertEquals(1, db.query("SELECT COUNT(*) FROM song_facts", null).use { it.moveToFirst(); it.getInt(0) })
        assertEquals(1, db.query("SELECT COUNT(*) FROM song", null).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test
    fun beforeTheFirstSyncTheCheckIsSkipped() {
        assertEquals(ListeningCheck.Outcome.SKIPPED, check().run())
        assertTrue(fake.requests.isEmpty())
    }
}
