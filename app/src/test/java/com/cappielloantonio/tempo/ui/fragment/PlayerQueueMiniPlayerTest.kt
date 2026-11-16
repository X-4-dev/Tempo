package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import android.view.ViewGroup
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.viewpager2.widget.ViewPager2
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import kotlin.math.roundToInt

/** The play queue page's mini player bar (queue mini player spec). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PlayerQueueMiniPlayerTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val screen = MainScreen().signedIn().queued("So What", "Freddie Freeloader")
    private val library = InMemoryLibrary()

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    private fun pager() = screen.activity.findViewById<ViewPager2>(R.id.player_body_layout)!!

    /** The full player open on its queue page, the queue page's bar returned. */
    private fun openQueuePage(): View {
        screen.launch()
        repeat(3) {
            library.idle()
            screen.settleDatabase()
        }
        screen.activity.setBottomSheetInPeek(true)
        screen.activity.expandBottomSheet()
        screen.idleFor(1_000)
        // The queue is the player's second page, made when first shown
        pager().setCurrentItem(1, false)
        screen.idleFor(500)
        return screen.activity.findViewById(R.id.player_queue_mini_player)!!
    }

    private fun dp(value: Int) = (value * screen.activity.resources.displayMetrics.density).roundToInt()

    @Test
    fun theQueuePageHasTheMiniPlayer() {
        val bar = openQueuePage()

        assertEquals(View.VISIBLE, bar.visibility)
        // The sync-from-server button is the sheet's header's only
        assertEquals(View.GONE, bar.findViewById<View>(R.id.player_header_bookmark_media_button).visibility)
    }

    @Test
    fun tappingTheBarGoesBackToNowPlaying() {
        val bar = openQueuePage()

        bar.performClick()
        screen.idleFor(500)

        assertEquals(0, pager().currentItem)
    }

    // The sheet's slide fades what getPlayerHeader finds: never the queue page's bar
    @Test
    fun sheetHeaderIsNotTheQueueBar() {
        val bar = openQueuePage()
        val sheet = screen.activity.supportFragmentManager.findFragmentById(R.id.player_bottom_sheet) as PlayerBottomSheetFragment

        val header = sheet.playerHeader
        assertNotNull(header)
        assertNotSame(bar, header)
        var parent = bar.parent
        while (parent is ViewGroup) {
            assertNotSame(header, parent)
            parent = parent.parent
        }
        assertFalse(isDescendant(header!!, bar))
    }

    private fun isDescendant(root: View, view: View): Boolean {
        if (root === view) return true
        if (root !is ViewGroup) return false
        return (0 until root.childCount).any { isDescendant(root.getChildAt(it), view) }
    }

    @Test
    fun theLastSongAndShuffleClearTheBar() {
        openQueuePage()

        val list = screen.activity.findViewById<RecyclerView>(R.id.player_queue_recycler_view)
        assertEquals(dp(144), list.paddingBottom)
        val fab = screen.activity.findViewById<View>(R.id.player_shuffle_queue_fab)
        assertEquals(dp(72), (fab.layoutParams as CoordinatorLayout.LayoutParams).bottomMargin)
    }

    // Hiding, the shuffle button slides down past the bar: under it, not over its buttons
    @Test
    fun theShuffleButtonHidesUnderTheBar() {
        val bar = openQueuePage()

        val fab = screen.activity.findViewById<View>(R.id.player_shuffle_queue_fab)
        assertTrue("bar ${bar.z}, shuffle ${fab.z}", bar.z > fab.z)
    }
}
