package com.cappielloantonio.tempo.subsonic

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ExperimentalOkHttpApi
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.cappielloantonio.tempo.testing.eventually
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalOkHttpApi::class)
class BackgroundLaneTest {
    private val server = MockWebServer()

    // Paths the server has received, in order
    private val received = Collections.synchronizedList(ArrayList<String>())
    // Requests whose path contains "hold" wait for this before they are answered
    private val release = CountDownLatch(1)

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!.substringBefore('?')
                received.add(path)
                if ("hold" in path) release.await(10, TimeUnit.SECONDS)
                return MockResponse(body = "ok")
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        release.countDown()
        server.close()
    }

    private fun foregroundClient(lane: BackgroundLane) = OkHttpClient.Builder()
        .addInterceptor(lane.foregroundInterceptor)
        .build()

    private fun backgroundClient(lane: BackgroundLane) = OkHttpClient.Builder()
        .addInterceptor(lane.backgroundInterceptor)
        .dispatcher(lane.dispatcher)
        .build()

    private fun send(client: OkHttpClient, path: String, done: CountDownLatch? = null): Call {
        val call = client.newCall(Request.Builder().url(server.url(path)).build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                done?.countDown()
            }

            override fun onResponse(call: Call, response: Response) {
                response.close()
                done?.countDown()
            }
        })
        return call
    }

    private fun awaitReceived(count: Int, millis: Long = 5000): Boolean = try {
        eventually("$count received", millis) { received.size >= count }
        true
    } catch (e: AssertionError) {
        false
    }

    /** Waits until [count] background calls are held in the lane, so none of them can have been sent. */
    private fun awaitWaiting(lane: BackgroundLane, count: Int = 1) = eventually("$count waiting in the lane") { lane.waitingForTurn() == count }

    @Test
    fun backgroundCallWaitsUntilForegroundCallsAreAnswered() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        send(foregroundClient(lane), "/fg/hold")
        assertTrue(awaitReceived(1))

        send(backgroundClient(lane), "/bg")
        awaitWaiting(lane)
        assertEquals(listOf("/fg/hold"), received.toList())

        release.countDown()
        assertTrue("background call sent once the foreground one is answered", awaitReceived(2))
        assertEquals("/bg", received[1])
    }

    @Test
    fun backgroundCallWithNoForegroundCallsGoesAtOnce() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        val started = System.currentTimeMillis()

        send(backgroundClient(lane), "/bg")

        assertTrue(awaitReceived(1))
        assertTrue(System.currentTimeMillis() - started < 2000)
    }

    @Test
    fun backgroundCallGoesAheadAfterWaitingItsLongest() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 300)
        send(foregroundClient(lane), "/fg/hold")
        assertTrue(awaitReceived(1))

        send(backgroundClient(lane), "/bg")

        // Still held: the foreground call never ends during this test
        assertTrue("not starved by foreground calls", awaitReceived(2, millis = 3000))
        assertEquals("/bg", received[1])
    }

    @Test
    fun promoteSendsAWaitingBackgroundCallAtOnce() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        send(foregroundClient(lane), "/fg/hold")
        assertTrue(awaitReceived(1))
        send(backgroundClient(lane), "/bg")
        awaitWaiting(lane)
        assertEquals(1, received.size)

        lane.promote()

        assertTrue("sent without waiting for the foreground call", awaitReceived(2, millis = 1000))
    }

    @Test
    fun atMostTwoBackgroundCallsRunAtOnce() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        val background = backgroundClient(lane)

        repeat(4) { send(background, "/bg/hold/$it") }

        assertTrue(awaitReceived(2))
        // The other two wait in the dispatcher, behind the two running
        assertEquals(2, lane.dispatcher.queuedCallsCount())
        assertEquals(2, received.size)
    }

    @Test
    fun promotedBackgroundCallsRunTogether() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        val background = backgroundClient(lane)
        repeat(4) { send(background, "/bg/hold/$it") }
        assertTrue(awaitReceived(2))

        lane.promote()

        assertTrue("the queued two are sent too", awaitReceived(4, millis = 2000))
    }

    @Test
    fun promotionEndsOnceTheLaneIsIdle() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        val background = backgroundClient(lane)
        val done = CountDownLatch(1)
        send(background, "/bg/first", done)
        lane.promote()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        eventually("the promotion ends once the lane is idle") { !lane.isPromoted() }

        // A later background call waits for the foreground again
        send(foregroundClient(lane), "/fg/hold")
        assertTrue(awaitReceived(2))
        send(background, "/bg/later")
        awaitWaiting(lane)

        assertEquals(listOf("/bg/first", "/fg/hold"), received.toList())
    }

    @Test
    fun promoteWithNothingInTheLaneLeavesLaterCallsWaiting() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        lane.promote()

        send(foregroundClient(lane), "/fg/hold")
        assertTrue(awaitReceived(1))
        send(backgroundClient(lane), "/bg")
        awaitWaiting(lane)

        assertEquals(listOf("/fg/hold"), received.toList())
    }

    @Test
    fun cancellingAWaitingBackgroundCallStopsIt() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        send(foregroundClient(lane), "/fg/hold")
        assertTrue(awaitReceived(1))
        val done = CountDownLatch(1)
        val call = send(backgroundClient(lane), "/bg", done)
        awaitWaiting(lane)

        call.cancel()

        assertTrue("the waiting call ends", done.await(2, TimeUnit.SECONDS))
        release.countDown()
        // The foreground call answered and the lane empty: a call still going would be in it
        eventually("the lane is idle") { !lane.busy() }
        assertFalse(received.contains("/bg"))
    }

    @Test
    fun requestsMadeInBackgroundGoThroughTheBackgroundClient() {
        val foreground = OkHttpClient.Builder()
            .addInterceptor { it.proceed(it.request().newBuilder().url(it.request().url.newBuilder().addPathSegment("fg").build()).build()) }
            .build()
        val background = OkHttpClient.Builder()
            .addInterceptor { it.proceed(it.request().newBuilder().url(it.request().url.newBuilder().addPathSegment("bg").build()).build()) }
            .build()
        val factory = SubsonicHttpClient.laneCallFactory(foreground, background)
        val request = Request.Builder().url(server.url("/rest")).build()

        factory.newCall(request).execute().close()
        SubsonicHttpClient.runInBackground { factory.newCall(request).execute().close() }
        factory.newCall(request).execute().close()

        assertEquals(listOf("/rest/fg", "/rest/bg", "/rest/fg"), received.toList())
    }

    // Start-up work waits until nothing is loading (FOLLOWUPS 1.13: the listening check after start-up settles)
    @Test
    fun busyWhileAForegroundOrBackgroundCallIsInFlight() {
        val lane = BackgroundLane(quietMillis = 50, maxWaitMillis = 10_000)
        assertFalse(lane.busy())

        val done = CountDownLatch(2)
        send(foregroundClient(lane), "/fg/hold", done)
        assertTrue(awaitReceived(1))
        assertTrue("a foreground call", lane.busy())

        send(backgroundClient(lane), "/bg", done)
        release.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        eventually("everything answered") { !lane.busy() }
    }
}
