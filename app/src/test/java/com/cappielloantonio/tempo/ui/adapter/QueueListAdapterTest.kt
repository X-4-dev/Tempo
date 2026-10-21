package com.cappielloantonio.tempo.ui.adapter

import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSummary
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueListAdapterTest {
    private val screens = Screens()
    private val switched = mutableListOf<String>()
    private val acted = mutableListOf<String>()

    @After
    fun tearDown() = screens.close()

    private fun summary(id: String, songs: Int, current: Int? = null, pinned: Boolean = false) = QueueSummary().apply {
        info = QueueInfo(id).apply { name = "Queue $id"; this.pinned = pinned }
        songCount = songs
        currentTrackOrder = current
    }

    private fun shown(vararg queues: QueueSummary, currentId: String? = null) = with(screens) {
        val adapter = QueueListAdapter({ switched.add(it) }, { _, q -> acted.add(q.info.id) })
        adapter.setCurrentId(currentId)
        adapter.submitList(queues.toList())
        idle()
        list(adapter)
    }

    private fun rowView(list: androidx.recyclerview.widget.RecyclerView, position: Int): View = with(screens) {
        list.row<androidx.recyclerview.widget.RecyclerView.ViewHolder>(position).itemView
    }

    private fun text(row: View, id: Int) = row.findViewById<TextView>(id).text.toString()

    @Test
    fun aRowSaysWhichSongIsPlaying() {
        val row = rowView(shown(summary("A", 12, current = 4)), 0)

        assertEquals("Queue A", text(row, R.id.queue_row_name))
        assertEquals("Song 5 of 12", text(row, R.id.queue_row_position))
    }

    @Test
    fun aQueueWithNoCurrentSongShowsItsCount() {
        val row = rowView(shown(summary("A", 3)), 0)

        assertEquals("3 songs", text(row, R.id.queue_row_position))
    }

    @Test
    fun onlyPinnedRowsShowThePin() {
        val list = shown(summary("A", 1, pinned = true), summary("B", 1))

        assertEquals(View.VISIBLE, rowView(list, 0).findViewById<View>(R.id.queue_row_pin).visibility)
        assertEquals(View.GONE, rowView(list, 1).findViewById<View>(R.id.queue_row_pin).visibility)
    }

    @Test
    fun tappingARowSwitchesToIt() {
        val list = shown(summary("A", 1), summary("B", 1))

        rowView(list, 1).performClick()

        assertEquals(listOf("B"), switched)
    }

    @Test
    fun theOverflowOpensTheQueuesActions() {
        val list = shown(summary("A", 1))

        rowView(list, 0).findViewById<View>(R.id.queue_row_more).performClick()

        assertEquals(listOf("A"), acted)
    }

    @Test
    fun theCurrentRowIsMarked() {
        val list = shown(summary("A", 1), summary("B", 1), currentId = "B")

        assertFalse(rowView(list, 0).isActivated)
        assertTrue(rowView(list, 1).isActivated)
    }
}
