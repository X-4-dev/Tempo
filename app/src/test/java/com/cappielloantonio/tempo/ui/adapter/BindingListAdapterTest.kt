package com.cappielloantonio.tempo.ui.adapter

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.databinding.ItemLibraryGenreBinding
import com.cappielloantonio.tempo.testing.ThemedActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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
        fun remove(position: Int) = removeAt(position)
        fun sortByText() = sortRows(compareBy { it.substringAfter(':') })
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

    private fun laidOut(adapter: Names) = RecyclerView(
        ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)
    ).apply {
        layoutManager = LinearLayoutManager(context)
        setHasFixedSize(true)
        this.adapter = adapter
        // In a window: only then does a fixed-size list skip the layout
        Robolectric.buildActivity(ThemedActivity::class.java).setup().get().setContentView(this)
        measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST)
        )
        layout(0, 0, 1080, measuredHeight)
    }

    // A diff only inserts or removes rows, and a fixed-size list isn't measured again for those: a
    // wrap_content list kept its height (a new server's row cut off, a gap under a shorter list)
    @Test
    fun aListThatChangesLengthIsMeasuredAgain() {
        val adapter = Names().apply { setItems(listOf("a:Alpha", "b:Bravo")) }
        val list = laidOut(adapter)
        assertFalse(list.isLayoutRequested)

        adapter.setItems(listOf("a:Alpha", "b:Bravo", "c:Charlie"))

        assertTrue(list.isLayoutRequested)
    }

    // The same for the adapters that go through RowDiff (Downloads, Home's album grid)
    private class Rows : RowDiffAdapter<RecyclerView.ViewHolder>() {
        private var rows = listOf("a", "b")

        fun show(after: List<String>) {
            val before = rows
            rows = after
            showRows(before, after, { it }, { x, y -> x == y })
        }

        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(View(parent.context)) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    @Test
    fun aRowDiffListThatChangesLengthIsMeasuredAgain() {
        val adapter = Rows()
        val list = RecyclerView(ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)).apply {
            layoutManager = LinearLayoutManager(context)
            setHasFixedSize(true)
            this.adapter = adapter
            Robolectric.buildActivity(ThemedActivity::class.java).setup().get().setContentView(this)
            measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST)
            )
            layout(0, 0, 1080, measuredHeight)
        }
        assertFalse(list.isLayoutRequested)

        adapter.show(listOf("a", "b", "c"))

        assertTrue(list.isLayoutRequested)
    }

    @Test
    fun aListOfTheSameLengthIsNotMeasuredAgain() {
        val adapter = Names().apply { setItems(listOf("a:Alpha", "b:Bravo")) }
        val list = laidOut(adapter)

        adapter.setItems(listOf("a:Alpha", "b:Bravo (live)"))

        assertFalse(list.isLayoutRequested)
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

    // ---- v1 review COMP-5: a local change while a long list is diffed --------------------------
    // Every move, removal or sort moved the same counter as a list set, so the list on its way was
    // dropped: in the playlist editor a removal posted as a new list was lost to a drag started at once

    @Test
    fun aRowMovedWhileALongListIsDiffedStillGetsTheNewList() {
        val long = (0 until 200).map { "s$it:Song $it" }
        val adapter = Names().apply { setItems(long) }

        adapter.setItems(long.drop(1))
        adapter.moveItem(5, 6)
        held.single().run()

        assertEquals(199, adapter.itemCount)
        assertEquals(long.drop(1), adapter.items)
    }

    @Test
    fun aRowRemovedWhileALongListIsDiffedStillGetsTheNewList() {
        val long = (0 until 200).map { "s$it:Song $it" }
        val adapter = Names().apply { setItems(long) }

        adapter.setItems(long + "x:New")
        adapter.remove(0)
        held.single().run()

        assertEquals(long + "x:New", adapter.items)
    }

    @Test
    fun aSortWhileALongListIsDiffedSortsTheNewList() {
        val long = (0 until 200).map { "s$it:Song ${1000 - it}" }
        val adapter = Names().apply { setItems(long) }

        adapter.setItems(long + "x:Aaa")
        adapter.sortByText()
        held.single().run()

        assertEquals(201, adapter.itemCount)
        assertEquals("x:Aaa", adapter.getItem(0))
        assertEquals((long + "x:Aaa").sortedBy { it.substringAfter(':') }, adapter.items)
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

    // UI-B6: Home's album carousels share a pool of rows, so a row made by one list can show another's item
    @Test
    fun aRowMadeByOneListAndShownByAnotherTapsTheOthersItem() {
        val tapped = mutableListOf<String>()
        class Tapping : BindingListAdapter<String, ItemLibraryGenreBinding>() {
            override fun inflate(inflater: LayoutInflater, parent: ViewGroup) = ItemLibraryGenreBinding.inflate(inflater, parent, false)
            override fun onCreated(holder: Holder<ItemLibraryGenreBinding>) = onTap(holder, holder.itemView) { tapped += it }
            override fun bind(holder: Holder<ItemLibraryGenreBinding>, item: String) {}
            override fun idOf(item: String) = item
        }
        val context = androidx.appcompat.view.ContextThemeWrapper(ApplicationProvider.getApplicationContext(), com.cappielloantonio.tempo.R.style.AppTheme)
        val pool = RecyclerView.RecycledViewPool()
        fun shown(adapter: Tapping) = RecyclerView(context).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            setRecycledViewPool(pool)
            this.adapter = adapter
        }
        fun RecyclerView.layOut() {
            measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
            layout(0, 0, 1080, 2000)
        }
        val first = Tapping().apply { setItems(listOf("first's")) }
        val second = Tapping()
        // Both lists stay attached to the pool (a pool with no list attached is emptied when one comes)
        val firstList = shown(first).apply { layOut() }
        val secondList = shown(second).apply { layOut() }
        // A row the first list made goes back to the pool, and the second list's item takes it
        val made = first.createViewHolder(firstList, 0)
        pool.putRecycledView(made)
        second.setItems(listOf("second's"))
        secondList.layOut()
        val row = secondList.findViewHolderForAdapterPosition(0)!!
        assertTrue("the row is the one the first list made", row === made)

        row.itemView.performClick()

        assertEquals(listOf("second's"), tapped)
    }
}
