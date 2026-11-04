package com.cappielloantonio.tempo.util

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.ThemedActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** A page's end and the mini player: a page scrolled to its end stays there, any other stays put. */
@RunWith(AndroidJUnit4::class)
class BottomBarsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val cover = MutableLiveData<Int>()
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }
    private val content = View(context)
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        tag = BottomBars.PADDING
        addView(content)
    }

    // No animation, so a scroll is there to read at once
    private val page = NestedScrollView(context).apply {
        isSmoothScrollingEnabled = false
        addView(column)
        // In a window: a post from a view that is not in one never runs
        Robolectric.buildActivity(ThemedActivity::class.java).setup().get()
            .setContentView(this, ViewGroup.LayoutParams(1000, 1000))
    }

    private fun lay(contentHeight: Int) {
        content.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, contentHeight)
        page.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)
        )
        page.layout(0, 0, 1000, 1000)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // Home, cold: the mini player's height came while the sections were still loading, a page with
    // nothing to scroll counted as "at its end", and the page then opened scrolled by that height
    @Test
    fun aPageThatFillsAfterThePlayerCameStaysAtItsTop() {
        cover.value = 0
        BottomBars.follow(owner, cover, page)
        lay(100)

        cover.value = 147
        lay(5000)
        idle()

        assertEquals(0, page.scrollY)
    }

    @Test
    fun aPageScrolledToItsEndStaysAtItsEnd() {
        cover.value = 0
        BottomBars.follow(owner, cover, page)
        lay(5000)
        page.scrollTo(0, column.height - 1000)
        val end = page.scrollY

        cover.value = 147
        lay(5000)
        idle()

        assertEquals(end + 147, page.scrollY)
    }

    // It fitted above the bottom bar, not above the bar and the player: its last row stays in sight
    @Test
    fun aShortPageMovesItsEndAboveThePlayer() {
        cover.value = 0
        BottomBars.follow(owner, cover, page)
        lay(900)
        idle()

        cover.value = 147
        lay(900)
        idle()

        assertEquals(column.height - 1000, page.scrollY)
    }

    // Six rows on Downloads: all in sight with 10 px left to scroll, so not "at its end", and the
    // player then covered the last row
    @Test
    fun aPageAFewPixelsFromItsEndMovesItsEndAboveThePlayer() {
        val gap = context.resources.getDimensionPixelSize(com.cappielloantonio.tempo.R.dimen.spacing_lg)
        cover.value = 0
        BottomBars.follow(owner, cover, page)
        lay(1000 - gap + 10)
        idle()
        assertEquals(1010, column.height)
        // As on the device: at its top, the rest of the page a few pixels away
        page.scrollTo(0, 0)
        assertEquals(true, page.canScrollVertically(1))

        cover.value = 147
        lay(1000 - gap + 10)
        idle()

        assertEquals(column.height - 1000, page.scrollY)
    }

    @Test
    fun aPagePartWayDownStaysWhereItIs() {
        cover.value = 0
        BottomBars.follow(owner, cover, page)
        lay(5000)
        page.scrollTo(0, 500)

        cover.value = 147
        lay(5000)
        idle()

        assertEquals(500, page.scrollY)
    }

    class Page : androidx.fragment.app.Fragment() {
        override fun onCreateView(inflater: android.view.LayoutInflater, container: ViewGroup?, state: android.os.Bundle?): View =
            LinearLayout(requireContext()).apply { tag = BottomBars.PADDING }
    }

    /** As NavHostFragment after a rotation: its page's view is inside its own when it is reported. */
    class Host : androidx.fragment.app.Fragment() {
        override fun onCreateView(inflater: android.view.LayoutInflater, container: ViewGroup?, state: android.os.Bundle?): View =
            android.widget.FrameLayout(requireContext()).apply { id = PAGES }

        override fun onViewCreated(view: View, state: android.os.Bundle?) {
            childFragmentManager.beginTransaction().add(PAGES, Page()).commitNow()
        }
    }

    // After a rotation the host followed its page's views too, under its own long lifecycle: the
    // cover (in a view model) then held the page's list, and through it the page, once it had gone
    @Test
    fun aPageGoneFromItsHostIsNoLongerFollowed() {
        val activity = Robolectric.buildActivity(ThemedActivity::class.java).setup().get()
        BottomBars.install(activity, cover)
        val host = Host()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, host).commitNow()
        idle()
        val child = host.childFragmentManager.fragments.single()
        assertEquals(true, child.requireView().parent != null)
        assertEquals(true, cover.hasObservers())

        host.childFragmentManager.beginTransaction().remove(child).commitNow()
        idle()

        assertEquals(false, cover.hasObservers())
    }

    private companion object {
        const val PAGES = 0x7f0f0001
    }
}
