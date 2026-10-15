package com.cappielloantonio.tempo.subsonic

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * SystemRepository.ping() sends a ping once more when it ran out of its deadline, and tells that
 * apart from other failures by the exception: these pin down that OkHttp, behind the connection
 * gate, reports a call that ran out of its deadline as an InterruptedIOException.
 */
class CallTimeoutTest {
    private lateinit var server: ServerSocket
    private val accepted = mutableListOf<Socket>()

    @Before
    fun setUp() {
        // Accepts every connection and never answers
        server = ServerSocket(0)
        Thread {
            try {
                while (true) synchronized(accepted) { accepted += server.accept() }
            } catch (e: IOException) {
                // Closed
            }
        }.apply { isDaemon = true }.start()
    }

    @After
    fun tearDown() {
        server.close()
        synchronized(accepted) { accepted.forEach { it.close() } }
    }

    @Test
    fun aCallThatRunsOutOfItsDeadlineFailsAsInterrupted() {
        val client = SubsonicHttpClient.connections().newBuilder()
            .callTimeout(300, TimeUnit.MILLISECONDS)
            .build()

        val failure = failureOf(client.newCall(Request.Builder().url("http://127.0.0.1:${server.localPort}/rest/ping").build()))

        assertTrue("was $failure", failure is InterruptedIOException)
    }

    // A refused connection is not a timeout: nothing listens on a port just closed
    @Test
    fun aRefusedConnectionIsNotInterrupted() {
        val port = ServerSocket(0).use { it.localPort }
        val client = SubsonicHttpClient.connections().newBuilder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build()

        val failure = failureOf(client.newCall(Request.Builder().url("http://127.0.0.1:$port/rest/ping").build()))

        assertTrue("was $failure", failure !is InterruptedIOException)
    }

    private fun failureOf(call: Call): IOException? {
        val result = CompletableFuture<IOException?>()
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                result.complete(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.close()
                result.complete(null)
            }
        })
        return result.get(10, TimeUnit.SECONDS)
    }
}
