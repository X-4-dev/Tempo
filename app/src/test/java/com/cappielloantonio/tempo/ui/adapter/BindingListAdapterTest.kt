package com.cappielloantonio.tempo.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.databinding.ItemLibraryGenreBinding
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executor

/**
 * UI-B1: the shared list adapter diffs a new list by id and draws only what changed; from or to
 * no rows it redraws all (Home's fixed-size carousels); a long list is diffed off the main thread.
 */
@RunWith(AndroidJUnit4::class)
class BindingListAdapterTest {
    /** Items "id:text": the id is before the colon, and two items show the same when equal. */
    private class Names : BindingListAdapter<String, ItemLibraryGenreBinding>() {
        override fun inflate(inflater: LayoutInflater, parent: ViewGroup) = ItemLibraryGenreBinding.inflate(inflater, parent, false)
        override fun bind(holder: Holder<ItemLibraryGenreBinding>, item: String) {
            holder.item.genreLabel.text = item
        }
        override fun idOf(item: String) = item.substringBefore(':')
        override fun sameContents(before: String, after: String) = before == after
        fun reorder(items: List<String>) = showReordered(items)
    }

    private val held = mutableListOf<Runnable>()
    private val differ = BindingListAdapter.differ
    private val mainThread = BindingListAdapter.mainThread

    @Before
    fun setUp() {
        BindingListAdapter.differ = Executor { held += it }
        BindingListAdapter.mainThread = Executor { it.run() }
    }

    @After
    fun tearDown() {
        BindingListAdapter.differ = differ
        BindingListAdapter.mainThread = mainThread
    }

    private fun Names.events() = mutableListOf<String>().also { events ->
        registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { events += "all" }
            override fun onItemRangeChanged(start: Int, count: Int) { events += "changed $start+$count" }
            override fun onItemRangeChanged(start: Int, count: Int, payload: Any?) { events += "changed $start+$count" }
            override fun onItemRangeInserted(start: Int, count: Int) { events += "inserted $start+$count" }
            override fun onItemRangeRemoved(start: Int, count: Int) { events += "removed $start+$count" }
            override fun onItemRangeMoved(from: Int, to: Int, count: Int) { events += "moved $from>$to" }
        })
    }

    @Test
    fun theFirstListAndAnEmptyOneRedrawEverything() {
        val adapter = Names()
        val events = adapter.events()

        adapter.setItems(listOf("a:Alpha", "b:Bravo"))
        adapter.setItems(null)

        assertEquals(listOf("all", "all"), events)
        assertEquals(0, adapter.itemCount)
    }

    @Test
    fun aNewShortListDrawsOnlyWhatChanged() {
        val adapter = Names().apply { setItems(listOf("a:Alpha", "b:Bravo", "c:Charlie")) }
        val events = adapter.events()

        adapter.setItems(listOf("a:Alpha", "b:Bravo (live)", "c:Charlie", "d:Delta"))

        assertEquals(setOf("inserted 3+1", "changed 1+1"), events.toSet())
        assertEquals(listOf("a:Alpha", "b:Bravo (live)", "c:Charlie", "d:Delta"), adapter.items)
        assertEquals("diffed at once, not on the differ", 0, held.size)
    }

    @Test
    fun theListSetIsACopy() {
        val list = mutableListOf("a:Alpha")
        val adapter = Names().apply { setItems(list) }

        list += "b:Bravo"

        assertEquals(1, adapter.itemCount)
    }

    @Test
    fun aLongListIsDiffedOffTheMainThreadAndALateOlderOneIsDropped() {
        val long = (0 until 200).map { "s$it:Song $it" }
        val adapter = Names().apply { setItems(long) }

        adapter.setItems(long + "x:Old")
        adapter.setItems(long + "y:New")
        assertEquals("nothing shown until diffed", 200, adapter.itemCount)

        held[1].run()
        held[0].run()

        assertEquals("y:New", adapter.getItem(200))
        assertEquals(201, adapter.itemCount)
    }

    @Test
    fun aReorderRedrawsEverythingAtOnce() {
        val adapter = Names().apply { setItems(listOf("a:Alpha", "b:Bravo")) }
        val events = adapter.events()

        adapter.reorder(listOf("b:Bravo", "a:Alpha"))

        assertEquals(listOf("all"), events)
        assertEquals("b:Bravo", adapter.getItem(0))
    }
}
