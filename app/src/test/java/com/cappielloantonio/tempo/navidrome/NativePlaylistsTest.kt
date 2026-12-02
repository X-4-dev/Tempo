package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** Smart playlists through the native API: listed, created, edited, deleted (spec §3, checked in archive/handoff/SMART_PLAYLISTS.md). */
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

    private fun body(path: String, index: Int = 0) = JsonParser.parseString(fake.requests(path)[index].body!!.utf8())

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

        assertEquals(listOf(SmartPlaylistRow("p1", "Tango", "c", true, "admin", "/music/tango.nsp", 12, tango)), api.playlistListing().smart)
    }

    @Test
    fun theSmartListKeepsOnlyPlaylistsWithRules() {
        fake.playlists += fake.playlist("p1", "Ordinary", rules = null)
        fake.playlists += fake.playlist("p2", "Tango", rules = tango)

        assertEquals(listOf("p2"), api.playlistListing().smart.map { it.id })
        // Navidrome's `smart` filter returns the ordinary ones, whatever its value (Task 0)
        assertNull(fake.requests("/api/playlist").single().url.queryParameter("smart"))
    }

    @Test
    fun theListingAlsoNamesTheOrdinaryPlaylistsWhoseSongsCanChangeByOwner() {
        fake.playlists += fake.playlist("p1", "Theirs", rules = null, owner = "other")
        fake.playlists += fake.playlist("p2", "Tango", rules = tango)
        fake.playlists += fake.playlist("p3", "From a file", rules = null, path = "/music/mix.m3u", sync = true)
        fake.playlists += fake.playlist("p4", "Mine", rules = null, owner = "TEST")
        fake.playlists += fake.playlist("p5", "Their file", rules = null, owner = "other", sync = true)

        val listing = api.playlistListing()

        assertEquals(listOf("p2"), listing.smart.map { it.id })
        assertEquals("the owner matched without regard to case", setOf("p4"), listing.own)
        assertEquals(setOf("p1"), listing.others)
        assertEquals(1, fake.requests("/api/playlist").size)
    }

    @Test
    fun theAdminRoleComesFromGetUserForTheSignedInUser() {
        fake.admin = true
        assertEquals(true, api.isAdmin())
        fake.admin = false
        assertEquals(false, api.isAdmin())

        assertEquals("test", fake.requests("/rest/getUser").first().url.queryParameter("username"))
    }

    @Test
    fun oneRowIsReadById() {
        fake.playlists += fake.playlist("p2", "Tango", rules = tango, owner = "plain")

        assertEquals(SmartPlaylistRow("p2", "Tango", "", false, "plain", "", 0, tango), api.playlist("p2"))
    }

}
