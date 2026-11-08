package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.subsonic.api.InFolder
import android.content.Context
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.util.Preferences
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.ExperimentalOkHttpApi
import okhttp3.HttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import retrofit2.Call
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * What each API wrapper actually sends: the request goes through the app's own Retrofit and OkHttp
 * set-up to a local server, which records the path and query. Covers the credentials on every
 * request, the server address, the chosen music library, and the parameters of each call.
 */
@OptIn(ExperimentalOkHttpApi::class)
class SubsonicRequestsTest {
    private val server = MockWebServer()
    private lateinit var app: MockedStatic<App>
    private lateinit var network: MockedStatic<NetworkUtil>
    private lateinit var store: FakePreferences

    @Before
    fun setUp() {
        server.start()
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        // The shared OkHttp client keeps its HTTP cache here for the whole test run
        val context = mock(Context::class.java)
        `when`(context.cacheDir).thenReturn(File(System.getProperty("java.io.tmpdir"), "tempo-test-http-cache"))
        app.`when`<Context> { App.getContext() }.thenReturn(context)
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
    }

    @After
    fun tearDown() {
        network.close()
        app.close()
        server.close()
    }

    private fun subsonic(
        path: String = "",
        password: String = "sesame",
    ) = Subsonic(SubsonicPreferences().apply {
        // As typed on the login screen: "http://host:port", or with the path the server is behind
        serverUrl = if (path.isEmpty()) server.url("/").toString().removeSuffix("/") else server.url(path).toString()
        username = "anna"
        setAuthentication(password, null, null)
    })

    /** Sends the request built by [build] and answers it; returns the address the server saw. */
    private fun sent(subsonic: Subsonic = subsonic(), build: (Subsonic) -> Call<ApiResponse>): HttpUrl {
        server.enqueue(MockResponse(body = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""))
        build(subsonic).execute()
        return server.takeRequest(5, TimeUnit.SECONDS)!!.requestUrl!!
    }

    private fun HttpUrl.params(): Map<String, List<String>> =
        queryParameterNames.associateWith { queryParameterValues(it).map { value -> value!! } }

    private fun assertQuery(url: HttpUrl, expected: Map<String, Any>) {
        val query = url.params()
        for ((name, value) in expected) {
            val want = if (value is List<*>) value.map { it.toString() } else listOf(value.toString())
            assertEquals("$name in $url", want, query[name])
        }
    }

    // ---- Every request -------------------------------------------------------------------------

    @Test
    fun everyRequestCarriesTheUserATokenAndTheClient() {
        val url = sent { it.systemClient.ping() }

        assertEquals("/rest/ping", url.encodedPath)
        assertQuery(url, mapOf("u" to "anna", "v" to "1.15.0", "c" to "Tempo", "f" to "json"))
        assertEquals(32, url.queryParameter("t")!!.length)
        assertEquals(false, url.queryParameter("s").isNullOrEmpty())
        assertNull("the password itself isn't sent", url.queryParameter("p"))
    }

    @Test
    fun theCredentialsComeAheadOfTheRequestsOwnParameters() {
        // NET-1: the call factory adds them, where Retrofit's parameter map used to put them first
        val url = sent { it.browsingClient.getSimilarSongs2("song 1", 7) }

        val names = (0 until url.querySize).map { url.queryParameterName(it) }
        assertEquals(setOf("u", "s", "t", "v", "c", "f"), names.take(6).toSet())
        assertEquals(listOf("id", "count"), names.drop(6))
        assertQuery(url, mapOf("id" to "song 1", "count" to 7))
    }

    @Test
    fun aSignedOutClientsRequestFailsWhereItIsSentNotWhereItIsBuilt() {
        // Logging out makes a client from cleared preferences ("null/rest/"): Retrofit threw building
        // it, on whatever thread asked, such as a starred load resent by the switch
        val signedOut = Subsonic(SubsonicPreferences())

        val call = signedOut.systemClient.ping()

        assertEquals("signed-out.invalid", call.request().url.host)
    }

