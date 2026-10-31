package com.cappielloantonio.tempo.subsonic

import androidx.annotation.VisibleForTesting
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Protocol
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets one call at a time get a connection to each server address, so calls started together share
 * the one the first opens.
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
 * gate stands aside for an address once it has answered on HTTP/1.1.
 *
 * One gate per address (scheme, host and port): calls to another address can't share the connection,
 * so they never wait for it. The local-address probe, to an address with no route away from home,
 * held a single gate for its whole timeout and every request to the public address waited behind it.
 */
internal class ConnectionGate {
    private val lock = Object()
    // The addresses a call is connecting to; other calls to the same address wait
    private val held = HashSet<String>()
    private val holder = ThreadLocal<String>()
    // Addresses last seen answering on HTTP/1.1
    private val http1 = ConcurrentHashMap.newKeySet<String>()
    // Calls waiting at a held gate, for tests that need one to be waiting before they act
    private var waiting = 0

    /** Whether calls to [url]'s address share a connection, so the gate applies to them. */
    fun isMultiplexed(url: HttpUrl): Boolean = addressOf(url) !in http1

    /** Calls waiting at a held gate now (tests). */
    @VisibleForTesting
    internal fun waiting(): Int = synchronized(lock) { waiting }

    /** First among the application interceptors: waits for the gate. */
    val interceptor = Interceptor { chain ->
        val address = addressOf(chain.request().url)
        if (address in http1 || !enter(address, chain.call(), chain.connectTimeoutMillis())) {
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
        if (protocol != null) {
            val address = addressOf(chain.request().url)
            if (protocol == Protocol.HTTP_1_1) http1.add(address) else http1.remove(address)
        }
        leave()
        chain.proceed(chain.request())
    }

    private fun enter(address: String, call: Call, timeoutMillis: Int): Boolean {
        synchronized(lock) {
            val deadline = if (timeoutMillis > 0) System.nanoTime() + timeoutMillis * 1_000_000L else Long.MAX_VALUE
            waiting++
            try {
                while (address in held) {
                    if (call.isCanceled()) throw IOException("Canceled")
                    val left = (deadline - System.nanoTime()) / 1_000_000L
                    if (left <= 0) return false
                    try {
                        // In short waits, so a call cancelled while waiting (a cover scrolled away) stops
                        lock.wait(minOf(left, 100L))
                    } catch (e: InterruptedException) {
                        // As an IOException, as OkHttp reports an interrupted call: anything else ended
                        // the dispatcher's thread, or got past a synchronous caller's catch
                        Thread.currentThread().interrupt()
                        throw InterruptedIOException("Interrupted while waiting for a connection")
                    }
                }
            } finally {
                waiting--
            }
            held.add(address)
            holder.set(address)
            return true
        }
    }

    // Only the thread holding the gate lets it go: an interceptor chain runs on its call's thread
    private fun leave() {
        val address = holder.get() ?: return
        holder.remove()
        synchronized(lock) {
            held.remove(address)
            lock.notifyAll()
        }
    }

    private fun addressOf(url: HttpUrl): String = "${url.scheme}://${url.host}:${url.port}"
}
