package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** Smart playlists through the native API: listed, created, edited, deleted (spec §3, checked in archive/handoff/SMART_PLAYLISTS.md). */
@OptIn(ExperimentalOkHttpApi::class)
class NativePlaylistsTest {
    private val fake = FakeNavidrome()
    private val api by lazy {
        fake.nativeApi()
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

}
