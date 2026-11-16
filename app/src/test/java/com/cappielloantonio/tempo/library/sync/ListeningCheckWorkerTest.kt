package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import com.cappielloantonio.tempo.testing.FakePreferences
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import retrofit2.Response
import java.util.Date

/** The listening check runs only for the login it was queued for (spec §12.2). */
class ListeningCheckWorkerTest {
    private lateinit var app: MockedStatic<App>
    private val ran = mutableListOf<String>()

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        FakePreferences.installOn(app).edit().putString("server_id", "s1").putString("user", "u1").apply()
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun run(server: String? = "s1", user: String? = "u1") =
        ListeningCheckWorker.runIfWanted(server, user) { s, u -> ran += "$s/$u" }

    @Test
    fun theCheckRunsForTheSignedInLogin() {
        run()

        assertEquals(listOf("s1/u1"), ran)
    }

    @Test
    fun aCheckQueuedForAnotherLoginDoesntRun() {
        run(user = "someone")

        assertEquals(emptyList<String>(), ran)
    }

    @Test
    fun aCheckWithoutALoginDoesntRun() {
        run(server = null)

        assertEquals(emptyList<String>(), ran)
    }

    private fun answer(fill: (SubsonicResponse) -> Unit): Response<ApiResponse> =
        Response.success(ApiResponse().apply { subsonicResponse = SubsonicResponse().also(fill) })

    @Test
    fun theRecentAlbumsAreReadWithWhenEachWasPlayed() {
        val albums = listOf(
            AlbumID3().apply { id = "a1"; played = Date(5_000) },
            AlbumID3().apply { id = "a2"; played = null },
        )

        val recent = ListeningCheckWorker.recentAlbumsOf(answer { it.albumList2 = AlbumList2().apply { this.albums = albums } })

        assertEquals(listOf(RecentAlbum("a1", 5_000), RecentAlbum("a2", 0)), recent)
    }

    @Test
    fun anAnswerWithNoAlbumsPlayedIsAnEmptyList() {
        // Navidrome leaves "album" out of an empty list
        assertEquals(emptyList<RecentAlbum>(), ListeningCheckWorker.recentAlbumsOf(answer { it.albumList2 = AlbumList2() }))
    }

    // Read as "nothing played", these let the check move its mark past plays it never read
    @Test
    fun anAnswerThatIsNoAlbumListFailsTheCheck() {
        assertThrows(IllegalStateException::class.java) {
            ListeningCheckWorker.recentAlbumsOf(Response.error(502, "Bad Gateway".toResponseBody(null)))
        }
        assertThrows(IllegalStateException::class.java) {
            ListeningCheckWorker.recentAlbumsOf(answer { it.status = "failed" })
        }
    }
}
