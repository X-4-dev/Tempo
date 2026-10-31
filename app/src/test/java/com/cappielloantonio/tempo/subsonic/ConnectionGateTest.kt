package com.cappielloantonio.tempo.subsonic

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ExperimentalOkHttpApi
import okhttp3.OkHttpClient
import okhttp3.Protocol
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
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

@OptIn(ExperimentalOkHttpApi::class)
class ConnectionGateTest {
    private val server = MockWebServer()
    private val gate = ConnectionGate()

    // Counts the connections the client opens, and makes each take a while, as a TCP and TLS
    // handshake to a real server does, so calls sent together are all still connecting at once
    private val connects = AtomicInteger()
    // Set when the unreachable address's probe starts connecting
    private val probing = java.util.concurrent.atomic.AtomicBoolean()
    private val slowSockets = object : SocketFactory() {
        override fun createSocket(): Socket = object : Socket() {
            override fun connect(endpoint: SocketAddress, timeout: Int) {
                connects.incrementAndGet()
                Thread.sleep(300)
                super.connect(endpoint, timeout)
            }
        }

        override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int) = throw UnsupportedOperationException()
    }

    private fun client(vararg protocols: Protocol): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(gate.interceptor)
        .addNetworkInterceptor(gate.networkInterceptor)
        .socketFactory(slowSockets)
        // One address: with localhost's two, a connection slower than 250 ms makes OkHttp try the other too
        .dns { listOf(InetAddress.getByName("127.0.0.1")) }
        .protocols(protocols.toList())
        .build()

    @Before
    fun setUp() {
        server.protocols = listOf(Protocol.H2_PRIOR_KNOWLEDGE)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun sendTogether(client: OkHttpClient, count: Int): List<Int> {
        val codes = MutableList(count) { -1 }
        val done = CountDownLatch(count)
        repeat(count) { i ->
            client.newCall(Request.Builder().url(server.url("/rest/ping?n=$i")).build()).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = done.countDown()
                override fun onResponse(call: Call, response: Response) {
                    response.use { codes[i] = it.code }
                    done.countDown()
                }
            })
        }
        assertTrue("calls answered", done.await(10, TimeUnit.SECONDS))
        return codes
    }

    @Test
    fun callsSentTogetherShareTheFirstCallsConnectionOnHttp2() {
        repeat(4) { server.enqueue(MockResponse(body = "ok")) }
        server.start()

        val codes = sendTogether(client(Protocol.H2_PRIOR_KNOWLEDGE), 4)

        assertEquals(listOf(200, 200, 200, 200), codes)
        assertEquals("connections opened", 1, connects.get())
        assertTrue(gate.isMultiplexed(server.url("/")))
    }

    @Test
    fun theGateStandsAsideOnHttp1() {
        server.protocols = listOf(Protocol.HTTP_1_1)
        repeat(5) { server.enqueue(MockResponse(body = "ok")) }
        server.start()
        val client = client(Protocol.HTTP_1_1)

        assertEquals(listOf(200), sendTogether(client, 1))
        assertFalse(gate.isMultiplexed(server.url("/")))

        // Each call needs a connection of its own on HTTP/1.1, so they open them together
        val started = System.nanoTime()
        assertEquals(listOf(200, 200, 200, 200), sendTogether(client, 4))
        val tookMs = (System.nanoTime() - started) / 1_000_000
        // Together about 300 ms (one of them reuses the idle connection); one after another 900
        assertTrue("took $tookMs ms, as if one after another", tookMs < 700)
    }

    @Test
    fun aFailedConnectionLetsTheNextCallTry() {
        val client = client(Protocol.H2_PRIOR_KNOWLEDGE)
        // Nothing listening yet: the first call's connection fails
        val address = server.url("/rest/ping")
        server.close()
        val failed = runCatching { client.newCall(Request.Builder().url(address).build()).execute() }
        assertTrue(failed.isFailure)

        val next = MockWebServer().apply { protocols = listOf(Protocol.H2_PRIOR_KNOWLEDGE) }
        next.use {
            it.enqueue(MockResponse(body = "ok"))
            it.start()
            val started = System.nanoTime()
            client.newCall(Request.Builder().url(it.url("/rest/ping")).build()).execute().use { response ->
                assertEquals(200, response.code)
            }
            // Not held up by a gate the failed call kept: that would wait out the 10 s connect timeout
            val tookMs = (System.nanoTime() - started) / 1_000_000
            assertTrue("took $tookMs ms", tookMs < 2_000)
        }
    }

    @Test
    fun aCallCancelledWhileWaitingStops() {
        server.enqueue(MockResponse(body = "ok"))
        server.enqueue(MockResponse(body = "ok"))
        server.start()
        val client = client(Protocol.H2_PRIOR_KNOWLEDGE)

        // The first call holds the gate for its 300 ms connect
        val first = client.newCall(Request.Builder().url(server.url("/rest/a")).build())
        val firstDone = CountDownLatch(1)
        first.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = firstDone.countDown()
            override fun onResponse(call: Call, response: Response) {
                response.close()
                firstDone.countDown()
            }
        })
        eventually("the first call holds the gate, connecting") { connects.get() == 1 }

        val waiting = client.newCall(Request.Builder().url(server.url("/rest/b")).build())
        val failure = CountDownLatch(1)
        waiting.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = failure.countDown()
            override fun onResponse(call: Call, response: Response) = response.close()
        })
        eventually("the second call waits at the gate") { gate.waiting() == 1 }
        waiting.cancel()

        assertTrue("the cancelled call stopped waiting", failure.await(1, TimeUnit.SECONDS))
        assertTrue(firstDone.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun aCallInterruptedWhileWaitingFailsAsAnIOException() {
        server.enqueue(MockResponse(body = "ok"))
        server.enqueue(MockResponse(body = "ok"))
        server.start()
        val client = client(Protocol.H2_PRIOR_KNOWLEDGE)

        // The first call holds the gate for its 300 ms connect
        val firstDone = CountDownLatch(1)
        client.newCall(Request.Builder().url(server.url("/rest/a")).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = firstDone.countDown()
            override fun onResponse(call: Call, response: Response) {
                response.close()
                firstDone.countDown()
            }
        })
        eventually("the first call holds the gate, connecting") { connects.get() == 1 }

        // A synchronous caller catching IOException, as the repositories do
        var thrown: Throwable? = null
        var stillInterrupted = false
        val waiter = Thread {
            try {
                client.newCall(Request.Builder().url(server.url("/rest/b")).build()).execute().close()
            } catch (e: Throwable) {
                thrown = e
                stillInterrupted = Thread.currentThread().isInterrupted
            }
        }
        waiter.start()
        eventually("the caller waits at the gate") { gate.waiting() == 1 }
        waiter.interrupt()
        waiter.join(2_000)

        assertTrue("an InterruptedIOException, got $thrown", thrown is InterruptedIOException)
        assertTrue("the thread's interrupt is kept", stillInterrupted)
        assertTrue(firstDone.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun aCallToAnotherAddressDoesNotWait() {
        server.enqueue(MockResponse(body = "ok"))
        server.start()
        val client = client(Protocol.H2_PRIOR_KNOWLEDGE)

        // An address that never answers (as the local one away from home) holds its own gate for
        // the whole connect; the server's calls go ahead meanwhile
        val unreachable = MockWebServer().apply { protocols = listOf(Protocol.H2_PRIOR_KNOWLEDGE) }
        unreachable.start()
        val unreachableUrl = unreachable.url("/rest/ping")
        unreachable.close()
        val slowFailure = client.newBuilder()
            .socketFactory(object : SocketFactory() {
                override fun createSocket(): Socket = object : Socket() {
                    override fun connect(endpoint: SocketAddress, timeout: Int) {
                        probing.set(true)
                        Thread.sleep(1_500)
                        throw IOException("no route")
                    }
                }

                override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
                override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) = throw UnsupportedOperationException()
                override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
                override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int) = throw UnsupportedOperationException()
            })
            .build()
        val probeDone = CountDownLatch(1)
        slowFailure.newCall(Request.Builder().url(unreachableUrl).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = probeDone.countDown()
            override fun onResponse(call: Call, response: Response) {
                response.close()
                probeDone.countDown()
            }
        })
        eventually("the probe holds its address's gate") { probing.get() }

        val started = System.nanoTime()
        client.newCall(Request.Builder().url(server.url("/rest/a")).build()).execute().use {
            assertEquals(200, it.code)
        }
        val tookMs = (System.nanoTime() - started) / 1_000_000
        // Its own 300 ms connect, not the other address's 1.5 s first
        assertTrue("took $tookMs ms", tookMs < 1_200)
        assertTrue(probeDone.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun aWaitingCallGoesAheadAfterItsConnectTimeout() {
        server.enqueue(MockResponse(body = "ok"))
        server.enqueue(MockResponse(body = "ok"))
        server.start()
        val client = client(Protocol.H2_PRIOR_KNOWLEDGE)
        val impatient = client.newBuilder().connectTimeout(100, TimeUnit.MILLISECONDS).build()

        val first = CountDownLatch(1)
        client.newCall(Request.Builder().url(server.url("/rest/a")).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = first.countDown()
            override fun onResponse(call: Call, response: Response) {
                response.close()
                first.countDown()
            }
        })
        eventually("the first call holds the gate, connecting") { connects.get() == 1 }

        // Gives up waiting at 100 ms and connects itself, as it would without the gate
        impatient.newCall(Request.Builder().url(server.url("/rest/b")).build()).execute().use {
            assertEquals(200, it.code)
        }
        assertEquals("connections opened", 2, connects.get())
        assertTrue(first.await(5, TimeUnit.SECONDS))
    }
}
