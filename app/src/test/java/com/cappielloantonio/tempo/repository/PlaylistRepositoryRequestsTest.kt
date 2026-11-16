package com.cappielloantonio.tempo.repository

import android.content.Context
import android.content.res.Resources
import android.widget.Toast
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Observer
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.subsonic.models.PlaylistWithSongs
import com.cappielloantonio.tempo.subsonic.models.Playlists
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer

class PlaylistRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var toasts: MockedStatic<Toast>
    private lateinit var repository: PlaylistRepository

    // The string resource of every failure toast, and the count of every "added" toast
    private val failures = mutableListOf<Int>()
    private val added = mutableListOf<Int>()
    private var changes = 0
    private val countChanges = Observer<Int> { changes++ }

    @Before
    fun setUp() {
        server = FakeSubsonic()
        database = FakeDatabase()
        // The pins are kept per login, which the repository reads
        com.cappielloantonio.tempo.testing.FakePreferences.installOn(server.app)

        val resources = mock(Resources::class.java)
        `when`(resources.getQuantityString(anyInt(), anyInt(), anyInt())).thenAnswer {
            added.add(it.getArgument(1))
            "added"
        }
        val context = mock(Context::class.java)
        `when`(context.resources).thenReturn(resources)
        server.app.`when`<Context> { App.getContext() }.thenReturn(context)

        val toast = mock(Toast::class.java)
        toasts = mockStatic(Toast::class.java, Answer {
            val message = it.arguments.getOrNull(1)
            if (message is Int) failures.add(message)
            toast
        })

        PlaylistRepository.forgetPlaylists()
        repository = PlaylistRepository()
        PlaylistRepository.getPlaylistsChanged().observeForever(countChanges)
        changes = 0
    }

    @After
    fun tearDown() {
        PlaylistRepository.getPlaylistsChanged().removeObserver(countChanges)
        toasts.close()
        database.close()
        server.close()
    }

    private fun playlist(id: String) = Playlist(id)

    private fun ids(count: Int, prefix: String = "s") = (1..count).map { "$prefix$it" }

    @Test
    fun playlistsAnswerTheList() {
        val playlists = repository.getPlaylists(false, -1)
        assertFalse(playlists.isInitialized)

        server.only("getPlaylists").reply { it.playlists = Playlists(listOf(playlist("a"), playlist("b"))) }

        assertEquals(listOf("a", "b"), playlists.value?.map { it.id })
    }

    // Code review 2026-11-11, Q5: the pins made before pins kept their login become this login's
    // once its server lists them
    @Test
    fun theServersPlaylistsClaimThePinsThatHaveNoLogin() {
        com.cappielloantonio.tempo.util.Preferences.setServerId("srv")
        com.cappielloantonio.tempo.util.Preferences.setUser("ann")

        repository.getPlaylists(false, -1)
        server.only("getPlaylists").reply { it.playlists = Playlists(listOf(playlist("a"), playlist("b"))) }

        org.mockito.Mockito.verify(database.dao(com.cappielloantonio.tempo.database.dao.PlaylistDao::class.java)).claim(setOf("a", "b"), "srv", "ann")
    }

    @Test
    fun aRandomSampleIsCappedAtTheSize() {
        val playlists = repository.getPlaylists(true, 1)

        server.only("getPlaylists").reply { it.playlists = Playlists(mutableListOf(playlist("a"), playlist("b"))) }

        assertEquals(1, playlists.value?.size)
    }

    @Test
    fun playlistsAnswerEmptyWhenThereAreNoneAndNullWhenTheRequestFails() {
        val failed = repository.getPlaylists(false, -1)
        server.only("getPlaylists").fail()

        // A failure isn't kept: the next list asks again
        val none = repository.getPlaylists(false, -1)
        server.last("getPlaylists").reply { it.playlists = Playlists() }

        assertEquals(2, server.count("getPlaylists"))
        // v1 review VM-3: a failure answered an empty list, read as "no playlists"
        assertTrue(failed.isInitialized)
        assertEquals(null, failed.value)
        assertEquals(emptyList<Playlist>(), none.value)
    }

    // Review of fix/v1-mediums: VM-3 left the non-smart lists out, so offline Library hid its playlists
    // and the chooser said "No playlists created"
    @Test
    fun ordinaryPlaylistsAnswerNullWhenTheRequestFails() {
        val direct = java.util.concurrent.Executor { it.run() }
        SmartPlaylistRepository.install(SmartPlaylistRepository({ null }, direct, direct, { 0L }))
        try {
            val failed = repository.getOrdinaryPlaylists(false, -1, true)
            server.only("getPlaylists").fail()

            assertTrue(failed.isInitialized)
            assertEquals(null, failed.value)
        } finally {
            SmartPlaylistRepository.install(null)
        }
    }

    @Test
    fun listsAskingTogetherShareOneRequest() {
        // Home's pinned playlists and Library's sample, on a cold start
        val all = repository.getPlaylists(false, -1)
        val sample = PlaylistRepository().getPlaylists(true, 1)

        server.only("getPlaylists").reply { it.playlists = Playlists(mutableListOf(playlist("a"), playlist("b"))) }

        assertEquals(listOf("a", "b"), all.value?.map { it.id })
        assertEquals(1, sample.value?.size)
    }

    @Test
    fun anAnswerServesTheListsAskingSoonAfter() {
        repository.getPlaylists(false, -1)
        server.only("getPlaylists").reply { it.playlists = Playlists(mutableListOf(playlist("a"), playlist("b"))) }

        // Home and Library shown again
        val again = repository.getPlaylists(true, 10)

        assertEquals(1, server.count("getPlaylists"))
        assertEquals(setOf("a", "b"), again.value?.map { it.id }?.toSet())
    }

    @Test
    fun aSampleDoesNotReorderTheSharedAnswer() {
        val first = repository.getPlaylists(false, -1)
        server.only("getPlaylists").reply { it.playlists = Playlists((1..20).map { playlist("p$it") }.toMutableList()) }

        repeat(5) { repository.getPlaylists(true, 3) }
        val all = repository.getPlaylists(false, -1)

        assertEquals((1..20).map { "p$it" }, all.value?.map { it.id })
        assertEquals((1..20).map { "p$it" }, first.value?.map { it.id })
    }

    @Test
    fun aChangeMadeInTheAppIsSeenByTheNextList() {
        repository.getPlaylists(false, -1)
        server.only("getPlaylists").reply { it.playlists = Playlists(mutableListOf(playlist("a"))) }

        repository.deletePlaylist("a")
        server.only("deletePlaylist").reply { }
        val after = repository.getPlaylists(false, -1)
        server.last("getPlaylists").reply { it.playlists = Playlists() }

        assertEquals(2, server.count("getPlaylists"))
        assertEquals(emptyList<Playlist>(), after.value)
    }

    @Test
    fun anEmptyPlaylistAnswersAnEmptyList() {
        val songs = repository.getPlaylistSongs("p")
        val failed = repository.getPlaylistSongs("q")

        server.calls("getPlaylist")[0].reply { it.playlist = PlaylistWithSongs("p") }
        server.calls("getPlaylist")[1].fail()

        // An empty playlist is an empty list; one that couldn't be loaded is null
        assertEquals(emptyList<Child>(), songs.value)
        assertTrue(failed.isInitialized)
        assertNull(failed.value)
    }

    @Test
    fun songsAreAddedABatchAtATimeThenConfirmed() {
        repository.addSongsToPlaylist("p", null, ids(150))

        val first = server.only("updatePlaylist")
        assertEquals("p", first.arg<String>(0))
        assertNull(first.arg<Boolean>(2))
        assertEquals(100, first.arg<List<String>>(3).size)
        first.reply { }

        val second = server.last("updatePlaylist")
        assertEquals(ids(150).subList(100, 150), second.arg<List<String>>(3))
        assertEquals(0, changes)
        second.reply { }

        assertEquals(1, changes)
        assertEquals(listOf(150), added)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun addingToAPublicPlaylistKeepsItPublic() {
        repository.addSongsToPlaylist("p", true, ids(1))

        assertEquals(true, server.only("updatePlaylist").arg<Boolean>(2))
    }

    @Test
    fun aRefusedBatchStopsTheAddWithAToast() {
        repository.addSongsToPlaylist("p", null, ids(150))

        server.only("updatePlaylist").refuse(50, "not allowed")

        assertEquals(1, server.count("updatePlaylist"))
        assertEquals(listOf(R.string.playlist_chooser_dialog_toast_add_failure), failures)
        assertEquals(0, changes)
    }

    @Test
    fun aRefusedLaterBatchStillRefreshesTheListsForTheOnesAdded() {
        repository.addSongsToPlaylist("p", null, ids(150))

        server.only("updatePlaylist").reply { }
        server.last("updatePlaylist").refuse(50, "not allowed")

        assertEquals(listOf(R.string.playlist_chooser_dialog_toast_add_failure), failures)
        // The first 100 are in the playlist: its song count and the shared list must be asked again
        assertEquals(1, changes)
        assertTrue(added.isEmpty())
    }

    @Test
    fun aNewPlaylistGetsItsFirstBatchThenTheRest() {
        repository.createPlaylist("Mix", ids(120), true)

        val create = server.only("createPlaylist")
        assertNull(create.arg<String>(0))
        assertEquals("Mix", create.arg<String>(1))
        assertEquals(100, create.arg<List<String>>(2).size)
        create.reply { it.playlist = PlaylistWithSongs("new") }

        val rest = server.only("updatePlaylist")
        assertEquals("new", rest.arg<String>(0))
        assertEquals(true, rest.arg<Boolean>(2))
        assertEquals(20, rest.arg<List<String>>(3).size)
        rest.reply { }

        assertEquals(1, changes)
    }

    @Test
    fun aPublicPlaylistThatFitsOneBatchIsMadePublicAfterwards() {
        repository.createPlaylist("Mix", ids(3), true)
        server.only("createPlaylist").reply { it.playlist = PlaylistWithSongs("new") }

        val publish = server.only("updatePlaylist")
        assertEquals(true, publish.arg<Boolean>(2))
        assertNull(publish.arg<List<String>>(3))
        publish.reply { }

        assertEquals(1, changes)
    }

    @Test
    fun aServerThatDoesNotReturnTheNewPlaylistGetsOnlyTheFirstBatch() {
        repository.createPlaylist("Mix", ids(120), false)

        server.only("createPlaylist").reply { }

        assertEquals(0, server.count("updatePlaylist"))
        assertEquals(1, changes)
    }

    @Test
    fun aFailedCreateShowsAToast() {
        repository.createPlaylist("Mix", ids(1), false)

        server.only("createPlaylist").fail()

        assertEquals(listOf(R.string.playlist_editor_dialog_action_save_failure), failures)
    }

    @Test
    fun removingASongReportsTheOutcome() {
        val outcomes = mutableListOf<Boolean>()
        repository.removeSongFromPlaylist("p", null, 4) { outcomes.add(it) }
        repository.removeSongFromPlaylist("p", null, 5) { outcomes.add(it) }

        val first = server.calls("updatePlaylist")[0]
        assertEquals(listOf(4), first.arg<List<Int>>(4))
        first.reply { }
        server.calls("updatePlaylist")[1].refuse(50, "no")

        assertEquals(listOf(true, false), outcomes)
        assertEquals(1, changes)
        assertEquals(listOf(R.string.playlist_chooser_dialog_toast_remove_failure), failures)
    }

    @Test
    fun renamingReplacesTheSongsInPlace() {
        var renamed = false
        repository.renameAndReplaceSongs("p", "New name", true, arrayListOf("a", "b"), Runnable { renamed = true })

        val rename = server.only("updatePlaylist")
        assertEquals("New name", rename.arg<String>(1))
        assertEquals(true, rename.arg<Boolean>(2))
        rename.reply { }

        assertTrue(renamed)
        assertEquals(1, changes)
        val replace = server.only("createPlaylist")
        assertEquals("p", replace.arg<String>(0))
        assertEquals(listOf("a", "b"), replace.arg<List<String>>(2))
    }

    @Test
    fun renamingWithoutLoadedSongsOnlyRenames() {
        repository.renameAndReplaceSongs("p", "New name", null, null, null)

        server.only("updatePlaylist").reply { }

        assertEquals(0, server.count("createPlaylist"))
        assertEquals(0, server.count("getPlaylist"))
    }

    // v1 review NET-5: every index went into one address (songIndexToRemove=N per song), over a
    // proxy's 8 KB limit past about 350 songs. The first fix sent createPlaylist with the id and no
    // songs, which Navidrome answers ok but ignores (emulator, 2026-11-08: the playlist kept its
    // songs). Now the indexes go in a form, as savePlayQueue's do (NET-4): no address limit
    @Test
    fun emptyingAPlaylistRemovesEveryIndexInAForm() {
        repository.renameAndReplaceSongs("p", "Name", null, arrayListOf(), null)
        server.only("updatePlaylist").reply { }

        server.only("getPlaylist").reply {
            it.playlist = PlaylistWithSongs("p").apply { entries = listOf(Child("a"), Child("b"), Child("a")) }
        }

        val remove = server.last("updatePlaylist")
        assertEquals(2, server.count("updatePlaylist"))
        assertEquals(0, server.count("createPlaylist"))
        assertEquals("p", remove.arg<String>(0))
        assertEquals(listOf(0, 1, 2), remove.arg<List<Int>>(1))
        val method = PlaylistServiceMethods.named("removeAllSongs")
        assertTrue(method.isAnnotationPresent(retrofit2.http.FormUrlEncoded::class.java))
        assertEquals("updatePlaylist", method.getAnnotation(retrofit2.http.POST::class.java)?.value)

        remove.reply { }
        assertEquals(2, changes)
    }

    @Test
    fun aPlaylistAlreadyEmptyOnTheServerSendsNoRemoval() {
        repository.renameAndReplaceSongs("p", "Name", null, arrayListOf(), null)
        server.only("updatePlaylist").reply { }

        server.only("getPlaylist").reply { it.playlist = PlaylistWithSongs("p") }

        assertEquals(1, server.count("updatePlaylist"))
        assertEquals(2, changes)
        assertEquals(emptyList<Int>(), failures)
    }

    @Test
    fun aRefusedEmptyingSaysSo() {
        repository.renameAndReplaceSongs("p", "Name", null, arrayListOf(), null)
        server.only("updatePlaylist").reply { }
        server.only("getPlaylist").reply { it.playlist = PlaylistWithSongs("p").apply { entries = listOf(Child("a")) } }

        server.last("updatePlaylist").refuse(50, "not allowed")

        assertEquals(listOf(R.string.playlist_editor_dialog_action_save_failure), failures)
        assertEquals(1, changes)
    }

    @Test
    fun anEmptyingWhoseSongsCantBeReadSaysSo() {
        repository.renameAndReplaceSongs("p", "Name", null, arrayListOf(), null)
        server.only("updatePlaylist").reply { }

        server.only("getPlaylist").fail()

        assertEquals(listOf(R.string.playlist_editor_dialog_action_save_failure), failures)
        assertEquals(1, server.count("updatePlaylist"))
    }

    private object PlaylistServiceMethods {
        fun named(name: String) = com.cappielloantonio.tempo.subsonic.api.playlist.PlaylistService::class.java.methods.single { it.name == name }
    }

    @Test
    fun deletingAPlaylistTellsTheLists() {
        repository.deletePlaylist("p")

        server.only("deletePlaylist").reply { }

        assertEquals(1, changes)
    }

    @Test
    fun aDeletedPlaylistIsUnpinnedFromHome() {
        repository.deletePlaylist("p")

        server.only("deletePlaylist").reply { }

        // For the login that deleted it (and a pin of it from before pins had one)
        org.mockito.Mockito.verify(database.dao(com.cappielloantonio.tempo.database.dao.PlaylistDao::class.java))
            .delete(org.mockito.ArgumentMatchers.eq("p"), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString())
    }

    @Test
    fun aRefusedDeleteShowsAToast() {
        repository.deletePlaylist("p")

        server.only("deletePlaylist").httpError(500)

        assertEquals(0, changes)
        assertEquals(listOf(R.string.playlist_editor_dialog_action_delete_failure), failures)
        // Still on the server, so still pinned
        org.mockito.Mockito.verify(database.dao(com.cappielloantonio.tempo.database.dao.PlaylistDao::class.java), org.mockito.Mockito.never())
            .delete(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString())
    }

    @Test
    fun visibilityIsOnlyEverSentAsTrue() {
        assertEquals(true, PlaylistRepository.keepVisibility(true))
        assertNull(PlaylistRepository.keepVisibility(false))
        assertNull(PlaylistRepository.keepVisibility(null))
    }
}
