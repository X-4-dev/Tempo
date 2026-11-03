package com.cappielloantonio.tempo.glide

import com.bumptech.glide.Priority
import com.bumptech.glide.load.data.DataFetcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketPolicy
import okhttp3.ExperimentalOkHttpApi
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What the cover fetcher hands Glide for each kind of answer. A failure isn't cached, so a cover
 * that isn't there yet (Navidrome's stand-in), an error answer, or a body cut short no longer
 * stays stuck until the app's cache is cleared; the ones that may pass by themselves are
 * {@link CoverFailures.Temporary}, which CoverRetry asks for once more.
 */
@OptIn(ExperimentalOkHttpApi::class)
class CoverFetchTest {
    private val server = MockWebServer()
    private val client = OkHttpClient()

    @After
    fun tearDown() {
        server.close()
    }

    private class Result : DataFetcher.DataCallback<InputStream> {
        var bytes: ByteArray? = null
        var error: Exception? = null
        override fun onDataReady(data: InputStream?) { bytes = data?.readBytes() }
        override fun onLoadFailed(e: Exception) { error = e }

        val temporary get() = error as? CoverFailures.Temporary
    }

    private fun fetch(response: MockResponse): Result {
        server.enqueue(response)
        val fetcher = IPv6StringLoader.IPv6StreamFetcher(server.url("/rest/getCoverArt?id=al-1&size=300").toString(), client)
        val result = Result()
        fetcher.loadData(Priority.NORMAL, result)
        fetcher.cleanup()
        return result
    }

    private fun answer(code: Int = 200) = MockResponse.Builder().code(code)

    private fun image(bytes: ByteArray) = answer().addHeader("Content-Type", "image/webp").body(okio.Buffer().write(bytes))

    @Test
    fun aCoverIsHandedOnWhole() {
        val cover = ByteArray(300_000) { it.toByte() }

        val result = fetch(image(cover).addHeader("Cache-Control", "public, no-cache").build())

        assertNull(result.error)
        assertArrayEquals(cover, result.bytes)
    }

    @Test
    fun aCoverLargerThanWhatIsReadFirstIsHandedOnWhole() {
        val original = ByteArray(5 * 1024 * 1024) { (it * 7).toByte() }

        val result = fetch(image(original).build())

        assertArrayEquals(original, result.bytes)
    }

    @Test
    fun aCoverOfUnknownTypeIsLeftToTheDecoder() {
        val result = fetch(answer().addHeader("Content-Type", "application/octet-stream").body("cover").build())

        assertNull(result.error)
        assertNotNull(result.bytes)
    }

    @Test
    fun theStandInIsTemporary() {
        val result = fetch(image(ByteArray(10)).addHeader("Cache-Control", "no-store").build())

        assertNull(result.bytes)
        assertEquals(CoverFailures.RETRY_MS, result.temporary?.delayMs)
    }

    @Test
    fun aGenericSubsonicErrorIsTemporary() {
        val json = """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":0,"message":"database is locked"}}}"""

        val result = fetch(answer().addHeader("Content-Type", "application/json").body(json).build())

        assertNull(result.bytes)
        assertNotNull(result.temporary)
    }

    @Test
    fun aGenericSubsonicErrorInXmlIsTemporary() {
        val xml = """<subsonic-response status="failed" version="1.16.1"><error code="0" message="database is locked"/></subsonic-response>"""

        val result = fetch(answer().addHeader("Content-Type", "text/xml; charset=utf-8").body(xml).build())

        assertNotNull(result.temporary)
    }

    @Test
    fun aCoverThatIsNotThereIsNotAskedForAgain() {
        val json = """{"subsonic-response":{"status":"failed","error":{"code":70,"message":"Artwork not found"}}}"""

        val result = fetch(answer().addHeader("Content-Type", "application/json").body(json).build())

        assertNull(result.bytes)
        assertNotNull(result.error)
        assertNull(result.temporary)
    }

    @Test
    fun aWebPageIsNotACover() {
        val result = fetch(answer().addHeader("Content-Type", "text/html").body("<html>Sign in</html>").build())

        assertNull(result.bytes)
        assertNotNull(result.error)
        assertNull(result.temporary)
    }

    @Test
    fun aBusyServerOrProxyIsTemporary() {
        for (code in listOf(429, 500, 502, 503, 504)) {
            val result = fetch(answer(code).build())
            assertEquals("$code", CoverFailures.RETRY_MS, result.temporary?.delayMs)
        }
    }

    @Test
    fun aShortRetryAfterIsWaitedFor() {
        val result = fetch(answer(429).addHeader("Retry-After", "3").build())

        assertEquals(3_000L, result.temporary?.delayMs)
    }

    @Test
    fun aLongRetryAfterIsNotWaitedFor() {
        val result = fetch(answer(503).addHeader("Retry-After", "60").build())

        assertNotNull(result.error)
        assertNull(result.temporary)
    }

    @Test
    fun refusalsAndMissingCoversAreNotAskedForAgain() {
        for (code in listOf(400, 401, 403, 404, 501)) {
            val result = fetch(answer(code).build())
            assertNotNull("$code", result.error)
            assertNull("$code", result.temporary)
        }
    }

