package com.cappielloantonio.tempo.testing

import com.cappielloantonio.tempo.database.DatabaseWorker
import com.google.common.util.concurrent.MoreExecutors
import org.junit.rules.ExternalResource
import java.util.concurrent.ExecutorService

/**
 * `DatabaseWorker` runs its work on [executor] during the test, by default inside each call (a
 * direct executor), and gets its own back afterwards. Pass a real single-thread executor to test
 * the ordering between threads.
 */
class DbWorkerRule(private val executor: () -> ExecutorService = { MoreExecutors.newDirectExecutorService() }) : ExternalResource() {
    private var replaced: ExecutorService? = null
    private var installed: ExecutorService? = null
    private var mainThread: java.util.concurrent.Executor? = null
    private var failOnMainThread = false

    public override fun before() {
        val mine = executor()
        installed = mine
        replaced = DatabaseWorker.replaceExecutorForTesting(mine)
        // Reads answer on the reading thread, which in a Robolectric test is the main one
        mainThread = DatabaseWorker.replaceMainThreadForTesting(MoreExecutors.directExecutor())
        failOnMainThread = DatabaseWorker.failOnMainThreadForTesting(false)
    }

    public override fun after() {
        replaced?.let { DatabaseWorker.replaceExecutorForTesting(it) }
        mainThread?.let { DatabaseWorker.replaceMainThreadForTesting(it) }
        DatabaseWorker.failOnMainThreadForTesting(failOnMainThread)
        installed?.shutdownNow()
        replaced = null
        installed = null
    }
}
