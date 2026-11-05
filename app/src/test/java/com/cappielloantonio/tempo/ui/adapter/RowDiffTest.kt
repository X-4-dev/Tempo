package com.cappielloantonio.tempo.ui.adapter

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** What a new list tells the adapters that can't be a BindingListAdapter (code health UI-B1). */
@RunWith(AndroidJUnit4::class)
class RowDiffTest {
    private class Rows(val count: () -> Int) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = count()
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(View(parent.context)) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    private data class Row(val id: String, val text: String = "")

    private var shown = emptyList<Row>()
    private val adapter = Rows { shown.size }
    private val events = mutableListOf<String>()

    init {
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { events += "everything" }
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int) { events += "changed $positionStart $itemCount" }
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) { events += "changed $positionStart $itemCount" }
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) { events += "added $positionStart $itemCount" }
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) { events += "removed $positionStart $itemCount" }
            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) { events += "moved" }
        })
    }

    private fun show(rows: List<Row>) {
        val before = shown
        shown = rows
        RowDiff.show(adapter, before, rows, { it.id }, { a, b -> a == b })
    }

    private val abc = listOf(Row("a"), Row("b"), Row("c"))

    @Test
    fun theSameRowsDrawNothing() {
        shown = abc

        show(abc.map { it.copy() })

        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun onlyTheRowThatChangedIsDrawn() {
        shown = abc

        show(listOf(Row("a"), Row("b", "new"), Row("c")))

        assertEquals(listOf("changed 1 1"), events)
    }

    @Test
    fun aRemovedRowGoesAlone() {
        shown = abc

        show(listOf(Row("a"), Row("c")))

        assertEquals(listOf("removed 1 1"), events)
    }

    @Test
    fun aPageAddedAtTheEndAddsOnlyItsRows() {
        shown = abc

        show(abc + Row("d") + Row("e"))

        assertEquals(listOf("added 3 2"), events)
    }

    @Test
    fun aListFromNoRowsIsRedrawn() {
        // A list of fixed size isn't measured again for inserted rows
        show(abc)

        assertEquals(listOf("everything"), events)
    }

    @Test
    fun aListEmptiedIsRedrawn() {
        shown = abc

        show(emptyList())

        assertEquals(listOf("everything"), events)
    }

    @Test
    fun aVeryLongListIsRedrawnNotDiffedOnTheMainThread() {
        shown = (1..RowDiff.LIMIT).map { Row("$it") }

        show(shown.map { it.copy(text = "new") } + Row("one more"))

        assertEquals(listOf("everything"), events)
    }

    @Test
    fun rowsWithNoIdDoNoHarm() {
        // An album's id can be null: a row without one matches only another without one
        shown = abc
        val before = shown
        shown = listOf(Row("a"), Row("none"))

        RowDiff.show(adapter, before, shown, { row -> row.id.takeIf { it != "b" && it != "none" } }, { a, b -> a == b })

        assertEquals(2, adapter.itemCount)
    }

    @Test
    fun aRepeatedSongInAQueueDoesNoHarm() {
        val twice = listOf(Row("a"), Row("b"), Row("a"))
        shown = twice

        show(listOf(Row("a"), Row("a"), Row("b")))
        assertEquals(3, adapter.itemCount)
    }
}