    @Test
    fun aSubsonicBuildsEachServiceOnceAndItsParametersAreReadOnly() {
        val subsonic = subsonic()

        assertSame(subsonic.browsingClient, subsonic.browsingClient)
        assertSame(subsonic.params, subsonic.params)
        assertTrue(runCatching { subsonic.params["u"] = "someone else" }.isFailure)
    }

    @Test
    fun aServerBehindAPathGetsItsRequestsThere() {
        assertEquals("/navidrome/rest/ping", sent(subsonic("/navidrome")) { it.systemClient.ping() }.encodedPath)
        assertEquals("/navidrome/rest/ping", sent(subsonic("/navidrome/")) { it.systemClient.ping() }.encodedPath)
    }

    // ---- The chosen music library --------------------------------------------------------------

    private val libraryScoped: List<Pair<String, (Subsonic) -> Call<ApiResponse>>> = listOf(
        "getAlbumList2" to { s -> InFolder.getAlbumList2(s.albumSongListClient, "newest", 20, 0, null, null) },
        "getRandomSongs" to { s -> InFolder.getRandomSongs(s.albumSongListClient, 50, null, null) },
        "getRandomSongs with genre" to { s -> InFolder.getRandomSongs(s.albumSongListClient, 50, null, null, "Jazz") },
        "getSongsByGenre" to { s -> InFolder.getSongsByGenre(s.albumSongListClient, "Jazz", 100, 0) },
        "getArtists" to { s -> InFolder.getArtists(s.browsingClient) },
        "search3" to { s -> InFolder.search3(s.searchingClient, "abc", 10, 5, 3) },
    )

    @Test
    fun libraryWideRequestsStayInTheChosenLibrary() {
        Preferences.setServerId("srv-1")
        Preferences.setActiveMusicFolderId("mf-2")

        for ((name, build) in libraryScoped) {
            assertEquals(name, "mf-2", sent(build = build).queryParameter("musicFolderId"))
        }
    }

    @Test
    fun withEveryLibraryChosenNoLibraryIsSent() {
        Preferences.setServerId("srv-1")
        Preferences.setActiveMusicFolderId(null)

        for ((name, build) in libraryScoped) {
            assertNull(name, sent(build = build).queryParameter("musicFolderId"))
        }
    }

    // ---- Each call's parameters ----------------------------------------------------------------

    @Test
    fun albumAndSongListsSendTheirRangeAndPage() {
        assertQuery(sent { InFolder.getAlbumList2(it.albumSongListClient, "byYear", 20, 40, 2020, 2021) },
            mapOf("type" to "byYear", "size" to 20, "offset" to 40, "fromYear" to 2020, "toYear" to 2021))

        val newest = sent { InFolder.getAlbumList2(it.albumSongListClient, "newest", 10, 0, null, null) }
        assertNull("no year range when there is none", newest.queryParameter("fromYear"))
        assertNull(newest.queryParameter("toYear"))

        assertQuery(sent { InFolder.getRandomSongs(it.albumSongListClient, 50, 1990, 1999, "Jazz") },
            mapOf("size" to 50, "fromYear" to 1990, "toYear" to 1999, "genre" to "Jazz"))
    }

    @Test
    fun aGenreNameIsSentAsItIs() {
        val url = sent { InFolder.getSongsByGenre(it.albumSongListClient, "Hip-Hop & Rap / R&B", 100, 200) }

        assertEquals("/rest/getSongsByGenre", url.encodedPath)
        assertQuery(url, mapOf("genre" to "Hip-Hop & Rap / R&B", "count" to 100, "offset" to 200))
    }

