package com.cappielloantonio.tempo.util

import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Which account the app is signed in to, as an epoch that moves on whenever the server or user
 * changes (a login, a logout, another account), not when only the address in use changes (code
 * health NET-2, NET-3).
 *
 * - What holds data of one account registers with [onSwitch] and is cleared on a switch: starred
 *   lists, the local loves, the stream choices kept for seeks.
 * - Requests capture [epoch] when sent: an answer that lands after a switch belongs to an account
 *   no longer in use (SubsonicCallbacks drops it, or answers a read "couldn't load").
 */
object AccountScope {
    private const val TAG = "AccountScope"

    private val current = AtomicLong()
    private val listeners = CopyOnWriteArrayList<Runnable>()

    /** The account in use now; compare with [isCurrent]. */
    @JvmStatic
    fun epoch(): Long = current.get()

    @JvmStatic
    fun isCurrent(epoch: Long): Boolean = epoch == current.get()

    /** Runs [onSwitch] on every switch of account, on the thread that switched (the main one). */
    @JvmStatic
    fun onSwitch(onSwitch: Runnable) {
        listeners.add(onSwitch)
    }

    /** Stops running [onSwitch] (what registered it is going away: a page's view model). */
    @JvmStatic
    fun removeOnSwitch(onSwitch: Runnable) {
        listeners.remove(onSwitch)
    }

    /** The account changed: a new epoch, then every registered cache is cleared. */
    @JvmStatic
    fun switched() {
        current.incrementAndGet()
        for (listener in listeners) {
            try {
                listener.run()
            } catch (e: RuntimeException) {
                Log.e(TAG, "A cache failed to clear on an account switch", e)
            }
        }
    }

    /** A request's answer that came for an account no longer in use. */
    class Stale : java.io.IOException("Answer for an account no longer in use")
}
