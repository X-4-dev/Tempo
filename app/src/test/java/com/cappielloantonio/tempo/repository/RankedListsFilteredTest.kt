package com.cappielloantonio.tempo.repository

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.LiveData
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.PlayQueue
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.subsonic.models.PlaylistWithSongs
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.viewmodel.HomeViewModel
import com.cappielloantonio.tempo.viewmodel.PlaylistEditorViewModel
import com.cappielloantonio.tempo.viewmodel.PlaylistPageViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * Lists the server ranks (most played, starred, top songs, mixes, playlists) show only what the
 * local copy has (plan deviation 22), in the server's order; a playlist keeps the server's
 * positions for what is sent back.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RankedListsFilteredTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var library: InMemoryLibrary

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        server.app.`when`<android.content.Context> { com.cappielloantonio.tempo.App.getContext() }.thenReturn(app)
        Preferences.setServerId("srv-1")
        database = FakeDatabase()
        // Synced: ar1, al1 and s1 to s3. The server also knows arX, alX and sX.
        library = InMemoryLibrary()
        library.seed {
            artist(ArtistRow(id = "ar1", name = "Artist", sortName = "artist"))
            album(AlbumRow(id = "al1", name = "Album", albumArtistId = "ar1"))
            (1..3).forEach { song(SongRow(id = "s$it", albumId = "al1", title = "Song $it")) }
        }
    }

    @After
    fun tearDown() {
        library.close()
        database.close()
        server.close()
        FreshProcess.reset()
    }

    private fun song(id: String) = Child(id).apply { title = "Song $id" }

    private fun album(id: String) = AlbumID3().apply { this.id = id; name = "Album $id" }

    private fun artist(id: String) = ArtistID3().apply { this.id = id; name = "Artist $id"; coverArtId = "cover-$id" }

    private fun <T> last(live: LiveData<T>): T? {
        var value: T? = null
        live.observeForever { value = it }
        library.idle()
        return value
    }

    private fun idle() = library.idle()

    @Test
    fun mostPlayedShowsOnlySyncedAlbums() {
        val mostPlayed = AlbumRepository().getAlbums("frequent", 20, null, null)
        server.only("getAlbumList2").reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("alX"), album("al1")) } }

        assertEquals(listOf("al1"), last(mostPlayed)!!.map { it.id })
    }

    @Test
    fun starredItemsShowOnlySyncedOnes() {
        val albums = AlbumRepository().getStarredAlbums(false, -1)
        val artists = ArtistRepository().getStarredArtists(false, -1)
        val songs = SongRepository().getStarredSongs(false, -1)
        val sample = SongRepository().getStarredSongs(true, 2)
        // Before any listening check: the local copy is asked first, then the server
        library.idle()
        server.only("getStarred2").reply {
            it.starred2 = Starred2().apply {
                this.albums = listOf(album("alX"), album("al1"))
                this.artists = listOf(artist("arX"), artist("ar1"))
                this.songs = listOf(song("sX"), song("s2"), song("s1"), song("sY"))
            }
        }

        assertEquals(listOf("al1"), last(albums)!!.map { it.id })
        assertEquals(listOf("ar1"), last(artists)!!.map { it.id })
        assertEquals(listOf("s2", "s1"), last(songs)!!.map { it.id })
        // Sampled among the synced ones: two of two, not two of four with the unsynced dropped after
        assertEquals(setOf("s1", "s2"), last(sample)!!.map { it.id }.toSet())
    }

    @Test
    fun theGenreMixReadsTheLocalCopy() {
        // Task 4.3: an unknown genre has nothing. The other mixes and top songs read the synced artist
        // data, which holds synced ids only by its readers (LocalArtistDataTest)
        val genreMix = SongRepository().getRandomSampleWithGenre(20, null, null, "Polka")

        assertEquals(emptyList<Child>(), last(genreMix))
    }

    private fun playlist() = Playlist("pl").apply { name = "Mix tape" }

    private fun replyPlaylist(vararg ids: String) =
        server.last("getPlaylist").reply { it.playlist = PlaylistWithSongs("pl").apply { entries = ids.map(::song) } }

    @Test
    fun aPlaylistShowsOnlySyncedSongsInItsOrder() {
        val page = PlaylistPageViewModel(app)
        page.setPlaylist(playlist())
        val songs = page.playlistSongLiveList
        replyPlaylist("s3", "sX", "s1")

        assertEquals(listOf("s3", "s1"), last(songs)!!.map { it.id })
    }

    @Test
    fun removingASongFromAFilteredPlaylistRemovesThatSong() {
        val page = PlaylistPageViewModel(app)
        page.setPlaylist(playlist())
        val songs = page.playlistSongLiveList
        replyPlaylist("s1", "sX", "s2")
        val shown = last(songs)!!

        // s2 is the second row, but the third song of the playlist on the server
        assertEquals(2, page.indexInPlaylist(shown[1]))
        assertEquals(0, page.indexInPlaylist(shown[0]))
        page.removeSong(page.indexInPlaylist(shown[1]), null)
        val update = server.only("updatePlaylist")
        assertEquals(listOf(2), update.arg<List<Int>>(4))
        update.reply { }
        idle()

        assertEquals(listOf("s1"), last(songs)!!.map { it.id })
        assertEquals(0, page.indexInPlaylist(last(songs)!![0]))
    }

    @Test
    fun savingAnEditedPlaylistKeepsHiddenSongsInTheirPlaces() {
        val editor = PlaylistEditorViewModel(app)
        editor.setPlaylistToEdit(playlist())
        val songs = editor.playlistSongLiveList
        replyPlaylist("s1", "sX", "s2", "s3")
        val (s1, _, s3) = last(songs)!!.toList()
        assertEquals(listOf("s1", "s2", "s3"), last(songs)!!.map { it.id })

        // Remove s2, then move s3 first
        editor.removeFromPlaylistSongLiveList(1)
        editor.orderPlaylistSongLiveListAfterSwap(listOf(s3, s1))
        editor.updatePlaylist("Mix tape", false)
        server.only("updatePlaylist").reply { }
        idle()

        assertEquals(listOf("s3", "sX", "s1"), server.only("createPlaylist").arg<List<String>>(2))
    }

    @Test
    fun downloadingAPlaylistGetsItsShownSongs() {
        val page = PlaylistPageViewModel(app)
        page.setPlaylist(playlist())
        replyPlaylist("sX", "s2")

        // The download menu downloads the page's list
        assertEquals(listOf("s2"), last(page.playlistSongLiveList)!!.map { it.id })
    }

    @Test
    fun homesMadeForYouShowsOnlySyncedSongs() {
        val madeForYou = com.cappielloantonio.tempo.testing.Sections.observed(HomeViewModel(app)).getStarredTracksSample()
        library.idle()
        server.only("getStarred2").reply { it.starred2 = Starred2().apply { songs = listOf(song("sX"), song("s3"), song("sY")) } }

        assertEquals(listOf("s3"), last(madeForYou)!!.map { it.id })
    }

    @Test
    fun theSavedQueueIsNotFiltered() {
        val queue = QueueRepository().playQueue
        server.only("getPlayQueue").reply { it.playQueue = PlayQueue().apply { entries = listOf(song("sX"), song("s1")) } }

        assertEquals(listOf("sX", "s1"), last(queue)!!.entries!!.map { it.id })
    }
}
