package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Directory
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.util.StarredSync
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.Executor

class StarredSyncRepositoryTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var mainThread: Executor

    @Before
    fun setUp() {
        server = FakeSubsonic()
        ArtistRepository.forgetArtists()
        mainThread = ArtistRepository.rememberedAnswers
        ArtistRepository.rememberedAnswers = Executor { it.run() }
    }

    @After
    fun tearDown() {
        ArtistRepository.rememberedAnswers = mainThread
        ArtistRepository.forgetArtists()
        server.close()
    }

    private fun summary(groups: List<StarredSync.Group>?) = groups?.map { group -> "${group.name}: " + group.songs.joinToString(",") { it.id } }

    @Test
    fun eachStarredTrackIsItsOwnGroup() {
        val groups = StarredSyncRepository().getGroups(StarredSync.Kind.TRACKS)

        server.only("getStarred2").reply {
            it.starred2 = Starred2().apply { songs = listOf(Child(id = "1", title = "One"), Child(id = "2", title = "Two")) }
        }

        assertEquals(listOf("One: 1", "Two: 2"), summary(groups.value))
    }

    @Test
    fun eachStarredAlbumIsAGroupOfItsTracksInTheStarredOrder() {
        val groups = StarredSyncRepository().getGroups(StarredSync.Kind.ALBUMS)

        server.only("getStarred2").reply {
            it.starred2 = Starred2().apply {
                albums = listOf(AlbumID3().apply { id = "a"; name = "A" }, AlbumID3().apply { id = "b"; name = "B" })
            }
        }
        val albums = server.calls("getAlbum")
        albums[1].reply { it.album = AlbumWithSongsID3().apply { songs = listOf(Child(id = "b1")) } }
        assertFalse(groups.isInitialized)
        albums[0].reply { it.album = AlbumWithSongsID3().apply { songs = listOf(Child(id = "a1"), Child(id = "a2")) } }

        assertEquals(listOf("A: a1,a2", "B: b1"), summary(groups.value))
    }

    @Test
    fun eachStarredArtistIsAGroupOfTheirOwnTracks() {
        val groups = StarredSyncRepository().getGroups(StarredSync.Kind.ARTISTS)

        server.only("getStarred2").reply {
            it.starred2 = Starred2().apply { artists = listOf(ArtistID3().apply { id = "ar"; name = "Artist" }) }
        }
        server.only("getArtist").reply {
            it.artist = ArtistWithAlbumsID3().apply { id = "ar"; name = "Artist"; albums = listOf(AlbumID3().apply { id = "x" }) }
        }
        server.only("getAlbum").reply {
            it.album = AlbumWithSongsID3().apply { songs = listOf(Child(id = "own", artistId = "ar"), Child(id = "guest", artistId = "other")) }
        }

        assertEquals(listOf("Artist: own"), summary(groups.value))
    }

    @Test
    fun nothingStarredOrNoServerIsNoGroups() {
        val none = StarredSyncRepository().getGroups(StarredSync.Kind.ALBUMS)
        val failed = StarredSyncRepository().getGroups(StarredSync.Kind.ARTISTS)

        server.calls("getStarred2")[0].reply { it.starred2 = Starred2() }
        server.calls("getStarred2")[1].fail()

        assertEquals(emptyList<String>(), summary(none.value))
        assertEquals(emptyList<String>(), summary(failed.value))
    }

    @Test
    fun aFolderTreeIsReadUpToTheCap() {
        var songs: List<Child>? = null
        DirectoryRepository().getFolderSongs("root") { songs = it }

        // A root with more subfolders than the cap, each answering with one song
        server.only("getMusicDirectory").reply {
            it.directory = Directory().apply {
                children = (1..DirectoryRepository.MAX_FOLDERS + 50).map { n -> Child(id = "d$n", isDir = true, title = "%05d".format(n)) }
            }
        }
        val subfolders = server.calls("getMusicDirectory").drop(1)
        subfolders.forEach { call -> call.reply { it.directory = Directory().apply { children = listOf(Child(id = "song in " + call.arg<String>(0))) } } }

        // The root counts as one of the folders read
        assertEquals(DirectoryRepository.MAX_FOLDERS - 1, subfolders.size)
        assertEquals(DirectoryRepository.MAX_FOLDERS - 1, songs?.size)
        assertEquals("song in d1", songs?.first()?.id)
    }
}
