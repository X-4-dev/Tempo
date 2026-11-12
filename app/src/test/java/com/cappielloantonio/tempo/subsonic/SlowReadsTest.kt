package com.cappielloantonio.tempo.subsonic

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/**
 * AudioMuse's journeys wait longer for their answer than the API's 30 s read: Navidrome gives
 * `findSonicPath` up to 50 s (server handoff 2026-11-10, handoff/AUDIOMUSE-SERVER-FIXES.md §3).
 */
class SlowReadsTest {
    private val server = MockWebServer()

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    // The API's wait scaled down: 300 ms for an ordinary read, 3 s for a slow one
    private val client by lazy {
        OkHttpClient.Builder()
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .addInterceptor(SlowReads(mapOf("findSonicPath" to 3_000)))
            .build()
    }

    private fun get(endpoint: String) =
        client.newCall(Request.Builder().url(server.url("/rest/$endpoint?u=anna&startSongId=1&endSongId=2")).build()).execute()

    private fun answerAfter(ms: Long) =
        server.enqueue(MockResponse.Builder().body("ok").headersDelay(ms, TimeUnit.MILLISECONDS).build())

    @Test
    fun aJourneyWaitsPastTheOrdinaryRead() {
        answerAfter(1_000)

        get("findSonicPath").use { assertEquals("ok", it.body.string()) }
    }

    @Test
    fun anOrdinaryReadKeepsItsWait() {
        answerAfter(1_000)

        try {
            get("getSonicSimilarTracks").close()
            fail("answered past its read timeout")
        } catch (e: InterruptedIOException) {
            // Timed out at 300 ms, as before
        }
    }

    @Test
    fun theAppListensLongerThanNavidromeWaitsForAudioMuse() {
        // Navidrome's limits per call (its handoff §7.2, ee0c27e6): past one it answers code 0, and the
        // phone has to still be listening, with room for a slow network
        val navidromeSeconds = mapOf(
            "getSonicSimilarTracks" to 30, "findSonicPath" to 50, "searchSonicText" to 35,
            "warmupSonicText" to 65, "createSonicAlchemy" to 35, "getSonicArtistRadio" to 35,
            "createPromptPlaylist" to 130,
        )
        for ((call, limit) in navidromeSeconds) {
            val seconds = (SlowReads.LIMITS_MS[call] ?: 30_000) / 1_000
            assertTrue("$call: $seconds s for Navidrome's $limit s", seconds >= limit + 5)
        }
        assertTrue(SubsonicHttpClient.build().interceptors.any { it is SlowReads })
    }

    @Test
    fun thePromptCallReadsFor140Seconds() {
        // Navidrome allows the LLM 130 s (its handoff §7.2); the other calls keep theirs
        val seen = mutableMapOf<String, Int>()
        val client = OkHttpClient.Builder()
            .readTimeout(30_000, TimeUnit.MILLISECONDS)
            .addInterceptor(SlowReads())
            .addInterceptor { chain ->
                seen[chain.request().url.pathSegments.last()] = chain.readTimeoutMillis()
                chain.proceed(chain.request())
            }
            .build()
        for (endpoint in listOf("createPromptPlaylist", "getSonicSimilarTracks")) {
            server.enqueue(MockResponse.Builder().body("ok").build())
            client.newCall(Request.Builder().url(server.url("/rest/$endpoint")).build()).execute().close()
        }
        assertEquals(mapOf("createPromptPlaylist" to 140_000, "getSonicSimilarTracks" to 40_000), seen)
    }
}
