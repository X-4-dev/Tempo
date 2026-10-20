package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.viewpager2.widget.ViewPager2
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.subsonic.models.Podcasts
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Preferences
import com.google.android.material.tabs.TabLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Home's Podcast tab in the running app (Robolectric, MainActivity): what it shows when the server
 * has no channels or refuses podcasts, and its "Hide this tab" button.
 */
@RunWith(AndroidJUnit4::class)
class HomeTabPodcastFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        screen.idle()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun podcastTab(): View = screen.page<HomeFragment>().childFragmentManager.fragments
        .filterIsInstance<HomeTabPodcastFragment>().single().requireView()

    private fun tabView(id: Int): View = podcastTab().findViewById(id)

    private fun text(id: Int) = (tabView(id) as TextView).text.toString()

    private fun pages() = screen.activity.findViewById<ViewPager2>(R.id.homeViewPager).adapter!!.itemCount

    @Test
    fun aServerWithNoChannelsInvitesYouToAddOne() {
        screen.server.last("getPodcasts").reply { it.podcasts = Podcasts() }
        screen.idle()

        assertEquals(View.VISIBLE, tabView(R.id.empty_podcast_layout).visibility)
        assertEquals(screen.activity.getString(R.string.podcast_info_empty_title), text(R.id.title_empty_description_label))
        assertEquals(View.VISIBLE, tabView(R.id.subtitle_empty_description_label).visibility)
    }

    // Navidrome answers getPodcasts with an error; the tab stayed blank under its "Add" header
    @Test
    fun aServerThatRefusesPodcastsSaysSoInsteadOfABlankTab() {
        screen.server.last("getPodcasts").refuse(0, "not implemented")
        screen.idle()

        assertEquals(View.VISIBLE, tabView(R.id.empty_podcast_layout).visibility)
        assertEquals(screen.activity.getString(R.string.podcast_info_unavailable_title), text(R.id.title_empty_description_label))
        assertEquals(View.GONE, tabView(R.id.subtitle_empty_description_label).visibility)
        assertEquals("no Add for a server without podcasts", View.GONE, tabView(R.id.podcast_channels_pre_text_view).visibility)
    }

    // What Navidrome actually sends: HTTP 501 "This endpoint is not implemented"
    @Test
    fun aServerAnswering501SaysSoToo() {
        screen.server.last("getPodcasts").httpError(501)
        screen.idle()

        assertEquals(View.VISIBLE, tabView(R.id.empty_podcast_layout).visibility)
        assertEquals(screen.activity.getString(R.string.podcast_info_unavailable_title), text(R.id.title_empty_description_label))
    }

    @Test
    fun aServerErrorThatIsNotA501LeavesTheTabAsItWas() {
        screen.server.last("getPodcasts").httpError(500)
        screen.idle()

        assertEquals(View.GONE, tabView(R.id.empty_podcast_layout).visibility)
    }

    @Test
    fun hidingTheTabRemovesItAtOnce() {
        screen.server.last("getPodcasts").refuse(0, "not implemented")
        screen.idle()
        assertEquals(3, pages())

        tabView(R.id.hide_section_button).performClick()
        screen.idle()

        assertFalse(Preferences.isPodcastSectionVisible())
        assertEquals("Music and Radio are left", 2, pages())
    }

    // Hiding a tab rebuilt the pager, so the Music tab was recreated and every cover reloaded
    @Test
    fun hidingTheTabLeavesTheMusicTabAsItWas() {
        screen.server.last("getPodcasts").refuse(0, "not implemented")
        screen.idle()
        val musicTab = musicTab()

        tabView(R.id.hide_section_button).performClick()
        screen.idle()

        assertSame(musicTab, musicTab())
        assertEquals(0, screen.activity.findViewById<ViewPager2>(R.id.homeViewPager).currentItem)
        val appBar = screen.page<HomeFragment>().requireView().findViewById<ViewGroup>(R.id.toolbar_fragment)
        val tabs = (0 until appBar.childCount).map { appBar.getChildAt(it) }.filterIsInstance<TabLayout>().single()
        assertEquals(
            listOf(screen.activity.getString(R.string.home_section_music), screen.activity.getString(R.string.home_section_radio)),
            (0 until tabs.tabCount).map { tabs.getTabAt(it)!!.text.toString() }
        )
    }

    // The line under the title was GONE on the Music tab and showed the server on Podcast, so the header
    // changed height when swiping between tabs (UI refresh §5.3)
    @Test
    fun theLibraryLineKeepsItsSpaceOnTheMusicTab() {
        screen.database.db.serverDao().insert(Server("srv-1", "Home", "anna", "sesame", "https://music.example", null, 1L, false))
        screen.idle()
        val line = screen.page<HomeFragment>().requireView().findViewById<TextView>(R.id.toolbar_music_library_text_view)

        assertEquals(View.INVISIBLE, line.visibility)

        screen.activity.findViewById<ViewPager2>(R.id.homeViewPager).currentItem = 1
        screen.idle()

        assertEquals(View.VISIBLE, line.visibility)
        assertEquals("Home", line.text.toString())
    }

    private fun musicTab() = screen.page<HomeFragment>().childFragmentManager.fragments
        .filterIsInstance<HomeTabMusicFragment>().single()
}
