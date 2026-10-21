package com.cappielloantonio.tempo.smartplaylist

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.google.gson.JsonParser
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.Date
import java.util.concurrent.Executor

/** The smart playlists Tempo knows of, and the writes that change them (spec §3, §7). */
@OptIn(ExperimentalOkHttpApi::class)
class SmartPlaylistRepositoryTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val fake = FakeNavidrome()
    private var now = 1_000_000L
    private val changed = mutableListOf<String?>()
    private val direct = Executor { it.run() }
    private var signedIn = true

    private val api by lazy {
        fake.nativeApi()
    }
    private val repository by lazy { SmartPlaylistRepository({ if (signedIn) api else null }, direct, direct, { now }, { changed += it }) }

    private val tango = JsonParser.parseString("""{"all":[{"is":{"genre":"Tango"}}]}""").asJsonObject

    @After
    fun tearDown() {
        fake.close()
    }

    private fun listings() = fake.requests("/api/playlist").count { it.method == "GET" }

    private fun answer(): Any? {
        var result: Any? = "unanswered"
        repository.list().observeForever { result = it }
        return result
    }

    @Test
    fun theListComesFromTheSmartListing() {
        fake.playlists += fake.playlist("p1", "Ordinary", rules = null)
        fake.playlists += fake.playlist("p2", "Tango", rules = tango)

        assertEquals(listOf("p2"), (answer() as List<*>).map { (it as SmartPlaylistRow).id })
    }

    @Test
    fun aSecondListWithinThirtySecondsAsksNothing() {
        repository.list()
        now += 29_000
        repository.list()
        assertEquals(1, listings())

        now += 2_000
        repository.list()
        assertEquals(2, listings())
    }

    @Test
    fun aWriteRefreshesTheListAndSaysWhichPlaylistChanged() {
        repository.list()
        var result: WriteResult? = null

        repository.create("Tango", false, tango) { result = it }

        val id = (result as WriteResult.Ok).id!!
        assertEquals(listOf<String?>(id), changed)
        assertEquals(2, listings())
        assertEquals(listOf(id), repository.list().value!!.map { it.id })
    }

    @Test
    fun aFailedLoadAnswersNullAndStillRunsWhenIdsKnown() {
        fake.rejectTokens = true
        var ran = false

        repository.whenIdsKnown { ran = true }

        assertTrue(ran)
        assertNull(answer())
    }

    @Test
    fun aLoadedPlaylistIsSmartByItsId() {
        fake.playlists += fake.playlist("p1", "Ordinary", rules = null)
        fake.playlists += fake.playlist("p2", "Tango", rules = tango)
        repository.whenIdsKnown { }

        assertTrue(repository.isSmart(Playlist("p2")))
        assertFalse(repository.isSmart(Playlist("p1")))
    }

    @Test
    fun withoutTheListAReadonlyPlaylistWithValidUntilCountsAsSmart() {
        assertTrue(repository.isSmart(Playlist("x").apply { readonly = true; validUntil = Date() }))
        assertFalse(repository.isSmart(Playlist("y").apply { readonly = true }))
        assertFalse(repository.isSmart(Playlist("z")))
        assertEquals(0, fake.requests.size)
    }

    @Test
    fun aRefusedSaveAnswersTheServersReason() {
        fake.refuseNext("/api/playlist/x", 404, """{"error":"playlist not found"}""")
        var result: WriteResult? = null

        repository.update("x", PlaylistChanges(name = "hijack")) { result = it }

        assertEquals(WriteResult.Failed("playlist not found"), result)
        assertTrue(changed.isEmpty())
    }

    @Test
    fun theAppsRepositoryCallsTheServerOffTheCallingThread() {
        // Review finding 1: SubsonicHttpClient.runInBackground only marks a lane, it doesn't change
        // threads, and a native API call on the main thread throws NetworkOnMainThreadException
        val ran = java.util.concurrent.CompletableFuture<Thread>()

        SmartPlaylistRepository.BACKGROUND.execute { ran.complete(Thread.currentThread()) }

        val thread = ran.get(5, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(thread !== Thread.currentThread())
        assertEquals("smart-playlists", thread.name)
    }

    @Test
    fun aMalformedAnswerFailsTheLoadAndTheNextOneStillRuns() {
        var calls = 0
        val flaky = SmartPlaylistRepository({ if (++calls == 1) throw IllegalStateException("malformed row") else api }, direct, direct, { now }, { })
        fake.playlists += fake.playlist("p2", "Tango", rules = tango)

        var first: List<SmartPlaylistRow>? = listOf()
        flaky.list().observeForever { first = it }
        assertNull(first)

        flaky.refresh()
        assertEquals(listOf("p2"), flaky.list().value!!.map { it.id })
    }

    @Test
    fun anotherLoginDoesntSeeThePreviousOnesPlaylists() {
        var login = "admin@srv"
        val repository = SmartPlaylistRepository({ api }, direct, direct, { now }, { }, { login })
        fake.playlists += fake.playlist("p2", "Admin's", rules = tango)
        repository.whenIdsKnown { }
        assertTrue(repository.isSmart(Playlist("p2")))

        fake.playlists.clear()
        login = "plain@srv"

        // Within the 30 s the list is kept, but for someone else: asked again, and nothing of admin's stays
        assertTrue(repository.list().value!!.isEmpty())
        assertFalse(repository.isSmart(Playlist("p2")))
        assertEquals(2, listings())
    }

    @Test
    fun fetchReadsTheServerNotTheKeptList() {
        // Review finding 9: rules edited in another app since the list was kept must not be overwritten
        fake.playlists += fake.playlist("p2", "Tango", rules = tango)
        repository.whenIdsKnown { }
        fake.playlists.single()["rules"].asJsonObject.add("sort", com.google.gson.JsonPrimitive("random"))
        var fetched: SmartPlaylistRow? = null

        repository.fetch("p2") { fetched = it }

        assertEquals("random", fetched!!.rules!!["sort"].asString)
    }

    @Test
    fun noLoginAnswersFailedWithoutARequest() {
        signedIn = false
        var result: WriteResult? = null

        repository.delete("p1") { result = it }

        assertTrue(result is WriteResult.Failed)
        assertEquals(0, fake.requests.size)
    }
}
