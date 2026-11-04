package com.cappielloantonio.tempo.service

import com.cappielloantonio.tempo.util.AppExecutors
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tells what's on show that a download finished or went. The tracker is asked only when a row is
 * bound, so a row already on screen kept its old mark until its page was opened again. Whoever
 * listens must stop when it leaves the screen: this outlives every page.
 */
object DownloadChanges {
    private val listeners = CopyOnWriteArrayList<Runnable>()
    private val pending = AtomicBoolean()

    @JvmStatic
    fun listen(listener: Runnable) {
        listeners.addIfAbsent(listener)
    }

    @JvmStatic
    fun stop(listener: Runnable) {
        listeners.remove(listener)
    }

    /**
     * From any thread: the download service's callbacks and the Remove rows both land here. A burst
     * (Remove all reports each song) tells the listeners once.
     */
    @JvmStatic
    fun changed() {
        if (listeners.isEmpty() || !pending.compareAndSet(false, true)) return
        AppExecutors.main().execute {
            pending.set(false)
            listeners.forEach { it.run() }
        }
    }
}
