package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.robolectric.annotation.SQLiteMode

/**
 * What each of Home's taps plays or opens (code health UI-D: pinned before the taps left the
 * fragment for HomeClickRouter). The sections hand their taps to one ClickCallback; these call it.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class HomeClicksTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        library = InMemoryLibrary().apply {
            seed {
                artist(ArtistRow(id = "miles", name = "Miles Davis", sortName = "miles davis", albumCount = 1))
                album(AlbumRow(id = "kob", name = "Kind of Blue", sortName = "kind of blue", albumArtist = "Miles Davis", albumArtistId = "miles"))
                song(SongRow(id = "s1", albumId = "kob", title = "So What", sortTitle = "so what", artist = "Miles Davis", artistId = "miles", duration = 560))
                song(SongRow(id = "s2", albumId = "kob", title = "Blue in Green", sortTitle = "blue in green", artist = "Miles Davis", artistId = "miles", duration = 300))
                artistData("miles", topSongs = listOf("s2", "s1"))
            }
        }
        screen.launch()
    }

    // The artist's top songs are a read of the local copy, on its own thread
    private fun untilQueued() {
        com.cappielloantonio.tempo.testing.eventually("a queue started") {
            screen.idle()
            runCatching { screen.media.verify { MediaManager.startQueue(any(), any<List<Child>>(), anyInt(), any()) } }.isSuccess
        }
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    private fun home(): HomeTabMusicFragment =
        screen.page<HomeFragment>().childFragmentManager.fragments.filterIsInstance<HomeTabMusicFragment>().single()

    private fun clicks(): ClickCallback = home().clicks()

    private fun song(id: String) = Child(id).apply { title = "Song $id"; artist = "Someone"; duration = 200 }

    private fun artist() = ArtistID3().apply { id = "miles"; name = "Miles Davis" }

    private fun queued(): Triple<List<String>, Int, QueueSource> {
        @Suppress("UNCHECKED_CAST")
        val songs = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        val start = ArgumentCaptor.forClass(Int::class.java)
        val source = ArgumentCaptor.forClass(QueueSource::class.java)
        screen.media.verify { MediaManager.startQueue(any(), songs.capture(), start.capture(), source.capture()) }
        return Triple(songs.value.map { it.id }, start.value, source.value)
    }

    @Test
    fun aSongTapPlaysItsListFromIt() {
        clicks().onMediaClick(Bundle().apply {
            putParcelableArrayList(Constants.TRACKS_OBJECT, arrayListOf(song("a"), song("b"), song("c")))
            putInt(Constants.ITEM_POSITION, 2)
        })
        screen.idle()

        val (ids, start, source) = queued()
        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals(2, start)
        assertEquals(QueueSource.tappedSong(song("c")), source)
    }

    @Test
    fun aMixTapStartsAnInstantMixOfTheSong() {
        clicks().onMediaClick(Bundle().apply {
            putBoolean(Constants.MEDIA_MIX, true)
            putParcelable(Constants.TRACK_OBJECT, song("a"))
        })
        screen.idle()

        screen.media.verify { MediaManager.startInstantMix(any(), any(), eq(20), any(), any(), any()) }
    }

    @Test
    fun bestOfPlaysTheArtistsTopSongs() {
        clicks().onArtistClick(Bundle().apply {
            putBoolean(Constants.MEDIA_BEST_OF, true)
            putParcelable(Constants.ARTIST_OBJECT, artist())
        })
        untilQueued()

        val (ids, start, source) = queued()
        assertEquals(listOf("s2", "s1"), ids)
        assertEquals(0, start)
        assertEquals(QueueSource.Type.ARTIST_TOP, source.type)
        assertEquals("miles", source.id)
    }

    @Test
    fun anArtistMixTapStartsTheArtistsMixAsTheArtistPageDoes() {
        // Artist mixes (was "Radio stations", 2026-11-07): the same mix as the artist page's Mix button,
        // not the top songs that Best of plays
        clicks().onArtistClick(Bundle().apply {
            putBoolean(Constants.MEDIA_MIX, true)
            putParcelable(Constants.ARTIST_OBJECT, artist())
        })
        screen.idle()

        screen.media.verify { MediaManager.startArtistMix(any(), any(), any(), any(), any()) }
        screen.media.verify({ MediaManager.startQueue(any(), any<List<Child>>(), anyInt(), any()) }, org.mockito.Mockito.never())
    }

    @Test
    fun anArtistTapOpensItsPage() {
        clicks().onArtistClick(Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist()) })
        screen.idle()
        assertEquals(R.id.artistPageFragment, screen.destination)
        screen.media.verify({ MediaManager.startQueue(any(), any<List<Child>>(), anyInt(), any()) }, org.mockito.Mockito.never())
    }

    @Test
    fun anAlbumTapOpensItsPage() {
        clicks().onAlbumClick(Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "kob"; name = "Kind of Blue" }) })
        screen.idle()
        assertEquals(R.id.albumPageFragment, screen.destination)
    }

    @Test
    fun aPlaylistTapOpensItsPage() {
        clicks().onPlaylistClick(Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p1").apply { name = "Mine" }) })
        screen.idle()
        assertEquals(R.id.playlistPageFragment, screen.destination)
    }

    @Test
    fun aDecadeTapOpensItsSongs() {
        clicks().onYearClick(Bundle().apply { putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR) })
        screen.idle()
        assertEquals(R.id.songListPageFragment, screen.destination)
    }

    @Test
    fun aLongPressOnASongOpensItsSheet() {
        clicks().onMediaLongClick(Bundle().apply { putParcelable(Constants.TRACK_OBJECT, song("a")) })
        screen.idle()
        assertEquals(R.id.songBottomSheetDialog, screen.destination)
    }
}
