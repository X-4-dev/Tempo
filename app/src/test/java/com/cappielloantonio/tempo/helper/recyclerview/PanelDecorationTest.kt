package com.cappielloantonio.tempo.helper.recyclerview

import android.content.Context
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.ThemedActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** A row keeps its offsets until told otherwise: the rows left around a change need telling. */
@RunWith(AndroidJUnit4::class)
class PanelDecorationTest {
    private class Rows(var count: Int) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = count
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(View(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100)
        }) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    private class Counting(context: Context) : RecyclerView(context) {
        var offsetsAskedFor = 0

        override fun invalidateItemDecorations() {
            offsetsAskedFor++
        }
    }

    private fun laidOut(rows: Rows, context: Context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)) =
        Counting(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = rows
            addItemDecoration(object : PanelDecoration(context, 8, 8, 8) {
                override fun panels(parent: RecyclerView) = IntArray(rows.itemCount)
            })
            Robolectric.buildActivity(ThemedActivity::class.java).setup().get().setContentView(this)
            measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
            layout(0, 0, 1080, 1000)
        }

    @Test
    fun aPanelsLastRowRemovedOffsetsTheRowsLeftAgain() {
        val rows = Rows(3)
        val list = laidOut(rows)

        rows.count = 2
        rows.notifyItemRemoved(2)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, list.offsetsAskedFor)
    }

    @Test
    fun aRowAddedOffsetsTheRowsAgain() {
        val rows = Rows(3)
        val list = laidOut(rows)

        rows.count = 4
        rows.notifyItemInserted(3)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, list.offsetsAskedFor)
    }
}
