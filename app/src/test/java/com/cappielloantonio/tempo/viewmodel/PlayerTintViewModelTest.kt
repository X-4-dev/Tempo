package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.ui.player.CoverTint
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock
import java.util.concurrent.Executor

/** The player's colours follow the current cover (UI refresh §4), Indigo without one. */
class PlayerTintViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val held = ArrayDeque<Runnable>()
    private val orange = IntArray(100) { 0xFFE59A2B.toInt() }
    private val blue = IntArray(100) { 0xFF1F4E86.toInt() }

    private val loaded = mutableListOf<String>()
    private var dataSaving = false

    private fun model(executor: Executor = Executor { it.run() }) = PlayerTintViewModel(mock(Application::class.java), executor, { id ->
        loaded += id
        when (id) {
            "a" -> orange
            "b" -> blue
            else -> null
        }
    }) { dataSaving }

    // Covers are off in data saving mode; the player's colours mustn't fetch them anyway (final review I-3)
    @Test
    fun dataSavingFetchesNoCover() {
        dataSaving = true
        val model = model()

        model.onCover("b", false)

        assertEquals(emptyList<String>(), loaded)
        assertEquals(CoverTint.colors(CoverTint.FALLBACK, false), model.colors.value)
    }

    // Skipping fast queued a cover download per song skipped, before the current one's (final review I-3)
    @Test
    fun aSkippedSongsCoverIsNotFetched() {
        val model = model(Executor { held.addLast(it) })

        model.onCover("a", false)
        model.onCover("b", false)
        held.removeFirst().run()
        held.removeFirst().run()

        assertEquals(listOf("b"), loaded)
        assertEquals(CoverTint.colors(CoverTint.sourceColor(blue), false), model.colors.value)
    }

    @Test
    fun noCoverIsIndigo() {
        val model = model()

        model.onCover(null, false)

        assertEquals(CoverTint.colors(CoverTint.FALLBACK, false), model.colors.value)
    }

    @Test
    fun aCoverThatFailsToLoadIsIndigo() {
        val model = model()

        model.onCover("unknown", true)

        assertEquals(CoverTint.colors(CoverTint.FALLBACK, true), model.colors.value)
    }

    @Test
    fun aCoverGivesItsColours() {
        val model = model()

        model.onCover("b", false)

        assertEquals(CoverTint.colors(CoverTint.sourceColor(blue), false), model.colors.value)
    }

    // Review focus: song A's cover finishing after song B's must not repaint the player in A's colours
    @Test
    fun theLatestSongWins() {
        val model = model(Executor { held.addLast(it) })

        model.onCover("a", false)
        model.onCover("b", false)
        held.removeLast().run()
        held.removeLast().run()

        assertEquals(CoverTint.colors(CoverTint.sourceColor(blue), false), model.colors.value)
    }
    // Emulator pass (EP-3): the lane is shared by every player screen, so a cleared view model shut
    // it down for the next activity's, whose first cover then threw and cut the mini-player's
    // connection short: it stopped following the session until the process ended
    @Test
    fun clearingTheModelLeavesTheSharedLaneRunning() {
        val lane = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            model(lane).onCleared()

            assertEquals(false, lane.isShutdown)
        } finally {
            lane.shutdownNow()
        }
    }

    @Test
    fun workQueuedBeforeClearingIsSkipped() {
        val model = model(Executor { held.addLast(it) })

        model.onCover("a", false)
        model.onCleared()
        held.removeFirst().run()

        assertEquals(emptyList<String>(), loaded)
        assertEquals(null, model.colors.value)
    }
}
