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
    }

    @After
    fun tearDown() {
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
    fun nothingStarredOrNoServerIsNoGroups() {
        val none = StarredSyncRepository().getGroups(StarredSync.Kind.ALBUMS)
        val failed = StarredSyncRepository().getGroups(StarredSync.Kind.ARTISTS)

        server.calls("getStarred2")[0].reply { it.starred2 = Starred2() }
        server.calls("getStarred2")[1].fail()

        assertEquals(emptyList<String>(), summary(none.value))
        assertEquals(emptyList<String>(), summary(failed.value))
    }
}
