package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The native API client: the token, one re-login, redirects, and what each failure means. */
class NativeApiTest {
    private val fake = FakeNavidrome()
    private val store = MemoryTokens()
    private var password = "test"
    private var base: () -> String? = { fake.baseUrl }
    private val api by lazy {
        NativeApi(
            client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane()),
            baseUrl = { base() },
            credentials = { Credentials("test", password) },
            tokens = store,
            subsonicParams = { mapOf("u" to "test", "p" to "secret", "v" to "1.16.1", "c" to "tempo", "f" to "json") },
            serverVersion = { "0.58.0" },
        )
    }

    class MemoryTokens(@Volatile var token: String? = null) : TokenStore {
        override fun get(): String? = token
        override fun set(token: String?) {
            this.token = token
        }
    }

    @After
    fun tearDown() {
        fake.close()
    }

    private fun songs(count: Int) = (1..count).forEach { fake.songs += fake.song("s$it", "a1") }

    private inline fun <reified E : Throwable> failure(block: () -> Unit): E {
        try {
            block()
        } catch (e: Throwable) {
            if (e is E) return e
            throw AssertionError("expected ${E::class.simpleName}, got $e", e)
        }
        fail("expected ${E::class.simpleName}")
        throw AssertionError()
    }

    @Test
    fun requestsCarryTheBearerToken() {
        songs(3)

        val page = api.songs(0, 10)

        assertEquals(3, page.items.size)
        assertEquals(1, fake.requests("/auth/login").size) // no token stored yet: logs in first
        assertEquals("Bearer test-token", fake.requests("/api/song").single().headers["x-nd-authorization"])
    }

    @Test
    fun aRenewedTokenIsKept() {
        songs(1)
        store.token = "test-token"
        fake.beforeAnswer("/api/song") { fake.token = "t2" }

        api.songs(0, 10)
        api.songs(0, 10)

        assertEquals("t2", store.get())
        assertEquals("Bearer t2", fake.requests("/api/song")[1].headers["x-nd-authorization"])
        assertEquals(0, fake.requests("/auth/login").size)
    }

    @Test
    fun aRejectedTokenLogsInOnceAndRetries() {
        songs(2)
        store.token = "test-token"
        fake.expireTokenOnce()

        val page = api.songs(0, 10)

        assertEquals(2, page.items.size)
        assertEquals(1, fake.requests("/auth/login").size)
        assertEquals(2, fake.requests("/api/song").size)
    }

    @Test
    fun aSecondRejectionAsksToSignInAgain() {
        store.token = "test-token"
        fake.rejectTokens = true

        failure<NativeApiException.SignInAgain> { api.songs(0, 10) }

        assertEquals(1, fake.requests("/auth/login").size)
    }

    @Test
    fun aRefusedLoginAsksToSignInAgain() {
        fake.acceptLogin = false

        failure<NativeApiException.SignInAgain> { api.songs(0, 10) }
        fake.failNext("/auth/login", 403)
        failure<NativeApiException.SignInAgain> { api.login() }
    }

    @Test
    fun twoRequestsRejectedTogetherLogInOnce() {
        songs(2)
        store.token = "old" // not one the server issued: both requests are refused
        val bothArrived = CountDownLatch(2)
        val first = AtomicInteger()
        fake.beforeAnswer("/api/song") {
            if (first.incrementAndGet() <= 2) {
                bothArrived.countDown()
                bothArrived.await(5, TimeUnit.SECONDS)
            }
        }
        val pool = Executors.newFixedThreadPool(2)

        val pages = listOf(pool.submit<Int> { api.songs(0, 10).items.size }, pool.submit<Int> { api.songs(0, 10).items.size })

        assertEquals(listOf(2, 2), pages.map { it.get(10, TimeUnit.SECONDS) })
        assertEquals(1, fake.requests("/auth/login").size)
        pool.shutdown()
    }

    @Test
    fun aLoginServerErrorIsRetryable() {
        fake.failNext("/auth/login", 503)
        val e = failure<NativeApiException.Retryable> { api.songs(0, 10) }
        fake.failNext("/auth/login", 429)
        failure<NativeApiException.Retryable> { api.login() }

        assertFalse(e is NativeApiException.TimedOut)
    }

    @Test
    fun aPasswordWithQuotesAndBackslashesSurvives() {
        password = "a\"b\\c"

        api.login()

        val body = fake.requests("/auth/login").single().body!!.utf8()
        assertEquals("a\"b\\c", JsonParser.parseString(body).asJsonObject["password"].asString)
        assertEquals("test", JsonParser.parseString(body).asJsonObject["username"].asString)
        assertEquals("test-token", store.get())
    }

    @Test
    fun aRedirectToAnotherHostIsNotFollowed() {
        songs(1)
        store.token = "test-token"
        fake.redirectNext("/api/song", 307, "http://elsewhere.example/api/song")

        val e = failure<NativeApiException.ResponseChanged> { api.songs(0, 10) }

        assertTrue(e.message!!, e.message!!.contains("elsewhere.example"))
        assertEquals(1, fake.requests("/api/song").size)
    }

    @Test
    fun aRedirectOnTheSameHostIsFollowed() {
        songs(1)
        store.token = "test-token"
        fake.redirectNext("/api/song", 308, fake.baseUrl + "/moved/api/song?_start=0&_end=10")
        fake.redirectNext("/moved/api/song", 308, fake.baseUrl + "/api/song?_start=0&_end=10")

        val page = api.songs(0, 10)

        assertEquals(1, page.items.size)
        assertEquals("Bearer test-token", fake.requests("/moved/api/song").single().headers["x-nd-authorization"])
        assertEquals(2, fake.requests("/api/song").size)
    }

    // NET-10: a same-host redirect from https to http was followed, with the login's password
    @Test
    fun aRedirectMayMoveToHttpsButNotBackToHttp() {
        fun url(text: String) = okhttp3.HttpUrl.Companion.run { text.toHttpUrl() }
        assertTrue(NativeApi.keepsTheScheme(url("http://music.example/a"), url("https://music.example/a")))
        assertTrue(NativeApi.keepsTheScheme(url("https://music.example/a"), url("https://music.example/b")))
        assertTrue(NativeApi.keepsTheScheme(url("http://music.example/a"), url("http://music.example/b")))
        assertEquals(false, NativeApi.keepsTheScheme(url("https://music.example/a"), url("http://music.example/a")))
    }

    @Test
    fun aRedirectLoopStopsAfterThree() {
        store.token = "test-token"
        repeat(5) { fake.redirectNext("/api/song", 307, fake.baseUrl + "/api/song?_start=0&_end=10") }

        failure<NativeApiException.ResponseChanged> { api.songs(0, 10) }

        assertEquals(4, fake.requests("/api/song").size) // the request and three redirects
    }

    @Test
    fun aConnectionLostMidPageIsRetried() {
        songs(40)
        store.token = "test-token"
        fake.disconnectMidBodyNext("/api/song")

        val e = failure<NativeApiException.Retryable> { api.songs(0, 40) }

        assertFalse(e is NativeApiException.TimedOut)
    }

    @Test
    fun aServerErrorIsRetryableAndATimeoutIsTimedOut() {
        store.token = "test-token"
        fake.failNext("/api/song", 503)
        val e = failure<NativeApiException.Retryable> { api.songs(0, 10) }
        assertFalse(e is NativeApiException.TimedOut)

        fake.failNext("/api/song", 504)
        failure<NativeApiException.TimedOut> { api.songs(0, 10) }
    }

    @Test
    fun anUnexpectedStatusCarriesTheServerVersion() {
        store.token = "test-token"
        fake.failNext("/api/album", 418)

        val e = failure<NativeApiException.ResponseChanged> { api.albums(0, 10) }

        assertEquals("0.58.0", e.serverVersion)
    }

    @Test
    fun aPageThatDoesNotParseCarriesTheServerVersion() {
        songs(5)
        store.token = "test-token"
        fake.cutOffNext("/api/song")

        val e = failure<NativeApiException.ResponseChanged> { api.songs(0, 10) }

        assertEquals("0.58.0", e.serverVersion)
    }

    @Test
    fun aListingWithoutItsTotalIsAChangedResponse() {
        songs(1)
        store.token = "test-token"
        fake.noTotalNext("/api/song")

        failure<NativeApiException.ResponseChanged> { api.songs(0, 10) }
    }

    @Test
    fun repeatedIdsAreSentAsRepeatedParameters() {
        fake.albums += listOf(fake.album("a"), fake.album("b"), fake.album("c"))
        fake.artists += listOf(fake.artist("r1"), fake.artist("r2"))
        fake.songs += listOf(fake.song("s1", "a"), fake.song("s2", "c"))

        assertEquals(listOf("a", "b"), api.albums(0, 100, ids = listOf("a", "b")).items.map { it.row.id })
        assertEquals(listOf("r2"), api.albumArtists(0, 100, ids = listOf("r2")).items.map { it.row.id })
        assertEquals(listOf("s2"), api.songs(0, 100, albumIds = listOf("c")).items.map { it.row.id })
        assertEquals(listOf("s1", "s2"), api.songs(0, 2, ids = listOf("s2", "s1")).items.map { it.row.id }.sorted())

        val url = fake.requests("/api/album").single().url
        assertEquals(listOf("a", "b"), url.queryParameterValues("id"))
        assertEquals("albumartist", fake.requests("/api/artist").single().url.queryParameter("role"))
        val songRequests = fake.requests("/api/song").map { it.url }
        assertEquals(listOf("c"), songRequests[0].queryParameterValues("album_id"))
        assertEquals(listOf("s2", "s1"), songRequests[1].queryParameterValues("id"))
    }

    @Test
    fun albumsCanBeListedNewestImportFirst() {
        fake.albums += listOf(fake.album("old", importedAt = "2026-01-01T00:00:00Z"), fake.album("new", importedAt = "2026-10-01T00:00:00Z"))

        val page = api.albums(0, 10, byImportedAt = true)

        assertEquals(listOf("new", "old"), page.items.map { it.row.id })
        assertEquals(2, page.total)
    }

    @Test
    fun genresComeInOneRequest() {
        fake.genres += listOf(fake.genre("g1", "Rock"), fake.genre("g2", "Jazz"))

        val page = api.genres()

        assertEquals(listOf("Rock", "Jazz"), page.items.map { it.row.name })
        assertEquals(null, fake.requests("/api/genre").single().url.queryParameter("_end"))
    }

    @Test
    fun aServerAddressWithAPathAndATrailingSlashReachesTheApi() {
        fake.pathPrefix = "/nd/"
        songs(1)
        base = { fake.baseUrl + "/" }

        assertEquals(1, api.songs(0, 10).items.size)
        assertEquals("/nd/api/song", fake.requests.last().url.encodedPath)
        assertEquals("/nd/auth/login", fake.requests.first().url.encodedPath)
    }

    @Test
    fun scanStatusReadsLastScan() {
        fake.lastScan = "2026-10-12T08:00:00Z"
        fake.scanning = true

        val state = api.scanStatus()

        assertEquals("2026-10-12T08:00:00Z", state.lastScan)
        assertTrue(state.scanning)
        assertEquals("test", fake.requests("/rest/getScanStatus").single().url.queryParameter("u"))
    }

    @Test
    fun musicFoldersBecomeLibraryRows() {
        fake.musicFolders = listOf(1 to "Music", 2 to "Audiobooks")

        assertEquals(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Audiobooks")), api.musicFolders())
    }

    @Test
    fun failureTextNeverCarriesTheCredentials() {
        fake.failNext("/rest/getScanStatus", 418)

        val e = failure<NativeApiException.ResponseChanged> { api.scanStatus() }

        assertFalse(e.message!!, e.message!!.contains("secret"))
    }

    @Test
    fun artistDataSendsChangedSinceOnlyWhenGiven() {
        fake.artistData += fake.artistData("ar1", changedAt = "2026-10-23T10:00:00Z")
        fake.artistData += fake.artistData("ar2", changedAt = "2026-10-23T12:00:00Z")

        val all = api.artistData(0, 2000)
        val changed = api.artistData(0, 2000, changedSince = "2026-10-23T11:00:00.000Z")

        assertEquals(listOf("ar1", "ar2"), all.items.map { it.artistId })
        assertEquals(listOf("ar2"), changed.items.map { it.artistId })
        assertEquals(1, changed.total)
        val (first, second) = fake.requests("/api/artistdata").map { it.url }
        assertEquals(null, first.queryParameter("changedSince"))
        assertEquals("2000", first.queryParameter("_end"))
        assertEquals("2026-10-23T11:00:00.000Z", second.queryParameter("changedSince"))
    }

    @Test
    fun aServerWithoutTheArtistDataListingSaysSo() {
        fake.artistDataListed = false

        failure<NativeApiException.NotSupported> { api.artistData(0, 2000) }
    }

    // ---- AudioMuse (spec 2026-11-09 §4.2–4.4) ------------------------------------------------

    @Test
    fun scanStatusReadsImport() {
        fake.importing = true
        fake.lastImport = "2026-11-09T10:00:00.123Z"

        val s = api.scanStatus()

        assertTrue(s.importing)
        assertEquals("2026-11-09T10:00:00.123Z", s.lastImport)
        assertTrue(s.busy)
    }

    @Test
    fun scanStatusWithoutImportFieldsIsNeverImporting() {
        val s = api.scanStatus() // fake.lastImport null: both fields absent, as an older server

        assertFalse(s.importing)
        assertNull(s.lastImport)
        assertFalse(s.busy)
    }

    @Test
    fun songTagsListingParsesAndSendsChangedSince() {
        fake.songTags += fake.songTags("s1", listOf("Happy", "Calm"), "Female", 120, "2026-11-09T10:00:00.123Z")
        fake.songTags += fake.songTags("s2", emptyList(), null, null, "2026-11-09T10:00:00.123Z")

        val page = api.songTags(0, 10, "2026-11-09T10:00:00.124Z")

        assertEquals("2026-11-09T10:00:00.124Z", fake.requests("/api/songtags").single().url.queryParameter("changedSince"))
        assertEquals(0, page.items.size) // "at or after": both rows are 1 ms before
        val all = api.songTags(0, 10)
        assertEquals(null, fake.requests("/api/songtags")[1].url.queryParameter("changedSince"))
        assertEquals(listOf("s1", "s2"), all.items.map { it.id })
        assertEquals(listOf("Happy", "Calm"), all.items[0].moods)
        assertEquals("Female", all.items[0].vocals)
        assertEquals(120, all.items[0].bpm)
        assertEquals(NativeRules.epochMillis("2026-11-09T10:00:00.123Z"), all.items[0].changedAt)
        assertEquals(emptyList<String>(), all.items[1].moods)
        assertNull(all.items[1].vocals)
        assertNull(all.items[1].bpm)
    }

    @Test
    fun soundsLikeAndSameAudioListingsParse() {
        fake.artistSoundsLike += fake.soundsLike("ar1", listOf("ar3", "ar2"), "2026-11-09T10:00:00.123Z")
        fake.artistSoundsLike += fake.soundsLike("ar2", emptyList(), "2026-11-09T10:00:00.123Z")
        fake.albumSoundsLike += fake.soundsLike("a1", listOf("a9", "a4"), "2026-11-09T10:00:00.123Z")
        fake.songSameAudio += fake.sameAudio("s1", listOf("s7", "s3"), "2026-11-09T10:00:00.123Z")
        fake.songSameAudio += fake.sameAudio("s2", emptyList(), "2026-11-09T10:00:00.123Z")

        val artists = api.artistSoundsLike(0, 10).items
        val albums = api.albumSoundsLike(0, 10).items
        val same = api.songSameAudio(0, 10, "2026-11-09T10:00:00.000Z")

        assertEquals(listOf("ar1", "ar2"), artists.map { it.id })
        assertEquals(listOf("ar3", "ar2"), artists[0].soundsLike) // the server's rank, not sorted
        assertEquals(emptyList<String>(), artists[1].soundsLike) // a tombstone
        assertEquals(listOf("a9", "a4"), albums.single().soundsLike)
        assertEquals(NativeRules.epochMillis("2026-11-09T10:00:00.123Z"), albums.single().changedAt)
        assertEquals(listOf("s7", "s3"), same.items[0].sameAudio)
        assertEquals(emptyList<String>(), same.items[1].sameAudio)
        assertEquals(2, same.total)
        assertEquals("2026-11-09T10:00:00.000Z", fake.requests("/api/songsameaudio").single().url.queryParameter("changedSince"))
    }

    @Test
    fun missingListingIsNotSupported() {
        fake.unlisted += "/api/songsameaudio"
        fake.unlisted += "/api/songtags"
        fake.unlisted += "/api/artistsoundslike"
        fake.unlisted += "/api/albumsoundslike"

        failure<NativeApiException.NotSupported> { api.songSameAudio(0, 10) }
        failure<NativeApiException.NotSupported> { api.songTags(0, 10) }
        failure<NativeApiException.NotSupported> { api.artistSoundsLike(0, 10) }
        failure<NativeApiException.NotSupported> { api.albumSoundsLike(0, 10) }
    }

    @Test
    fun songReadsVocalsTag() {
        fake.albums += fake.album("a1")
        fake.songs += fake.song("s1", "a1", moods = listOf("Happy"), vocals = "Male")
        fake.songs += fake.song("s2", "a1")

        val items = api.songs(0, 10).items

        assertEquals(listOf("Male"), items[0].facts.vocals)
        assertEquals(listOf("Happy"), items[0].facts.moods)
        assertEquals(listOf("album"), items[0].facts.releaseTypes) // the template's other tags still read
        assertEquals(emptyList<String>(), items[1].facts.vocals)
    }

    @Test
    fun theGenreTreeIsRead() {
        fake.genreTree = fake.genreTree("2026-11-22T13:04:53.481Z", Triple("Jazz", null, false), Triple("Bebop", "Jazz", false))

        val tree = api.audioGenreTree()

        assertEquals(listOf("Jazz", "Bebop"), tree.nodes.map { it.name })
        assertEquals(NativeRules.epochMillis("2026-11-22T13:04:53.481Z"), tree.changedAt)
    }

    @Test
    fun audioGenreTreeNotFoundIsUnsupported() {
        failure<NativeApiException.NotSupported> { api.audioGenreTree() }
    }
}
