package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharePageLoaderTest {

    private val page = javaClass.getResourceAsStream("/navidrome/share_page.html")!!.bufferedReader().readText()
    private val fetched = mutableListOf<String>()

    private fun loader(html: String?, songs: Set<String>) = SharePageLoader(
        fetchPage = { url -> fetched.add(url); html },
        song = { id -> if (id in songs) Child(id) else null },
    )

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
    }

    @Test
    fun noServerAddressAsksNothing() {
        assertNull(loader(page, setOf("1TbcQmv3erDLM1KZEcqWGA")).load(null, "7lZCnUXUFW"))
        assertEquals(emptyList<String>(), fetched)
    }
}
