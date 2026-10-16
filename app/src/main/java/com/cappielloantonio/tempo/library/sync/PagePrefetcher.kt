package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.navidrome.NativePage
import java.util.ArrayDeque
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

/**
 * Downloads the pages after the one being written, so the next page arrives while this one is
 * stored: up to `depth - 1` ahead, and never past the listing's total. Without an executor (one
 * request in flight) it fetches each page when it is asked for.
 */
class PagePrefetcher<T>(
    private val executor: ExecutorService?,
    private val depth: Int,
    private val size: Int,
    private val fetch: (Int, Int) -> NativePage<T>,
) : AutoCloseable {
    private val queued = ArrayDeque<Pair<Int, Future<NativePage<T>>>>()

    /**
     * The page at [offset]: the one fetched ahead if it was queued for exactly this offset, else
     * fetched now (anything queued for other offsets is dropped). Then queues the pages after it,
     * while they start below the total the page announced (the latest; [total] is the one before it).
     */
    fun take(offset: Int, total: Int?): NativePage<T> {
        val head = queued.peekFirst()
        val page = if (head != null && head.first == offset) {
            queued.removeFirst()
            await(head.second)
        } else {
            cancelQueued()
            fetch(offset, offset + size)
        }
        queueAfter(offset, page, page.total)
        return page
    }

    private fun queueAfter(offset: Int, page: NativePage<T>, total: Int) {
        if (executor == null || page.received == 0) return
        // A server that caps its pages answers fewer rows than asked: step by what it answers
        val step = page.received
        val wanted = (1 until depth).map { offset + step * it }.filter { it < total }
        while (queued.isNotEmpty() && queued.peekFirst().first !in wanted) queued.removeFirst().second.cancel(true)
        val have = queued.map { it.first }.toSet()
        for (next in wanted) {
            if (next !in have) queued.addLast(next to executor.submit<NativePage<T>> { fetch(next, next + size) })
        }
    }

    private fun await(future: Future<NativePage<T>>): NativePage<T> {
        try {
            return future.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        }
    }

    private fun cancelQueued() {
        while (queued.isNotEmpty()) queued.removeFirst().second.cancel(true)
    }

    override fun close() = cancelQueued()
}
