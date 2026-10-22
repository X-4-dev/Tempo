package com.cappielloantonio.tempo.helper.recyclerview

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Genre and decade tiles on a section panel: exactly two columns fill the list, padding and all (owner, 2026-10-22). */
@RunWith(AndroidJUnit4::class)
class FittedColumnsLayoutManagerTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private class Tiles(private val count: Int) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(
            View(parent.context).apply { layoutParams = RecyclerView.LayoutParams(500, 100) }) {}

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit

        override fun getItemCount() = count
    }

    private fun list(rows: Int, items: Int) = RecyclerView(context).apply {
        setPadding(48, 0, 24, 0)
        layoutManager = FittedColumnsLayoutManager(context, rows, 2)
        adapter = Tiles(items)
        measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1000, 1000)
    }

    @Test
    fun twoColumnsFillTheListInsideItsPadding() {
        val list = list(rows = 3, items = 12)

        val first = list.findViewHolderForAdapterPosition(0)!!.itemView
        val fourth = list.findViewHolderForAdapterPosition(3)!!.itemView
        assertEquals(464, first.width)
        assertEquals(48, first.left)
        // The second column ends where the end padding starts
        assertEquals(1000 - 24, fourth.right)
    }

    @Test
    fun aSingleRowIsSizedTheSame() {
        val list = list(rows = 1, items = 5)

        assertEquals(464, list.findViewHolderForAdapterPosition(1)!!.itemView.width)
        assertEquals(1000 - 24, list.findViewHolderForAdapterPosition(1)!!.itemView.right)
    }

    @Test
    fun theColumnWidthIsWhatTheListLeavesSplitInTwo() {
        assertEquals(464, FittedColumnsLayoutManager(context, 3, 2).columnWidth(1000, 48, 24))
    }

    @Test
    fun anOddPixelGoesToTheColumnsSoTheNextColumnStaysOutOfSight() {
        // Rounded down, the third column started a pixel inside the list and showed as a sliver at its edge
        assertEquals(465, FittedColumnsLayoutManager(context, 3, 2).columnWidth(1001, 48, 24))
    }
}
