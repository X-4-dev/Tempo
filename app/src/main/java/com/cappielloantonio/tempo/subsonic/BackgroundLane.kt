package com.cappielloantonio.tempo.subsonic

import androidx.annotation.VisibleForTesting
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.Interceptor
import java.io.IOException
import java.io.InterruptedIOException

/**
 * Requests sent ahead of need (the Library page's samples, a music folder's index) go behind every
 * request someone is waiting on: Home's sections, a page just opened, a cover on screen.
 *
 * OkHttp has no priorities, and sends nothing to tell the server one request matters more, so the
 * lane holds its calls back before they are sent: a background call waits until no foreground call
 * has been in flight for [quietMillis], and at most two run at once. So they can't be held back for
 * ever by someone browsing, one that has waited [maxWaitMillis] goes anyway.
 *
 * [promote] is for when someone starts waiting on the lane, by opening the page a prefetch is for:
 * its calls go at once and together, until the lane is next idle.
 */
internal class BackgroundLane(
    private val quietMillis: Long = 250,
    private val maxWaitMillis: Long = 3000,
) {
    private val lock = Object()
    private var foreground = 0
    // When the last foreground call ended; long enough ago at first that nothing waits for it
    private var lastForegroundEnd = now() - quietMillis
    private var promoted = false
    // Calls inside awaitTurn, for tests that need a call to be waiting before they act
    private var waitingForTurn = 0

    val dispatcher = Dispatcher().apply {
        maxRequests = MAX_RUNNING
        maxRequestsPerHost = MAX_RUNNING
        idleCallback = Runnable { endPromotion() }
    }

    /** On the foreground clients: counts their calls in flight. */
    val foregroundInterceptor = Interceptor { chain ->
        synchronized(lock) { foreground++ }
        try {
            chain.proceed(chain.request())
        } finally {
            synchronized(lock) {
                foreground--
                lastForegroundEnd = now()
                lock.notifyAll()
            }
        }
    }

    /** First on the background client, before the connection gate: waits for the lane's turn. */
    val backgroundInterceptor = Interceptor { chain ->
        awaitTurn(chain.call())
        chain.proceed(chain.request())
    }

    /** Calls waiting for their turn now (tests). */
    @VisibleForTesting
    internal fun waitingForTurn(): Int = synchronized(lock) { waitingForTurn }

    /** Whether the lane sends its calls at once (tests). */
    @VisibleForTesting
    internal fun isPromoted(): Boolean = synchronized(lock) { promoted }

    /** Whether a foreground call is in flight, or a background one waits or runs: start-up work waits it out. */
    fun busy(): Boolean = synchronized(lock) { foreground > 0 || inLane() > 0 }

    /** Sends the lane's calls without waiting, all at once, until the lane is next idle. */
    fun promote() {
        // Checked and set under the lock, as endPromotion is: the lane going idle between the two
        // would otherwise leave it promoted, and the next prefetches unthrottled
        synchronized(lock) {
            // With nothing in the lane, nobody is waiting on it: later prefetches still wait their turn
            if (inLane() == 0) return

            promoted = true
            lock.notifyAll()
            dispatcher.maxRequests = MAX_PROMOTED
            dispatcher.maxRequestsPerHost = MAX_PROMOTED
        }
    }

    private fun endPromotion() {
        synchronized(lock) {
            // A call sent (and promoted) since the lane went idle: its own end will come here again
            if (inLane() > 0) return

            promoted = false
            dispatcher.maxRequests = MAX_RUNNING
            dispatcher.maxRequestsPerHost = MAX_RUNNING
        }
    }

    private fun inLane(): Int = dispatcher.runningCallsCount() + dispatcher.queuedCallsCount()

    private fun awaitTurn(call: Call) {
        synchronized(lock) {
            waitingForTurn++
            try {
                val start = now()
                while (!promoted) {
                    if (call.isCanceled()) throw IOException("Canceled")
                    val time = now()
                    val waitLeft = maxWaitMillis - (time - start)
                    if (waitLeft <= 0) return
                    val quietLeft = quietMillis - (time - lastForegroundEnd)
                    if (foreground == 0 && quietLeft <= 0) return

                    val wait = if (foreground == 0) minOf(quietLeft, waitLeft) else waitLeft
                    try {
                        // In short waits, so a call cancelled while waiting stops
                        lock.wait(minOf(wait, 100L).coerceAtLeast(1L))
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw InterruptedIOException("Interrupted while waiting in the background lane")
                    }
                }
            } finally {
                waitingForTurn--
            }
        }
    }

    private fun now(): Long = System.nanoTime() / 1_000_000L

    private companion object {
        const val MAX_RUNNING = 2
        const val MAX_PROMOTED = 16
    }
}
