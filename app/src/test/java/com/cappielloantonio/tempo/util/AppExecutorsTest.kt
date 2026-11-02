package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import com.cappielloantonio.tempo.testing.eventually

/** The app's background threads (code health ARCH-1). */
class AppExecutorsTest {
    @Test
    fun aLaneIsKeptByNameAndRunsItsTasksInOrder() {
        val lane = AppExecutors.serial("test-lane")
        assertSame(lane, AppExecutors.serial("test-lane"))
        assertNotSame(lane, AppExecutors.serial("test-other-lane"))

        val order = Collections.synchronizedList(mutableListOf<Int>())
        (1..50).forEach { n -> lane.execute { order.add(n) } }
        lane.submit {}.get(5, TimeUnit.SECONDS)

        assertEquals((1..50).toList(), order)
    }

    @Test
    fun threadsAreNamedDaemons() {
        val thread = AppExecutors.serial("test-named").submit<Thread> { Thread.currentThread() }.get(5, TimeUnit.SECONDS)

        assertEquals("test-named", thread.name)
        assertTrue(thread.isDaemon)
    }

    @Test
    fun aLanesThreadIsReportedWhenItStarts() {
        var reported: Thread? = null
        val lane = AppExecutors.serial("test-reported") { reported = it }

        val ran = lane.submit<Thread> { Thread.currentThread() }.get(5, TimeUnit.SECONDS)

        assertSame(ran, reported)
    }

    // LastScan's questions used an unbounded pool: a thread each
    @Test
    fun ioRunsAtMostFourAtOnce() {
        val running = AtomicInteger()
        val most = AtomicInteger()
        val release = CountDownLatch(1)
        val done = CountDownLatch(10)
        repeat(10) {
            AppExecutors.io().execute {
                most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                release.await(5, TimeUnit.SECONDS)
                running.decrementAndGet()
                done.countDown()
            }
        }
        eventually("four running") { running.get() == AppExecutors.IO_THREADS }
        release.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))

        assertEquals(AppExecutors.IO_THREADS, most.get())
    }
    // A lane shut down by one of its users (EP-3: a view model's onCleared) must not stay dead for
    // the rest of the process: the next caller gets a working lane of the same name
    @Test
    fun aLaneShutDownByAUserIsReplaced() {
        val lane = AppExecutors.serial("test-shut-down")
        lane.shutdownNow()

        val again = AppExecutors.serial("test-shut-down")

        assertTrue(!again.isShutdown)
        assertEquals(1, again.submit<Int> { 1 }.get(5, TimeUnit.SECONDS))
    }
}
