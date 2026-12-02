package com.cappielloantonio.tempo.smartplaylist

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.google.gson.JsonParser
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
class SmartPlaylistRepositoryTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val fake = FakeNavidrome()
    private var now = 1_000_000L
    private val direct = Executor { it.run() }
    private var signedIn = true

    private val api by lazy {
        fake.nativeApi()
    }
    private val repository by lazy { SmartPlaylistRepository({ if (signedIn) api else null }, direct, direct, { now }) }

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
        val flaky = SmartPlaylistRepository({ if (++calls == 1) throw IllegalStateException("malformed row") else api }, direct, direct, { now })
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
        val repository = SmartPlaylistRepository({ api }, direct, direct, { now }, { login })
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
    fun anAnswerForThePreviousLoginIsDroppedAndAskedAgain() {
        // DATA-5: the old login's answer, landing after the switch, must not be shown or run the waiting callbacks
        var login = "admin@srv"
        val queued = ArrayDeque<Runnable>()
        val repository = SmartPlaylistRepository({ api }, { queued += it }, direct, { now }, { login })
        fake.playlists += fake.playlist("p2", "Admin's", rules = tango)
        var ran = 0
        repository.whenIdsKnown { ran++ }

        login = "plain@srv"
        queued.removeFirst().run()

        assertEquals(0, ran)
        assertNull(repository.list().value)
        assertEquals("asked again for the new login", 1, queued.size)

        fake.playlists.clear()
        queued.removeFirst().run()

        assertEquals(1, ran)
        assertTrue(repository.list().value!!.isEmpty())
        assertFalse(repository.isSmart(Playlist("p2")))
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

    // ---- Whose songs may change: Navidrome marks another user's playlist read-only, even for an admin,
    // who may still add to and remove from it (core/playlists checkWritable) ----

    private fun othersPlaylists() {
        fake.playlists += fake.playlist("theirs", "Theirs", rules = null, owner = "other", public = true)
        fake.playlists += fake.playlist("private", "Private", rules = null, owner = "other")
        fake.playlists += fake.playlist("synced", "From a file", rules = null, owner = "other", path = "/music/mix.m3u", sync = true)
        fake.playlists += fake.playlist("smart", "Tango", rules = tango, owner = "other")
    }

    private fun readonly(id: String) = Playlist(id).apply { readonly = true }

    @Test
    fun anAdminMayChangeAnotherUsersOrdinaryPlaylist() {
        fake.admin = true
        othersPlaylists()
        repository.whenIdsKnown { }

        assertTrue(repository.songsEditable(readonly("theirs")))
        assertTrue(repository.songsEditable(readonly("private")))
        assertFalse("synced from a file: the next scan undoes it", repository.songsEditable(readonly("synced")))
        assertFalse(repository.songsEditable(readonly("smart")))
        assertFalse("not in the listing: unknown", repository.songsEditable(readonly("new")))
    }

    @Test
    fun anotherUserMayNotChangeIt() {
        othersPlaylists()
        fake.playlists += fake.playlist("mine", "Mine", rules = null)
        repository.whenIdsKnown { }

        assertFalse(repository.songsEditable(readonly("theirs")))
        assertTrue("their own, as the server says", repository.songsEditable(Playlist("mine").apply { readonly = false }))
        assertFalse(repository.songsEditable(Playlist("smart").apply { readonly = false }))
    }

    @Test
    fun aPinWithoutTheReadonlyFlagIsDecidedByTheListing() {
        // A pin from the database keeps no read-only flag: it used to offer Remove on any, and the server refused
        othersPlaylists()
        fake.playlists += fake.playlist("mine", "Mine", rules = null)
        fake.playlists += fake.playlist("my-file", "My file", rules = null, path = "/music/mine.m3u", sync = true)
        repository.whenIdsKnown { }

        assertTrue(repository.songsEditable(Playlist("mine")))
        assertFalse(repository.songsEditable(Playlist("theirs")))
        assertFalse(repository.songsEditable(Playlist("my-file")))
        assertFalse(repository.songsEditable(Playlist("synced")))
    }

    @Test
    fun anAdminsPinOfAnotherUsersPlaylistIsEditable() {
        fake.admin = true
        othersPlaylists()
        repository.whenIdsKnown { }

        assertTrue(repository.songsEditable(Playlist("theirs")))
        assertFalse(repository.songsEditable(Playlist("synced")))
    }

    @Test
    fun beforeAnyListingOnlyTheServersFlagCounts() {
        fake.admin = true
        othersPlaylists()

        assertFalse(repository.songsEditable(readonly("theirs")))
        assertTrue("a pin, as before", repository.songsEditable(Playlist("pinned")))
        assertEquals(0, fake.requests.size)
    }

    @Test
    fun withOnlyTheUsersOwnPlaylistsTheRoleIsntAsked() {
        fake.playlists += fake.playlist("mine", "Mine", rules = null)
        fake.playlists += fake.playlist("smart", "Tango", rules = tango, owner = "other")
        repository.whenIdsKnown { }

        assertEquals(0, fake.requests("/rest/getUser").size)
        assertTrue(repository.songsEditable(Playlist("mine")))
    }

    @Test
    fun theAdminRoleIsAskedOncePerLogin() {
        var login = "admin@srv"
        val repository = SmartPlaylistRepository({ api }, direct, direct, { now }, { login })
        fake.admin = true
        othersPlaylists()
        repository.whenIdsKnown { }
        now += 31_000
        repository.refresh()
        assertEquals(1, fake.requests("/rest/getUser").size)
        assertTrue(repository.songsEditable(readonly("theirs")))

        fake.admin = false
        login = "plain@srv"
        repository.whenIdsKnown { }

        assertEquals(2, fake.requests("/rest/getUser").size)
        assertFalse(repository.songsEditable(readonly("theirs")))
    }

    @Test
    fun aFailedRoleAnswerMeansNotAnAdminAndTheNextCallerAsksAgain() {
        fake.admin = true
        othersPlaylists()
        fake.refuseNext("/rest/getUser", 500, "")
        repository.whenIdsKnown { }
        assertFalse(repository.songsEditable(readonly("theirs")))

        // Within the 30 s, but the role isn't known: not fresh
        repository.whenIdsKnown { }

        assertEquals(2, listings())
        assertTrue(repository.songsEditable(readonly("theirs")))
    }

    @Test
    fun aLaterLoginDoesntKeepTheAdminsAnswer() {
        var login = "admin@srv"
        val repository = SmartPlaylistRepository({ api }, direct, direct, { now }, { login })
        fake.admin = true
        othersPlaylists()
        repository.whenIdsKnown { }

        login = "plain@srv"

        assertFalse("not yet listed for this login", repository.songsEditable(readonly("theirs")))
    }

}
