package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.subsonic.api.sonic.SonicService
import com.cappielloantonio.tempo.util.NetworkUtil
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.CookieJar
import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mockStatic
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class SubsonicHttpClientTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val base by lazy { SubsonicHttpClient.build() }

    @Test
    fun clientsShareOneConnectionPool() {
        assertSame(SubsonicHttpClient.derive(base).connectionPool, SubsonicHttpClient.derive(base).connectionPool)
    }

    @Test
    fun theApiKeepsNoHttpCache() {
        // NET-6: Navidrome's API answers carry no freshness, so the 10 MB cache held nothing
        assertNull(base.cache)
    }

    @Test
    fun eachClientKeepsItsOwnDispatcher() {
        assertNotSame(SubsonicHttpClient.derive(base).dispatcher, SubsonicHttpClient.derive(base).dispatcher)
    }

    @Test
    fun coversAndStreamsShareTheApiConnectionPool() {
        val connections = SubsonicHttpClient.connections()
        val api = SubsonicHttpClient.derive(SubsonicHttpClient.build(connections))

        assertSame(api.connectionPool, SubsonicHttpClient.images(connections).connectionPool)
        assertSame(api.connectionPool, SubsonicHttpClient.media(connections).connectionPool)
    }

    @Test
    fun everyClientGoesThroughTheConnectionGate() {
        val connections = SubsonicHttpClient.connections()
        val gate = connections.interceptors.single()
        val networkGate = connections.networkInterceptors.single()

        for (client in listOf(
            SubsonicHttpClient.build(connections),
            SubsonicHttpClient.images(connections),
        )) {
            // First, so a call waits before the API's logging and the offline check handle it
            assertSame(gate, client.interceptors.first())
            assertSame(networkGate, client.networkInterceptors.single())
        }
    }

    @Test
    fun streamsStayOnHttp1AndOffTheGate() {
        val media = SubsonicHttpClient.media(SubsonicHttpClient.connections())

        // HTTP/2 would let the server run up to 16 MB ahead of the player, thrown away on a skip
        assertEquals(listOf(Protocol.HTTP_1_1), media.protocols)
        // Its HTTP/1.1 connections would otherwise turn the gate off for the API
        assertTrue(media.interceptors.isEmpty())
        assertTrue(media.networkInterceptors.isEmpty())
    }

    @Test
    fun coversKeepTheirShortTimeoutsAndNoApiInterceptors() {
        val lane = BackgroundLane()
        val connections = SubsonicHttpClient.connections()
        val images = SubsonicHttpClient.images(connections, lane)

        assertEquals(2500, images.connectTimeoutMillis)
        assertEquals(2500, images.readTimeoutMillis)
        assertEquals(0, images.callTimeoutMillis)
        // The gate and the lane's foreground count only: no logging, offline check or retry
        assertEquals(listOf(connections.interceptors.single(), lane.foregroundInterceptor), images.interceptors)
        assertNull(images.cache)
    }

    @Test
    fun artistPhotosWaitLongerForTheServerOnTheCoversConnections() {
        val images = SubsonicHttpClient.images(SubsonicHttpClient.connections())
        val photos = SubsonicHttpClient.artistPhotos(images)

        assertEquals(10_000, photos.readTimeoutMillis)
        // And to connect (NET-11): the patient retry gave up on a slow handshake as the first try did
        assertEquals(10_000, photos.connectTimeoutMillis)
        assertSame(images.connectionPool, photos.connectionPool)
        assertEquals(images.interceptors, photos.interceptors)
        // Their own queue: the slow ones wait there, a few at a time
        assertNotSame(images.dispatcher, photos.dispatcher)
        assertEquals(SubsonicHttpClient.ARTIST_PHOTOS_AT_ONCE, photos.dispatcher.maxRequestsPerHost)
    }

    @Test
    fun streamsHaveNoCallTimeoutAndKeepCookies() {
        val media = SubsonicHttpClient.media(SubsonicHttpClient.connections())

        // A stream is read for as long as the song plays; the API's two-minute limit would cut it
        assertEquals(0, media.callTimeoutMillis)
        assertEquals(8000, media.connectTimeoutMillis)
        assertEquals(8000, media.readTimeoutMillis)
        assertNotSame(CookieJar.NO_COOKIES, media.cookieJar)
        assertNull(media.cache)
    }

    @Test
    fun apiClientsSendUpToSixteenRequestsAtOnceToAServer() {
        // OkHttp's default of five held back Home's start-up requests, though they share one HTTP/2
        // connection
        assertEquals(16, SubsonicHttpClient.derive(base).dispatcher.maxRequestsPerHost)
    }

    @Test
    fun apiRequestsAndCoversHoldBackTheBackgroundLane() {
        val lane = BackgroundLane()
        val connections = SubsonicHttpClient.connections()

        assertTrue(SubsonicHttpClient.derive(SubsonicHttpClient.build(connections, lane)).interceptors.contains(lane.foregroundInterceptor))
        assertTrue(SubsonicHttpClient.images(connections, lane).interceptors.contains(lane.foregroundInterceptor))
    }

    @Test
    fun backgroundRequestsWaitInTheLaneBeforeTheConnectionGate() {
        val lane = BackgroundLane()
        val connections = SubsonicHttpClient.connections()
        val api = SubsonicHttpClient.build(connections, lane)

        val background = SubsonicHttpClient.background(api, lane)

        // Before the gate: waiting while holding it would hold up every foreground request too
        assertSame(lane.backgroundInterceptor, background.interceptors.first())
        assertSame(connections.interceptors.single(), background.interceptors[1])
        assertFalse(background.interceptors.contains(lane.foregroundInterceptor))
        assertSame(lane.dispatcher, background.dispatcher)
        assertSame(api.connectionPool, background.connectionPool)
        assertEquals(api.readTimeoutMillis, background.readTimeoutMillis)
    }

    @Test
    fun clientsKeepTheBaseInterceptorsAndTimeouts() {
        val client = SubsonicHttpClient.derive(base)

        assertEquals(base.interceptors, client.interceptors)
        assertEquals(base.readTimeoutMillis, client.readTimeoutMillis)
        assertEquals(base.callTimeoutMillis, client.callTimeoutMillis)
    }

    @Test
    fun theNativeClientLogsNothing() {
        // A logging interceptor at BODY would buffer a whole 17 MB page, and log the token
        val native = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane())

        assertFalse(native.interceptors.any { it is okhttp3.logging.HttpLoggingInterceptor })
        assertFalse(native.networkInterceptors.any { it is okhttp3.logging.HttpLoggingInterceptor })
        assertNull(native.cache)
    }

    @Test
    fun nativeRequestsWaitInTheBackgroundLane() {
        val lane = BackgroundLane()
        val connections = SubsonicHttpClient.connections()

        val native = SubsonicHttpClient.nativeClient(connections, lane)

        assertSame(lane.backgroundInterceptor, native.interceptors.first())
        assertSame(connections.connectionPool, native.connectionPool)
    }

    @Test
    fun theSyncsPagesTravelOnAConnectionOfTheirOwn() {
        // PERF-5: on the API's HTTP/2 connection a 546 KB playlist waited 20 s behind a Full Scan's pages
        val connections = SubsonicHttpClient.connections()
        val native = SubsonicHttpClient.nativeClient(connections, BackgroundLane())

        assertEquals(listOf(Protocol.HTTP_1_1), native.protocols)
        // Its HTTP/1.1 connections would otherwise turn the gate off for the API
        assertFalse(native.interceptors.contains(connections.interceptors.single()))
        assertTrue(native.networkInterceptors.isEmpty())
    }

    @Test
    fun theNativeClientFollowsNoRedirectsAndWaitsLongerThanTheProxy() {
        val native = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane())

        // OkHttp would carry the token header to another host, and resend the password on a 307
        assertFalse(native.followRedirects)
        assertFalse(native.followSslRedirects)
        assertEquals(75_000, native.readTimeoutMillis) // nginx gives up at 60 s
        assertEquals(20_000, native.connectTimeoutMillis)
        assertEquals(0, native.callTimeoutMillis)
    }

    @Test
    fun smartPlaylistRequestsDontWaitInTheBackgroundLane() {
        // Someone is waiting on them (a Save, the Library section): not up to 3 s behind browsing
        val connections = SubsonicHttpClient.connections()

        val ui = SubsonicHttpClient.nativeUiClient(connections)

        assertEquals(connections.interceptors, ui.interceptors)
        assertSame(connections.connectionPool, ui.connectionPool)
        assertFalse(ui.followRedirects)
        assertFalse(ui.followSslRedirects)
        assertEquals(30_000, ui.readTimeoutMillis)
    }

    // ---- AudioMuse's prompt on the wire (plan 5): FakeSubsonic skips Retrofit and OkHttp ----

    /** The real client's offline check reads the app's network state: online here. */
    private fun online(block: () -> Unit) = mockStatic(NetworkUtil::class.java).use { network ->
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
        block()
    }

    private fun promptService(server: MockWebServer, callTimeoutMs: Long): SonicService {
        val client = SubsonicHttpClient.build().newBuilder().callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS).build()
        return Retrofit.Builder()
            .baseUrl(server.url("/rest/"))
            .addConverterFactory(GsonConverterFactory.create())
            .callFactory(SubsonicHttpClient.withParams(mapOf("u" to "anna", "f" to "json"), client))
            .build()
            .create(SonicService::class.java)
    }

    private fun ok() = MockResponse.Builder().body("""{"subsonic-response":{"status":"ok","name":"Drive","sonicMatch":[]}}""")

    @Test
    fun thePromptOutlivesTheClientsCallTimeout() {
        online { MockWebServer().use { server ->
            server.start()
            server.enqueue(ok().headersDelay(2, TimeUnit.SECONDS).build())
            val call = promptService(server, 1_000).createPromptPlaylist("drive", 200)
            // What SonicRepository.prompt does, scaled down: the call's own deadline past the client's
            call.timeout().timeout(5, TimeUnit.SECONDS)
            assertEquals("Drive", call.execute().body()!!.subsonicResponse.name)

            // Without it, the client's own deadline ends the wait first
            server.enqueue(ok().headersDelay(2, TimeUnit.SECONDS).build())
            try {
                promptService(server, 1_000).createPromptPlaylist("drive", 200).execute()
                fail("answered past the client's call timeout")
            } catch (e: java.io.InterruptedIOException) {
                // Timed out at 1 s
            }
        } }
    }

    @Test
    fun thePromptReachesTheServerUnchanged() {
        online { MockWebServer().use { server ->
            server.start()
            val service = promptService(server, 10_000)
            for (prompt in listOf("rock & roll #1 \uD83C\uDFB8", "ήρεμη μουσική")) {
                server.enqueue(ok().build())
                service.createPromptPlaylist(prompt, 200).execute()
                val url = server.takeRequest().url
                assertEquals(prompt, url.queryParameter("prompt"))
                assertEquals("200", url.queryParameter("count"))
                assertEquals("anna", url.queryParameter("u"))
            }
        } }
    }

    @Test
    fun thePromptIsNeverRetried() {
        // Each try is an LLM run: a busy answer isn't sent again
        assertFalse(ApiRetry.isRead("createPromptPlaylist"))
        online { MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(502).build())
            server.enqueue(ok().build())
            promptService(server, 10_000).createPromptPlaylist("drive", 200).execute()
            assertEquals(1, server.requestCount)
        } }
    }
}
