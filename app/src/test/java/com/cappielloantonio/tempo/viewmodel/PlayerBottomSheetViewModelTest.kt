package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.LyricsCache
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.FavoriteRepository
import com.cappielloantonio.tempo.repository.LyricsRepository
import com.cappielloantonio.tempo.repository.OpenRepository
import com.cappielloantonio.tempo.repository.QueueRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.repository.StarredSyncRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Line
import com.cappielloantonio.tempo.subsonic.models.LyricsList
import com.cappielloantonio.tempo.subsonic.models.StructuredLyrics
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * The player sheet: the playing song's details (asked once per track, a late answer for an earlier
 * track dropped), its lyrics (server answer against the saved copy, once per track), and the
 * saved play queue.
 */
class PlayerBottomSheetViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val constructions = mutableListOf<MockedConstruction<*>>()

    private val songRequests = mutableListOf<Pair<String, MutableLiveData<Child>>>()
    private val albumRequests = mutableListOf<Pair<String, MutableLiveData<AlbumID3>>>()
    private val artistRequests = mutableListOf<Pair<String, MutableLiveData<ArtistID3>>>()
    private val lyricsRequests = mutableListOf<Pair<String, MutableLiveData<String>>>()
    private val structuredRequests = mutableListOf<Pair<String, MutableLiveData<LyricsList>>>()
    private val savedLyrics = mutableMapOf<String, MutableLiveData<LyricsCache>>()
    private var queueMedia = listOf<Child>()
    private var starredNow = true

    private lateinit var viewModel: PlayerBottomSheetViewModel

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
        fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
    }

    private val owner = Owner()

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        constructions += mockConstruction(SongRepository::class.java) { repository, _ ->
            `when`(repository.getSong(anyString())).thenAnswer { (it.getArgument<String>(0) to MutableLiveData<Child>()).also(songRequests::add).second }
            `when`(repository.getSongLyrics(any())).thenAnswer { (it.getArgument<Child>(0).id to MutableLiveData<String>()).also(lyricsRequests::add).second }
            `when`(repository.getInstantMix(anyString(), anyInt())).thenAnswer { MutableLiveData<List<Child>>() }
        }
        constructions += mockConstruction(AlbumRepository::class.java) { repository, _ ->
            `when`(repository.getAlbum(anyString())).thenAnswer { (it.getArgument<String>(0) to MutableLiveData<AlbumID3>()).also(albumRequests::add).second }
        }
        constructions += mockConstruction(ArtistRepository::class.java) { repository, _ ->
            `when`(repository.getArtist(anyString())).thenAnswer { (it.getArgument<String>(0) to MutableLiveData<ArtistID3>()).also(artistRequests::add).second }
        }
        constructions += mockConstruction(OpenRepository::class.java) { repository, _ ->
            `when`(repository.getLyricsBySongId(anyString())).thenAnswer { (it.getArgument<String>(0) to MutableLiveData<LyricsList>()).also(structuredRequests::add).second }
        }
        constructions += mockConstruction(LyricsRepository::class.java) { repository, _ ->
            `when`(repository.observeLyrics(anyString())).thenAnswer { savedLyrics.getOrPut(it.getArgument(0)) { MutableLiveData() } }
        }
        constructions += mockConstruction(QueueRepository::class.java) { repository, _ ->
            `when`(repository.media).thenAnswer { queueMedia }
        }
        constructions += mockConstruction(FavoriteRepository::class.java) { repository, _ ->
            `when`(repository.toggleSong(any())).thenAnswer { starredNow }
        }
        constructions += mockConstruction(StarredSyncRepository::class.java)

        viewModel = PlayerBottomSheetViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        constructions.reversed().forEach { it.close() }
        app.close()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> repository(type: Class<T>): T =
        constructions.first { it.constructed().firstOrNull()?.let(type::isInstance) == true }.constructed().single() as T

    private fun song(id: String) = Child(id).apply { title = "Title $id"; artist = "Artist $id" }

    private fun play(id: String, type: String = Constants.MEDIA_TYPE_MUSIC, by: LifecycleOwner = owner) =
        viewModel.setLiveMedia(by, type, id)

    private fun savedCopy(id: String, lyrics: String) {
        savedLyrics.getOrPut(id) { MutableLiveData() }.value = LyricsCache(id, lyrics = lyrics)
    }

    private fun insertedLyrics(): LyricsCache {
        val captor = ArgumentCaptor.forClass(LyricsCache::class.java)
        verify(repository(LyricsRepository::class.java)).insert(captor.capture())
        return captor.value
    }

    // ---- The playing song's details ------------------------------------------------------------

    @Test
    fun theSameTrackReportedAgainIsAskedForOnce() {
        // The player reports the metadata more than once per track
        repeat(3) {
            play("s1")
            viewModel.setLiveAlbum(owner, Constants.MEDIA_TYPE_MUSIC, "al-1")
            viewModel.setLiveArtist(owner, Constants.MEDIA_TYPE_MUSIC, "ar-1")
        }

        assertEquals(listOf("s1"), songRequests.map { it.first })
        assertEquals(listOf("al-1"), albumRequests.map { it.first })
        assertEquals(listOf("ar-1"), artistRequests.map { it.first })
    }

    @Test
    fun aLateAnswerForThePreviousTrackIsDropped() {
        play("s1")
        play("s2")

        songRequests[0].second.value = song("s1")
        assertNull(viewModel.liveMedia.value)

        songRequests[1].second.value = song("s2")
        assertEquals("s2", viewModel.liveMedia.value!!.id)
    }

    @Test
    fun aLateAlbumOrArtistForThePreviousTrackIsDropped() {
        viewModel.setLiveAlbum(owner, Constants.MEDIA_TYPE_MUSIC, "al-1")
        viewModel.setLiveAlbum(owner, Constants.MEDIA_TYPE_MUSIC, "al-2")
        viewModel.setLiveArtist(owner, Constants.MEDIA_TYPE_MUSIC, "ar-1")
        viewModel.setLiveArtist(owner, Constants.MEDIA_TYPE_MUSIC, "ar-2")

        albumRequests[0].second.value = AlbumID3().apply { id = "al-1" }
        artistRequests[0].second.value = ArtistID3().apply { id = "ar-1" }
        assertNull(viewModel.liveAlbum.value)
        assertNull(viewModel.liveArtist.value)

        albumRequests[1].second.value = AlbumID3().apply { id = "al-2" }
        assertEquals("al-2", viewModel.liveAlbum.value!!.id)
    }

    @Test
    fun aPodcastEpisodeClearsTheSongWithoutAskingForOne() {
        play("s1")
        songRequests.single().second.value = song("s1")

        play("ep-1", Constants.MEDIA_TYPE_PODCAST)
        viewModel.setLiveAlbum(owner, Constants.MEDIA_TYPE_PODCAST, "ch-1")

        assertNull(viewModel.liveMedia.value)
        assertNull(viewModel.liveAlbum.value)
        assertEquals(1, songRequests.size)
        assertTrue(albumRequests.isEmpty())
    }

    // ---- Lyrics --------------------------------------------------------------------------------

    @Test
    fun theServersLyricsShowForTheSongPlaying() {
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        lyricsRequests.single().second.value = "la la la"

        assertEquals("la la la", viewModel.liveLyrics.value)
    }

    @Test
    fun detailsOfAnEarlierSongDontFetchItsLyrics() {
        play("s2")
        viewModel.refreshMediaInfo(owner, song("s1"))

        assertTrue(lyricsRequests.isEmpty())
    }

    @Test
    fun lyricsAreAskedForOncePerTrack() {
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        viewModel.refreshMediaInfo(owner, song("s1"))

        assertEquals(1, lyricsRequests.size)
    }

    @Test
    fun afterARotationTheLyricsAreAskedForAgain() {
        // The first request's observer went with the old activity; its answer would be lost
        val before = Owner()
        play("s1", by = before)
        viewModel.refreshMediaInfo(before, song("s1"))
        before.destroy()

        val after = Owner()
        play("s1", by = after)
        viewModel.refreshMediaInfo(after, song("s1"))
        lyricsRequests.last().second.value = "la la la"

        assertEquals(2, lyricsRequests.size)
        assertEquals("la la la", viewModel.liveLyrics.value)
    }

    @Test
    fun lateLyricsForThePreviousSongAreIgnored() {
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        play("s2")

        lyricsRequests.single().second.value = "s1's lyrics"
        assertNull(viewModel.liveLyrics.value)
    }

    @Test
    fun theSavedCopyShowsAtOnce() {
        // Also offline, where the song's details never load
        savedCopy("s1", "saved words")
        play("s1")

        assertEquals("saved words", viewModel.liveLyrics.value)
        assertTrue(viewModel.lyricsCachedState.value!!)
    }

    @Test
    fun theServersLyricsReplaceAndRefreshTheSavedCopy() {
        savedCopy("s1", "old words")
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        lyricsRequests.single().second.value = "new words"

        assertEquals("new words", viewModel.liveLyrics.value)
        val saved = insertedLyrics()
        assertEquals("s1", saved.songId)
        assertEquals("new words", saved.lyrics)
    }

    @Test
    fun anAnswerWithoutLyricsKeepsTheSavedCopy() {
        savedCopy("s1", "saved words")
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        lyricsRequests.single().second.value = "  "

        assertEquals("saved words", viewModel.liveLyrics.value)
        verify(repository(LyricsRepository::class.java), never()).insert(any())
    }

    @Test
    fun withAutoDownloadOnTheServersLyricsAreSaved() {
        store.edit().putBoolean("auto_download_lyrics", true).apply()
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        lyricsRequests.single().second.value = "la la la"

        val saved = insertedLyrics()
        assertEquals("la la la", saved.lyrics)
        assertEquals("Artist s1", saved.artist)
        assertEquals("Title s1", saved.title)
    }

    @Test
    fun withAutoDownloadOffAndNoSavedCopyNothingIsSaved() {
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        lyricsRequests.single().second.value = "la la la"

        verify(repository(LyricsRepository::class.java), never()).insert(any())
    }

    @Test
    fun aNewSongClearsThePreviousLyrics() {
        play("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        lyricsRequests.single().second.value = "s1's lyrics"

        play("s2")
        assertNull(viewModel.liveLyrics.value)
        assertFalse(viewModel.lyricsCachedState.value!!)
    }

    @Test
    fun theServerExtensionGivesTimedLyrics() {
        mockStatic(OpenSubsonicExtensionsUtil::class.java).use { extensions ->
            extensions.`when`<Boolean> { OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable() }.thenReturn(true)
            play("s1")
            viewModel.refreshMediaInfo(owner, song("s1"))
        }
        val timed = LyricsList().apply {
            structuredLyrics = listOf(StructuredLyrics().apply {
                synced = true
                line = listOf(Line().apply { start = 1_000; value = "first line" })
            })
        }
        structuredRequests.single().second.value = timed

        assertTrue(lyricsRequests.isEmpty())
        assertSame(timed, viewModel.liveLyricsList.value)
        assertNull(viewModel.liveLyrics.value)
    }

    @Test
    fun theDownloadButtonSavesTheLyricsOnScreenWithTheSong() {
        play("s1")
        songRequests.single().second.value = song("s1")
        viewModel.refreshMediaInfo(owner, song("s1"))
        lyricsRequests.single().second.value = "la la la"

        assertTrue(viewModel.downloadCurrentLyrics())
        val saved = insertedLyrics()
        assertEquals("la la la", saved.lyrics)
        assertEquals("Artist s1", saved.artist)
    }

    @Test
    fun theDownloadButtonWithNoLyricsSavesNothing() {
        play("s1")

        assertFalse(viewModel.downloadCurrentLyrics())
        verify(repository(LyricsRepository::class.java), never()).insert(any())
    }

    // ---- Queue and favourite -------------------------------------------------------------------

    @Test
    fun theQueueIsSavedWithThePlayingSong() {
        queueMedia = listOf(song("s1"), song("s2"), song("s3"))
        play("s2")
        songRequests.single().second.value = song("s2")

        assertTrue(viewModel.savePlayQueue())
        verify(repository(QueueRepository::class.java)).savePlayQueue(listOf("s1", "s2", "s3"), "s2", 0)
    }

    @Test
    fun withNoSongPlayingTheQueueIsntSaved() {
        queueMedia = listOf(song("s1"))

        assertFalse(viewModel.savePlayQueue())
        verify(repository(QueueRepository::class.java), never()).savePlayQueue(any(), anyString(), anyLong())
    }

    @Test
    fun starringTheSongSyncsItWhenSyncIsOn() {
        val context = mock(Context::class.java)
        store.edit().putBoolean("sync_starred_tracks_for_offline_use", true).apply()
        val starred = song("s1")

        viewModel.setFavorite(context, starred)

        verify(repository(StarredSyncRepository::class.java)).syncSong(context, starred)
    }

    @Test
    fun unstarringTheSongDoesntSyncIt() {
        store.edit().putBoolean("sync_starred_tracks_for_offline_use", true).apply()
        starredNow = false

        viewModel.setFavorite(mock(Context::class.java), song("s1"))

        verify(repository(StarredSyncRepository::class.java), never()).syncSong(any(), any())
    }
}
