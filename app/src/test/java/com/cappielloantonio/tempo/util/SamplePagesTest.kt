package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** A long-press on a ranked Home section shows its next 20, then the first 20 again. */
class SamplePagesTest {
    private val pages = SamplePages()
    private fun list(n: Int) = (1..n).toList()

    @Test
    fun eachPressShowsTheNext20InOrder() {
        val page = pages.next("frequent")

        assertEquals(1, page)
        assertEquals(40, SamplePages.size(page))
        assertEquals((21..40).toList(), pages.page("frequent", page, list(40)))
    }

    @Test
    fun aListThatEndsSoonerStartsOverFromTheFirst20() {
        val page = pages.next("frequent")

        assertEquals((1..20).toList(), pages.page("frequent", page, list(20)))
        assertEquals(0, pages.current("frequent"))
        assertEquals(1, pages.next("frequent"))
    }

    @Test
    fun afterTheLastPageComesTheFirst() {
        repeat(SamplePages.PAGES - 1) { pages.next("recent") }

        assertEquals(0, pages.next("recent"))
    }

    @Test
    fun aPartlyFilledPageShowsWhatThereIs() {
        val page = pages.next("newest")

        assertEquals((21..25).toList(), pages.page("newest", page, list(25)))
    }

    @Test
    fun sectionsPageOnTheirOwnAndAFreshLoadStartsAtTheFirst() {
        pages.next("frequent")
        pages.next("frequent")
        pages.next("recent")
        pages.reset("frequent")

        assertEquals(0, pages.current("frequent"))
        assertEquals(1, pages.current("recent"))
    }
}
