package com.cappielloantonio.tempo.ui.fragment

import android.content.Context
import android.os.Bundle
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.viewmodel.SongListPageViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowToast

/** "Similar-sounding songs": AudioMuse's songs like one, as a list to browse (spec 2026-11-09 T9). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SoundsLikePageTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary
    private lateinit var network: MockedStatic<NetworkUtil>
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
        library = InMemoryLibrary()
        library.seed {
            album(AlbumRow(id = "al1", name = "Album"))
            for (id in listOf("s1", "s2", "s3")) song(SongRow(id = id, albumId = "al1", title = "Song $id"))
        }
    }

    @After
    fun tearDown() {
        library.close()
        network.close()
        screen.close()
    }

    private fun open() {
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_SOUNDS_LIKE_SONG, Constants.MEDIA_SOUNDS_LIKE_SONG)
            putParcelable(Constants.TRACK_OBJECT, Child("s1").apply { title = "One" })
        })
        settle()
    }

    private fun settle() = repeat(3) {
        library.idle()
        screen.idle()
    }

    private fun songs() = ViewModelProvider(screen.page)[SongListPageViewModel::class.java].songList.value

    private fun toolbarTitle() = screen.activity.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).title?.toString().orEmpty()

    @Test
    fun theSoundsLikeModeListsTheAnswer() {
        Sonic.advertise("sonicSimilarity")
        open()
        val call = screen.server.only("getSonicSimilarTracks")
        assertEquals("s1", call.arg<String>(0))
        assertEquals(50, call.arg<Int>(1))
        Sonic.answer(call, "s2", "s3")
        settle()

        assertEquals("Sounds like One", toolbarTitle())
        assertEquals(listOf("s2", "s3"), songs()!!.map { it.id })
    }

    // Every redraw of the page (Back from an album, a rotation) sent AudioMuse the same question again
    @Test
    fun comingBackToThePageKeepsTheAnswerWithoutAskingAgain() {
        Sonic.advertise("sonicSimilarity")
        open()
        Sonic.answer(screen.server.only("getSonicSimilarTracks"), "s2", "s3")
        settle()

        val model = ViewModelProvider(screen.page)[SongListPageViewModel::class.java]
        model.pageDrawn()
        model.songList
        settle()

        assertEquals(1, screen.server.count("getSonicSimilarTracks"))
        assertEquals(listOf("s2", "s3"), songs()!!.map { it.id })
    }

    @Test
    fun aFailedAnswerIsAskedForAgainWhenThePageComesBack() {
        Sonic.advertise("sonicSimilarity")
        open()
        screen.server.only("getSonicSimilarTracks").fail()
        settle()
        assertNull(songs())

        val model = ViewModelProvider(screen.page)[SongListPageViewModel::class.java]
        model.pageDrawn()
        model.songList
        settle()

        assertEquals(2, screen.server.count("getSonicSimilarTracks"))
    }

    @Test
    fun theSoundsLikeModeWhenUnavailableToasts() {
        Sonic.advertise()
        open()

        assertEquals(context.getString(R.string.audiomuse_unavailable), ShadowToast.getTextOfLatestToast())
        assertNull(songs())
    }

    @Test
    fun theUnavailableLineBlamesAudioMuseNotTheConnection() {
        // Owner, 2026-11-10: "Check your connection" misled when AudioMuse was what failed
        Sonic.advertise()
        open()

        val line = screen.page.requireView().findViewById<android.widget.TextView>(R.id.song_list_error_text_view)
        assertEquals(android.view.View.VISIBLE, line.visibility)
        assertEquals(context.getString(R.string.song_list_page_sounds_like_unavailable), line.text.toString())
    }
}
