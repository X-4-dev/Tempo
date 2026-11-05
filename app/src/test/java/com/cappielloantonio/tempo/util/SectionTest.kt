package com.cappielloantonio.tempo.util

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What a page's section does for its view model, which holds no LifecycleOwner (code health VM-5). */
class SectionTest {
    @get:Rule
    val rule = InstantTaskExecutorRule()

    private val requests = mutableListOf<MutableLiveData<String?>>()
    private val section = Section<String?> { MutableLiveData<String?>().also(requests::add) as LiveData<String?> }
    private val shown = mutableListOf<String?>()
    private val page = Observer<String?> { shown.add(it) }

    @Test
    fun askingReturnsTheSectionAndSendsOneRequestUntilAnswered() {
        assertSame(section, section.ask())
        section.observeForever(page)
        requests.single().value = "first"

        section.ask()

        assertEquals(1, requests.size)
        assertEquals(listOf<String?>("first"), shown)
    }

    @Test
    fun aNullAnswerIsAskedForAgain() {
        section.ask().observeForever(page)
        requests.single().value = null

        section.ask()

        assertEquals(2, requests.size)
    }

    @Test
    fun aRequestsAnswerWaitsForThePage() {
        section.ask()
        requests.single().value = "answer"
        assertNull("nobody is looking", section.value)

        section.observeForever(page)

        assertEquals(listOf<String?>("answer"), shown)
    }

    @Test
    fun aPageThatLeavesStopsTheRequestAndTheNextOneGetsItsAnswer() {
        section.ask().observeForever(page)
        section.removeObserver(page)
        assertFalse(requests.single().hasObservers())

        requests.single().value = "while away"
        section.observeForever(page)

        assertTrue(requests.single().hasObservers())
        assertEquals(listOf<String?>("while away"), shown)
    }

    @Test
    fun anAnswerIsHandedOnOnceAcrossVisits() {
        section.ask().observeForever(page)
        requests.single().value = "answer"

        section.removeObserver(page)
        section.observeForever(page)

        // Once from the request, once as what the section holds for a new observer; never from the request again
        assertEquals(listOf<String?>("answer", "answer"), shown)
        assertEquals(1, requests.size)
    }

    @Test
    fun aRefreshKeepsWhatIsShownUntilItsAnswer() {
        section.ask().observeForever(page)
        requests[0].value = "old"

        section.refresh()

        assertEquals("old", section.value)
        requests[1].value = "new"
        assertEquals("new", section.value)
    }

    @Test
    fun anOlderRequestsLateAnswerIsDropped() {
        section.ask().observeForever(page)
        section.refresh()

        requests[1].value = "newer"
        requests[0].value = "older"

        assertEquals(listOf<String?>("newer"), shown)
    }

    @Test
    fun aSourceThatAnswersAgainIsFollowed() {
        val live = MutableLiveData<String?>()
        section.observeForever(page)
        section.show(live, section.setter())

        live.value = "one"
        live.value = "two"

        assertEquals(listOf<String?>("one", "two"), shown)
    }

    @Test
    fun aStaleSectionIsAskedForOnceAndKeepsWhatItShows() {
        section.ask().observeForever(page)
        requests[0].value = "old library"

        section.markStale()
        section.ask()
        section.ask()

        assertEquals(2, requests.size)
        assertEquals("old library", section.value)
    }

    @Test
    fun aSectionReadAgainInPlaceIsNoLongerStale() {
        section.ask().observeForever(page)
        requests[0].value = "old library"
        section.markStale()

        section.clearStale()
        section.ask()

        assertEquals(1, requests.size)
    }

    @Test(expected = IllegalStateException::class)
    fun aSectionFilledThroughShowCantBeRefreshed() {
        Section<String>().refresh()
    }
}
