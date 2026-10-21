package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.smartplaylist.PlaylistChanges
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** Smart playlists through the native API: listed, created, edited, deleted (spec §3, checked in handoff/SMART_PLAYLISTS.md). */
@OptIn(ExperimentalOkHttpApi::class)
class NativePlaylistsTest {
    private val fake = FakeNavidrome()
    private val api by lazy {
        NativeApi(
            client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane()),
            baseUrl = { fake.baseUrl },
            credentials = { Credentials("test", "test") },
            tokens = NativeApiTest.MemoryTokens(),
            subsonicParams = { emptyMap() },
            serverVersion = { "dev" },
        )
    }

    private val tango: JsonObject = JsonParser.parseString("""{"all":[{"is":{"genre":"Tango"}}],"sort":"random","limit":200}""").asJsonObject

    @After
    fun tearDown() {
        fake.close()
    }

    private fun body(path: String, index: Int = 0) = JsonParser.parseString(fake.requests(path)[index].body.clone().readUtf8())

    private inline fun <reified E : Throwable> failure(block: () -> Unit): E {
        try {
            block()
        } catch (e: Throwable) {
            if (e is E) return e
            throw AssertionError("expected ${E::class.simpleName}, got $e", e)
        }
        fail("expected ${E::class.simpleName}")
        throw AssertionError()
    }

    @Test
    fun theSmartListParsesEveryFieldTheBuilderNeeds() {
        fake.playlists += fake.playlist("p1", "Tango", rules = tango, owner = "admin", path = "/music/tango.nsp", public = true, songCount = 12, comment = "c")

        assertEquals(listOf(SmartPlaylistRow("p1", "Tango", "c", true, "admin", "/music/tango.nsp", 12, tango)), api.smartPlaylists())
    }

    @Test
    fun theSmartListKeepsOnlyPlaylistsWithRules() {
        fake.playlists += fake.playlist("p1", "Ordinary", rules = null)
        fake.playlists += fake.playlist("p2", "Tango", rules = tango)

        assertEquals(listOf("p2"), api.smartPlaylists().map { it.id })
        // Navidrome's `smart` filter returns the ordinary ones, whatever its value (Task 0)
        assertNull(fake.requests("/api/playlist").single().requestUrl!!.queryParameter("smart"))
    }

    @Test
    fun oneRowIsReadById() {
        fake.playlists += fake.playlist("p2", "Tango", rules = tango, owner = "plain")

        assertEquals(SmartPlaylistRow("p2", "Tango", "", false, "plain", "", 0, tango), api.playlist("p2"))
    }

    @Test
    fun aCreateSendsNamePublicAndRulesAndAnswersTheId() {
        val id = api.createPlaylist("Tango", false, tango)

        val request = fake.requests("/api/playlist").single()
        assertEquals("POST", request.method)
        assertEquals(JsonParser.parseString("""{"name":"Tango","public":false,"rules":$tango}"""), body("/api/playlist"))
        assertEquals(id, fake.playlists.single()["id"].asString)
    }

    @Test
    fun anUpdateSendsOnlyTheChangedFields() {
        fake.playlists += fake.playlist("p1", "Tango", rules = tango)

        api.updatePlaylist("p1", PlaylistChanges(name = "X"))

        assertEquals("PUT", fake.requests("/api/playlist/p1").single().method)
        assertEquals(JsonParser.parseString("""{"name":"X"}"""), body("/api/playlist/p1"))
        assertEquals("X", fake.playlists.single()["name"].asString)
    }

    @Test
    fun aDeleteSendsDelete() {
        fake.playlists += fake.playlist("p1", "Tango", rules = tango)

        api.deletePlaylist("p1")

        assertEquals("DELETE", fake.requests("/api/playlist/p1").single().method)
        assertEquals(0, fake.playlists.size)
    }

    @Test
    fun aRefusedWriteSaysWhy() {
        fake.refuseNext("/api/playlist/x", 404, """{"error":"playlist not found"}""")

        val refused = failure<NativeApiException.Refused> { api.updatePlaylist("x", PlaylistChanges(name = "hijack")) }

        assertEquals(404, refused.code)
        assertEquals("playlist not found", refused.reason)
    }

    @Test
    fun aWriteLogsInAgainOnceAfterA401() {
        api.login()
        fake.expireTokenOnce()

        api.createPlaylist("Tango", false, tango)

        assertEquals(2, fake.requests("/auth/login").size) // the first login, then one after the 401
        val posts = fake.requests("/api/playlist")
        assertEquals(2, posts.size)
        assertEquals(body("/api/playlist", 0), body("/api/playlist", 1))
        assertEquals(1, fake.playlists.size)
    }

    @Test
    fun aServerErrorOnAWriteIsRetryable() {
        fake.failNext("/api/playlist", 503)

        failure<NativeApiException.Retryable> { api.createPlaylist("Tango", false, tango) }
    }
}
