package com.cappielloantonio.tempo.subsonic

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.ExperimentalOkHttpApi
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** One more try for an API read that met a busy server; none for anything else (code health NET-6). */
@OptIn(ExperimentalOkHttpApi::class)
class ApiRetryTest {
    private val server = MockWebServer()
    private var offline = false
    private val client by lazy { OkHttpClient.Builder().addInterceptor(ApiRetry(pauseMs = 0, offline = { offline })).build() }

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    private fun get(endpoint: String) = client.newCall(Request.Builder().url(server.url("/rest/$endpoint?u=anna&id=1")).build()).execute()

    @Test
    fun aReadThatMetABusyServerIsAskedOnceMore() {
        for (busy in listOf(502, 503, 504)) {
            server.enqueue(MockResponse(code = busy))
            server.enqueue(MockResponse(body = "ok"))

            get("getAlbum").use { assertEquals(200, it.code) }
        }
        assertEquals(6, server.requestCount)
    }

    @Test
    fun onlyOnce() {
        server.enqueue(MockResponse(code = 503))
        server.enqueue(MockResponse(code = 503))

        get("search3").use { assertEquals(503, it.code) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aChangeIsNeverSentTwice() {
        // Every Subsonic call is a GET: a scrobble or a playlist edit sent again counts again
        for (endpoint in listOf("scrobble", "updatePlaylist", "createPlaylist", "star")) {
            server.enqueue(MockResponse(code = 503))
            get(endpoint).use { assertEquals(503, it.code) }
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun anotherErrorIsNotRetried() {
        server.enqueue(MockResponse(code = 500))
        server.enqueue(MockResponse(code = 404))

        get("getAlbum").use { assertEquals(500, it.code) }
        get("getAlbum").use { assertEquals(404, it.code) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun offlineNothingIsSent() {
        offline = true
        try {
            get("getAlbum").close()
            fail("sent while offline")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Offline"))
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aReadCutOffMidAnswerIsAskedOnceMore() {
        server.enqueue(MockResponse(socketPolicy = mockwebserver3.SocketPolicy.DisconnectAfterRequest))
        server.enqueue(MockResponse(body = "ok"))

        get("getAlbum").use { assertEquals(200, it.code) }
        assertEquals(2, server.requestCount)
    }
}
