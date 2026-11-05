package com.cappielloantonio.tempo.ui.fragment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopAfterSortTest {
    private val top = TopAfterSort()

    @Test
    fun aNewOrderGoesToTheTopOnceItsFirstPageIsIn() {
        top.orderChosen()

        assertFalse("still loading", top.refreshLoading(true))
        assertTrue(top.refreshLoading(false))
    }

    @Test
    fun itGoesOnceOnly() {
        top.orderChosen()
        top.refreshLoading(true)
        top.refreshLoading(false)

        assertFalse(top.refreshLoading(true))
        assertFalse(top.refreshLoading(false))
    }

    @Test
    fun anAppendFinishingBeforeTheNewOrderLoadsMovesNothing() {
        top.orderChosen()

        assertFalse("the old order's refresh state", top.refreshLoading(false))
        assertEquals(false, top.refreshLoading(true))
        assertTrue(top.refreshLoading(false))
    }

    @Test
    fun withNoOrderChosenTheListStaysWhereItIs() {
        assertFalse(top.refreshLoading(true))
        assertFalse(top.refreshLoading(false))
    }

    @Test
    fun aSecondOrderChosenWhileTheFirstLoadsStillGoesToTheTop() {
        top.orderChosen()
        top.refreshLoading(true)
        top.orderChosen()
        top.refreshLoading(true)

        assertTrue(top.refreshLoading(false))
    }
}
