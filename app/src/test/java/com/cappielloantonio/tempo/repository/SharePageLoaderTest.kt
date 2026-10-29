package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.subsonic.models.Child
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharePageLoaderTest {

    private val page = javaClass.getResourceAsStream("/navidrome/share_page.html")!!.bufferedReader().readText()
    private val fetched = mutableListOf<String>()
    private val requests = mutableListOf<List<String>>()

    // The server answers in its own order (Navidrome's: by title), not the ids'
    private fun loader(html: String?, songs: Set<String>) = SharePageLoader(
        fetchPage = { url -> fetched.add(url); html },
        songs = { ids -> requests.add(ids); ids.filter { it in songs }.sortedDescending().map { Child(it) } },
    )

    // A share page as Navidrome writes it, its tracks given by plain id
    private fun pageOf(ids: List<String>): String {
        val info = Gson().toJson(mapOf("description" to "big", "tracks" to ids.map { mapOf("id" to it) }))
        return "<script>window.__SHARE_INFO__ = ${Gson().toJson(info)}</script>"
    }

    @Test
    fun loadsTheSharesSongsInItsOrderFromItsPublicPage() {
        val share = loader(page, setOf("1TbcQmv3erDLM1KZEcqWGA", "0ENRqoVyl2m9Wj3GqkOLEm"))
            .load("https://my.music.com/", "7lZCnUXUFW")!!

        assertEquals(listOf("https://my.music.com/share/7lZCnUXUFW"), fetched)
        assertEquals("7lZCnUXUFW", share.id)
        assertEquals("probe", share.description)
        assertEquals(listOf("1TbcQmv3erDLM1KZEcqWGA", "0ENRqoVyl2m9Wj3GqkOLEm"), share.entries!!.map { it.id })
    }

    @Test
    fun theSongsComeInOneRequest() {
        loader(page, setOf("1TbcQmv3erDLM1KZEcqWGA", "0ENRqoVyl2m9Wj3GqkOLEm")).load("https://my.music.com", "7lZCnUXUFW")

        assertEquals(listOf(listOf("1TbcQmv3erDLM1KZEcqWGA", "0ENRqoVyl2m9Wj3GqkOLEm")), requests)
    }

    @Test
    fun aLargeShareIsAskedForInBatches() {
        val ids = (1..250).map { "s%03d".format(it) }

        val share = loader(pageOf(ids), ids.toSet()).load("https://my.music.com", "big")!!

        assertEquals(listOf(100, 100, 50), requests.map { it.size })
        assertEquals(ids, share.entries!!.map { it.id })
    }

    @Test
    fun aSongTwiceInTheShareIsAskedForOnceAndPlaysTwice() {
        val share = loader(pageOf(listOf("a", "b", "a")), setOf("a", "b")).load("https://my.music.com", "twice")!!

        assertEquals(listOf(listOf("a", "b")), requests)
        assertEquals(listOf("a", "b", "a"), share.entries!!.map { it.id })
    }

    @Test
    fun aSongTheUserCannotGetIsLeftOut() {
        val share = loader(page, setOf("0ENRqoVyl2m9Wj3GqkOLEm")).load("https://my.music.com", "7lZCnUXUFW")!!
        assertEquals(listOf("0ENRqoVyl2m9Wj3GqkOLEm"), share.entries!!.map { it.id })
    }

    @Test
    fun noSongsIsNoShare() {
        assertNull(loader(page, emptySet()).load("https://my.music.com", "7lZCnUXUFW"))
    }

    @Test
    fun noPageIsNoShare() {
        // An unknown or expired share, or no answer from the server
        assertNull(loader(null, setOf("1TbcQmv3erDLM1KZEcqWGA")).load("https://my.music.com", "7lZCnUXUFW"))
        assertNull(loader("<html></html>", setOf("1TbcQmv3erDLM1KZEcqWGA")).load("https://my.music.com", "7lZCnUXUFW"))
        assertEquals(emptyList<List<String>>(), requests)
    }

    // songsBy: the batch request while it works, one request a song otherwise
    private val singles = mutableListOf<String>()
    private val batches = mutableListOf<List<String>>()
    private val single: (String) -> Child? = { id -> singles += id; Child(id) }

    @Test
    fun songsComeInABatchWhenItHasThemAll() {
        val songs = SharePageLoader.songsBy({ ids -> batches += ids; ids.map { Child(it) } }, single)

        assertEquals(listOf("a", "b"), songs(listOf("a", "b")).map { it.id })
        assertEquals(emptyList<String>(), singles)
    }

    @Test
    fun aRefusedBatchIsNotAskedAgainForTheRestOfTheShare() {
        val songs = SharePageLoader.songsBy({ ids -> batches += ids; throw NativeApiException.SignInAgain() }, single)

        assertEquals(listOf("a", "b"), songs(listOf("a", "b")).map { it.id })
        assertEquals(listOf("c"), songs(listOf("c")).map { it.id })
        // One refused login, not one a batch: Navidrome limits failed logins
        assertEquals(1, batches.size)
        assertEquals(listOf("a", "b", "c"), singles)
    }

    @Test
    fun songsTheBatchLeavesOutAreAskedForOneByOne() {
        val songs = SharePageLoader.songsBy({ ids -> ids.filter { it != "b" }.map { Child(it) } }, single)

        assertEquals(setOf("a", "b", "c"), songs(listOf("a", "b", "c")).map { it.id }.toSet())
        assertEquals(listOf("b"), singles)
    }

    @Test
    fun songsTheBatchWasNotAskedForAreIgnored() {
        // A server that ignores the id filter answers with other songs
        val songs = SharePageLoader.songsBy({ _ -> listOf(Child("x"), Child("y")) }, single)

        assertEquals(listOf("a"), songs(listOf("a")).map { it.id })
        assertEquals(listOf("a"), singles)
    }

    @Test
    fun noServerAddressAsksNothing() {
        assertNull(loader(page, setOf("1TbcQmv3erDLM1KZEcqWGA")).load(null, "7lZCnUXUFW"))
        assertEquals(emptyList<String>(), fetched)
    }
}
