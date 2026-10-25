package com.cappielloantonio.tempo.glide

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A long list starts the covers of the rows just past what it shows, in the direction it
 * scrolls, so a row scrolled into view finds its cover loaded or on its way.
 */
@RunWith(AndroidJUnit4::class)
class CoverPreloaderTest {
    private lateinit var screens: Screens
    private val asked = mutableListOf<Int>()
    /** The rows' cover size; 0 for a cover not laid out yet. */
    private var coverSize = ROW

    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    /** Rows of [ROW] pixels, each with a cover view as the grids' rows have. */
    private inner class Rows(private val count: Int) : RecyclerView.Adapter<Holder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val row = FrameLayout(parent.context)
            row.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ROW)
            row.addView(ImageView(parent.context).apply { id = R.id.album_cover_image_view }, FrameLayout.LayoutParams(coverSize, coverSize))
            return Holder(row)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.itemView.findViewById<View>(R.id.album_cover_image_view).layoutParams = FrameLayout.LayoutParams(coverSize, coverSize)
        }
        override fun getItemCount() = count
    }

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    /** A list [VISIBLE] rows tall over [count] rows, its covers asked for through the preloader. */
    private fun list(count: Int): RecyclerView = RecyclerView(screens.context).apply {
        layoutManager = LinearLayoutManager(context)
        adapter = Rows(count)
        // The ids don't matter: none is loaded, only which rows are asked for
        CoverPreloader.attach(this, R.id.album_cover_image_view, CustomGlideRequest.ResourceType.Album) { asked += it; null }
        layOut()
    }

    private fun RecyclerView.layOut() {
        measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(VISIBLE * ROW, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1080, VISIBLE * ROW)
    }

    private fun RecyclerView.scrollRows(rows: Int) {
        scrollBy(0, rows * ROW)
        layOut()
    }

    @Test
    fun scrollingDownAsksForTheRowsBelowWhatIsShown() {
        val list = list(100)
        asked.clear()

        list.scrollRows(2)

        val lastShown = (list.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        assertTrue("asked $asked", asked.isNotEmpty())
        assertTrue("asked $asked, last shown $lastShown", asked.all { it > lastShown && it <= lastShown + CoverPreloader.AHEAD + 1 })
    }

    @Test
    fun scrollingUpAsksForTheRowsAboveWhatIsShown() {
        val list = list(100)
        list.scrollRows(40)
        asked.clear()

        list.scrollRows(-2)

        val firstShown = (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
        assertTrue("asked $asked", asked.isNotEmpty())
        assertTrue("asked $asked, first shown $firstShown", asked.all { it < firstShown && it >= firstShown - CoverPreloader.AHEAD })
    }

    @Test
    fun theEndOfTheListIsNotPassed() {
        val list = list(12)
        list.scrollRows(12)

        assertTrue("asked $asked", asked.all { it in 0 until 12 })
    }

    @Test
    fun nothingIsAskedBeforeACoverIsLaidOutAndTheRowsBelowAreAskedOnceOneIs() {
        // A grid's covers get their height only as they are first drawn. Glide's preloader skips
        // a row it has no size for yet counts it as done, so the rows just below were never asked
        coverSize = 0
        val list = list(100)
        list.scrollRows(1)
        assertEquals(emptyList<Int>(), asked)

        coverSize = ROW
        list.adapter!!.notifyDataSetChanged()
        list.layOut()
        list.scrollRows(1)

        val lastShown = (list.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        assertTrue("asked $asked, last shown $lastShown", (lastShown + 1) in asked)
    }

    @Test
    fun dataSavingAsksForNothing() {
        screens.store.edit().putBoolean("data_saving_mode", true).commit()
        val list = list(100)

        list.scrollRows(5)

        assertEquals(emptyList<Int>(), asked)
    }

    private companion object {
        const val ROW = 200
        const val VISIBLE = 5
    }
}
