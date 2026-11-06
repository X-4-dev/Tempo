package com.cappielloantonio.tempo.ui.fragment

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.viewpager2.widget.ViewPager2
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The queue page's chip row: Manage at its start, in view however many queues follow. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PlayerQueueChipsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val screen = MainScreen().signedIn().queued("So What", "Freddie Freeloader")
    private val library = InMemoryLibrary()

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    @Test
    fun manageIsTheFirstChipAndCantBeChecked() {
        screen.launch()
        repeat(3) {
            library.idle()
            screen.settleDatabase()
        }
        screen.activity.setBottomSheetInPeek(true)
        screen.activity.expandBottomSheet()
        screen.idleFor(1_000)
        // The queue is the player's second page, made when first shown
        screen.activity.findViewById<ViewPager2>(R.id.player_body_layout)!!.setCurrentItem(1, false)
        screen.idleFor(500)
        repeat(3) {
            library.idle()
            screen.settleDatabase()
        }

        val chips = screen.activity.findViewById<ChipGroup>(R.id.player_queue_chips)
        val first = chips.getChildAt(0) as Chip

        assertEquals("Manage", first.text.toString())
        assertFalse(first.isCheckable)
        assertTrue(chips.childCount > 1)
    }
}
