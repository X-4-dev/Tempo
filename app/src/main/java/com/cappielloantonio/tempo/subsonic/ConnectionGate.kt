package com.cappielloantonio.tempo.subsonic

import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.Protocol
import java.io.IOException

/**
 * Lets one call at a time get a connection to the server, so calls started together share the one
 * the first opens.
 *
 * With no connection to reuse (at start-up, or when the server has closed an idle one, after 75 s on
 * nginx), OkHttp opened a connection for every call sent at that moment: Home's dozen requests, or a
 * page's request and its covers, each paid a TCP and TLS handshake, and on HTTP/2 all but one of the
 * new connections were closed again straight away. Behind the gate the others wait for the first
 * call's connection and are carried on it, which takes them no longer than a handshake of their own.
 *
 * The gate is held only until the call has a connection, not for its answer: with a connection open
 * that is no time at all. A waiting call gives up waiting after its own connect timeout, and goes
 * ahead as it would have without the gate. On HTTP/1.1 each call needs a connection of its own, so the
 * gate stands aside once the server has answered on HTTP/1.1.
 */
internal class ConnectionGate {
    private val lock = Object()
    private var held = false
    private val holder = ThreadLocal<Boolean>()

    @Volatile
    var multiplexed = true
        private set

    /** First among the application interceptors: waits for the gate. */
    val interceptor = Interceptor { chain ->
        if (!multiplexed || !enter(chain.call(), chain.connectTimeoutMillis())) {
            return@Interceptor chain.proceed(chain.request())
        }
        try {
            chain.proceed(chain.request())
        } finally {
            // Answered without a connection (from the cache), or failed before getting one
            leave()
        }
    }

    /** A network interceptor: the call has its connection, so the next may go. */
    val networkInterceptor = Interceptor { chain ->
        val protocol = chain.connection()?.protocol()
        if (protocol != null) multiplexed = protocol != Protocol.HTTP_1_1
        leave()
        chain.proceed(chain.request())
    }

    private fun enter(call: Call, timeoutMillis: Int): Boolean {
        synchronized(lock) {
            val deadline = if (timeoutMillis > 0) System.nanoTime() + timeoutMillis * 1_000_000L else Long.MAX_VALUE
            while (held) {
                if (call.isCanceled()) throw IOException("Canceled")
                val left = (deadline - System.nanoTime()) / 1_000_000L
                if (left <= 0) return false
                // In short waits, so a call cancelled while waiting (a cover scrolled away) stops
                lock.wait(minOf(left, 100L))
            }
            held = true
            holder.set(true)
            return true
        }
    }

    // Only the thread holding the gate lets it go: an interceptor chain runs on its call's thread
    private fun leave() {
        if (holder.get() != true) return
        holder.remove()
        synchronized(lock) {
            held = false
            lock.notifyAll()
        }
    }
}