    @Test
    fun aConnectionDroppedPartWayIsTemporaryAndNothingIsHandedOn() {
        val result = fetch(image(ByteArray(200_000)).socketPolicy(SocketPolicy.DisconnectDuringResponseBody).build())

        assertNull(result.bytes)
        assertNotNull(result.temporary)
    }

    @Test
    fun aServerThatIsDownIsNotAskedForAgain() {
        val url = server.url("/rest/getCoverArt?id=al-1").toString()
        server.close()
        val result = Result()

        IPv6StringLoader.IPv6StreamFetcher(url, client).loadData(Priority.NORMAL, result)

        assertNotNull(result.error)
        assertFalse(result.error is CoverFailures.Temporary)
        assertTrue(result.bytes == null)
    }

    /** An artist photo's fetch, which answers on OkHttp's thread; waits for that answer. */
    private fun fetchArtistPhoto(response: MockResponse): Pair<Result, Boolean> {
        server.enqueue(response)
        val fetcher = IPv6StringLoader.IPv6StreamFetcher(server.url("/rest/getCoverArt?id=ar-1&size=300").toString(), client, true)
        val answered = CountDownLatch(1)
        val result = object : DataFetcher.DataCallback<InputStream> {
            val result = Result()
            override fun onDataReady(data: InputStream?) { result.onDataReady(data); answered.countDown() }
            override fun onLoadFailed(e: Exception) { result.onLoadFailed(e); answered.countDown() }
        }
        fetcher.loadData(Priority.NORMAL, result)
        val returnedFirst = answered.count == 1L
        assertTrue(answered.await(10, TimeUnit.SECONDS))
        fetcher.cleanup()
        return result.result to returnedFirst
    }

    @Test
    fun anArtistPhotoIsWaitedForOffGlidesDownloadThread() {
        val photo = ByteArray(100_000) { it.toByte() }
        val (result, returnedFirst) = fetchArtistPhoto(image(photo).headersDelay(500, TimeUnit.MILLISECONDS).build())

        assertTrue("loadData came back before the answer", returnedFirst)
        assertArrayEquals(photo, result.bytes)
    }

    /** A sized cover's fetch with a short wait and a patient second try (PERF-2); waits for the answer. */
    private fun fetchSized(vararg responses: MockResponse): Result {
        responses.forEach(server::enqueue)
        val quick = client.newBuilder().readTimeout(1500, TimeUnit.MILLISECONDS).build()
        val patient = client.newBuilder().readTimeout(5, TimeUnit.SECONDS).build()
        val fetcher = IPv6StringLoader.IPv6StreamFetcher(server.url("/rest/getCoverArt?id=al-1&size=300").toString(), quick, false, patient)
        val answered = CountDownLatch(1)
        val result = Result()
        fetcher.loadData(Priority.NORMAL, object : DataFetcher.DataCallback<InputStream> {
            override fun onDataReady(data: InputStream?) { result.onDataReady(data); answered.countDown() }
            override fun onLoadFailed(e: Exception) { result.onLoadFailed(e); answered.countDown() }
        })
        assertTrue(answered.await(10, TimeUnit.SECONDS))
        fetcher.cleanup()
        return result
    }

    // Counted as the server takes them in, not with requestCount, which a busy test machine reads before the server has
    private fun assertOneRequest() {
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        assertNull(server.takeRequest(1, TimeUnit.SECONDS))
    }

    @Test
    fun aSizedCoverTheServerIsSlowToResizeIsAskedForAgainAtItsSize() {
        // Before PERF-2 the first timeout failed it, and Glide's fallback fetched the original
        val cover = ByteArray(50_000) { it.toByte() }
        val result = fetchSized(image(cover).headersDelay(3, TimeUnit.SECONDS).build(), image(cover).headersDelay(200, TimeUnit.MILLISECONDS).build())

        assertNull(result.error)
        assertArrayEquals(cover, result.bytes)
        assertEquals(listOf("/rest/getCoverArt?id=al-1&size=300", "/rest/getCoverArt?id=al-1&size=300"), List(2) { server.takeRequest(5, TimeUnit.SECONDS)?.path })
    }

    @Test
    fun aSizedCoverThatFailsOtherwiseIsNotAskedForAgainHere() {
        val result = fetchSized(answer(404).build())

        assertNotNull(result.error)
        assertOneRequest()
    }

    @Test
    fun withoutAPatientClientATimeoutFailsAsBefore() {
        server.enqueue(image(ByteArray(10)).headersDelay(3, TimeUnit.SECONDS).build())
        val quick = client.newBuilder().readTimeout(1500, TimeUnit.MILLISECONDS).build()
        val result = Result()
        IPv6StringLoader.IPv6StreamFetcher(server.url("/rest/getCoverArt?id=al-1").toString(), quick).loadData(Priority.NORMAL, result)

        assertNotNull(result.error)
        assertOneRequest()
    }

    @Test
    fun anArtistPhotosStandInIsTemporaryToo() {
        val (result, _) = fetchArtistPhoto(image(ByteArray(10)).addHeader("Cache-Control", "no-store").build())

        assertNull(result.bytes)
        assertNotNull(result.temporary)
    }

    @Test
    fun anArtistPhotoCutShortIsTemporaryToo() {
        val (result, _) = fetchArtistPhoto(image(ByteArray(200_000)).socketPolicy(SocketPolicy.DisconnectDuringResponseBody).build())

        assertNull(result.bytes)
        assertNotNull(result.temporary)
    }
}
