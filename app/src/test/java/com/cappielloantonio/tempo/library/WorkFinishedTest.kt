package com.cappielloantonio.tempo.library

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** Start-up's listening generators wait for the check's job to finish, whichever job holds its unique name. */
class WorkFinishedTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val infos = MutableLiveData<List<WorkInfo>>()
    private val ours = UUID.randomUUID()
    private val delayed = ArrayDeque<Runnable>()
    private var ran = 0

    private fun info(id: UUID, state: WorkInfo.State) = WorkInfo(id, state, emptySet())

    private fun watch() = WorkFinished.watch(infos, ours, 60_000, { _, task -> delayed.addLast(task) }) { ran++ }

    @Test
    fun runsOnceTheRequestHasFinished() {
        watch()
        infos.value = listOf(info(ours, WorkInfo.State.ENQUEUED))
        infos.value = listOf(info(ours, WorkInfo.State.RUNNING))
        assertEquals(0, ran)

        infos.value = listOf(info(ours, WorkInfo.State.SUCCEEDED))
        infos.value = listOf(info(ours, WorkInfo.State.SUCCEEDED))

        assertEquals(1, ran)
    }

    @Test
    fun anOlderFinishedJobSeenFirstIsNotTheCheck() {
        // The query can answer before the new request is written
        watch()
        infos.value = listOf(info(UUID.randomUUID(), WorkInfo.State.SUCCEEDED))

        assertEquals(0, ran)
    }

    @Test
    fun aJobThatKeptItsPlaceCountsWhenItFinishes() {
        // KEEP left an earlier start's check waiting for a connection: ours was never added
        val earlier = UUID.randomUUID()
        watch()
        infos.value = listOf(info(earlier, WorkInfo.State.ENQUEUED))
        infos.value = listOf(info(earlier, WorkInfo.State.FAILED))

        assertEquals(1, ran)
    }

    @Test
    fun aCheckThatNeverEndsIsWaitedForAtMostTheCap() {
        watch()
        infos.value = listOf(info(ours, WorkInfo.State.ENQUEUED))

        delayed.removeFirst().run()
        infos.value = listOf(info(ours, WorkInfo.State.SUCCEEDED))

        assertEquals(1, ran)
    }
}