    @Test
    fun browsingSendsIdsAndCounts() {
        assertQuery(sent { it.browsingClient.getIndexes("mf-1", 1_700_000_000_000L) },
            mapOf("musicFolderId" to "mf-1", "ifModifiedSince" to 1_700_000_000_000L))
        assertQuery(sent { it.browsingClient.getSimilarSongs2("ar-1", 25) }, mapOf("id" to "ar-1", "count" to 25))
        assertQuery(sent { it.browsingClient.getTopSongs("Nina Simone", 20) }, mapOf("artist" to "Nina Simone", "count" to 20))
        assertEquals("/rest/getAlbum", sent { it.browsingClient.getAlbum("al-1") }.also {
            assertEquals("al-1", it.queryParameter("id"))
        }.encodedPath)
    }

    @Test
    fun searchSendsTheQueryAndHowManyOfEach() {
        assertQuery(sent { InFolder.search3(it.searchingClient, "abc def", 10, 5, 3) },
            mapOf("query" to "abc def", "songCount" to 10, "albumCount" to 5, "artistCount" to 3))
    }

    @Test
    fun starringSendsOnlyTheKindOfItemStarred() {
        val song = sent { it.mediaAnnotationClient.star("s1", null, null) }
        assertEquals("/rest/star", song.encodedPath)
        assertEquals("s1", song.queryParameter("id"))
        assertNull(song.queryParameter("albumId"))
        assertNull(song.queryParameter("artistId"))

        val album = sent { it.mediaAnnotationClient.unstar(null, "al-1", null) }
        assertEquals("/rest/unstar", album.encodedPath)
        assertNull(album.queryParameter("id"))
        assertEquals("al-1", album.queryParameter("albumId"))
    }

    @Test
    fun ratingsAndScrobblesSendTheirValues() {
        assertQuery(sent { it.mediaAnnotationClient.setRating("s1", 4) }, mapOf("id" to "s1", "rating" to 4))
        // "Now playing" is a scrobble with submission=false
        assertQuery(sent { it.mediaAnnotationClient.scrobble("s1", false) }, mapOf("id" to "s1", "submission" to false))
    }

    @Test
    fun playlistsSendEverySongOnItsOwn() {
        val created = sent { it.playlistClient.createPlaylist(null, "Road trip", arrayListOf("s1", "s2", "s3")) }
        assertQuery(created, mapOf("name" to "Road trip", "songId" to listOf("s1", "s2", "s3")))
        assertNull(created.queryParameter("playlistId"))

        assertQuery(sent { it.playlistClient.updatePlaylist("pl-1", null, true, arrayListOf("s4"), arrayListOf(0, 2)) },
            mapOf("playlistId" to "pl-1", "public" to true, "songIdToAdd" to listOf("s4"), "songIndexToRemove" to listOf(0, 2)))
    }

    @Test
    fun theSavedQueueSendsEverySongAndThePositionInAFormNotTheAddress() {
        // v1 review NET-4: up to 5,000 ids in the address went over a proxy's 8 KB header limit
        server.enqueue(MockResponse(body = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""))
        subsonic().bookmarksClient.savePlayQueue(listOf("s1", "s2", "s1"), "s2", 12_345L).execute()
        val request = server.takeRequest(5, TimeUnit.SECONDS)!!

        assertEquals("POST", request.method)
        assertEquals("/rest/savePlayQueue", request.requestUrl!!.encodedPath)
        assertNull(request.requestUrl!!.queryParameter("id"))
        // The credentials stay in the address
        assertEquals("anna", request.requestUrl!!.queryParameter("u"))
        assertEquals("id=s1&id=s2&id=s1&current=s2&position=12345", request.body.readUtf8())
    }

    @Test
    fun sharesSendTheirFields() {
        assertQuery(sent { it.sharingClient.createShare("s1", "For you", 1_800_000_000_000L) },
            mapOf("id" to "s1", "description" to "For you", "expires" to 1_800_000_000_000L))
    }

    @Test
    fun streamsSendTheirOptions() {
        val stream = sent { it.mediaRetrievalClient.stream("s1", 320, "opus") }
        assertEquals("/rest/stream", stream.encodedPath)
        assertQuery(stream, mapOf("id" to "s1", "maxBitRate" to 320, "format" to "opus"))
    }
}
