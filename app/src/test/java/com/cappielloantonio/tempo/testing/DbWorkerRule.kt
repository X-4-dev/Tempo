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

    public override fun before() {
        val mine = executor()
        installed = mine
        replaced = DatabaseWorker.replaceExecutorForTesting(mine)
    }

    public override fun after() {
        replaced?.let { DatabaseWorker.replaceExecutorForTesting(it) }
        installed?.shutdownNow()
        replaced = null
        installed = null
    }
}
