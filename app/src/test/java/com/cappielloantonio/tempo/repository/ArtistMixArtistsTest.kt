package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.navidrome.SoundsLikeItem
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode
import retrofit2.Callback
import retrofit2.Response

/**
 * Home's Artist mixes: starred synced artists, narrowed to those AudioMuse has a profile for once
 * the "Sounds like" listing has synced (spec 2026-11-09 T3): the artist radio needs one.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistMixArtistsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val requests = mutableListOf<Callback<ApiResponse>>()
    private var loaders: MockedStatic<StarredLoader>? = null
    private var library: InMemoryLibrary? = null

    private fun setUp(ready: Set<Stage>) {
        val loader = StarredLoader({ requests.add(it) }, Runnable::run, { 0L })
        loaders = mockStatic(StarredLoader::class.java).also { it.`when`<StarredLoader> { StarredLoader.getInstance() }.thenReturn(loader) }
        library = InMemoryLibrary(ready).apply {
            stored(artists = listOf("ar1", "ar2", "ar3"))
            answerInPlace()
        }
    }

    @After
    fun tearDown() {
        library?.close()
        loaders?.close()
    }

    private fun mixArtists(): List<String> {
        val live = ArtistRepository().getArtistMixArtists(10)
        val body = ApiResponse().apply {
            subsonicResponse = SubsonicResponse().apply {
                starred2 = Starred2().apply { artists = listOf("ar1", "ar2", "ar3").map { id -> ArtistID3().apply { this.id = id; coverArtId = "c-$id" } } }
            }
        }
        requests.single().onResponse(null, Response.success(body))
        return live.value!!.map { it.id!! }.sorted()
    }

    @Test
    fun artistMixesSampleAllStarredArtistsBeforeSoundsLikeIsSynced() {
        setUp(Stage.values().toSet() - Stage.ARTIST_SOUNDS_LIKE)
        library!!.db.syncDao().replaceArtistSoundsLike(listOf(SoundsLikeItem("ar1", listOf("ar2"), 1)))
        assertEquals(listOf("ar1", "ar2", "ar3"), mixArtists())
    }

    @Test
    fun artistMixesSampleOnlyArtistsWithASoundsLikeList() {
        setUp(Stage.values().toSet())
        library!!.db.syncDao().replaceArtistSoundsLike(listOf(SoundsLikeItem("ar1", listOf("ar2"), 1), SoundsLikeItem("ar3", emptyList(), 1)))
        assertEquals(listOf("ar1"), mixArtists())
    }

    @Test
    fun aServerWithoutTheListingKeepsEveryArtist() {
        setUp(Stage.values().toSet())
        assertEquals(listOf("ar1", "ar2", "ar3"), mixArtists())
    }
}
