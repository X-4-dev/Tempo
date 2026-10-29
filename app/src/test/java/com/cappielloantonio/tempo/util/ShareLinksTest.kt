package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareLinksTest {

    @Test
    fun aShareLinkGivesItsId() {
        assertEquals("aB3_x-9", ShareLinks.shareId("/share/aB3_x-9"))
    }

    @Test
    fun aTrailingSlashIsAllowed() {
        assertEquals("aB3", ShareLinks.shareId("/share/aB3/"))
    }

    @Test
    fun otherPathsAreNotShares() {
        assertNull(ShareLinks.shareId(null))
        assertNull(ShareLinks.shareId(""))
        assertNull(ShareLinks.shareId("/share/"))
        assertNull(ShareLinks.shareId("/share"))
        assertNull(ShareLinks.shareId("/app/#/album/abc"))
        // Navidrome's share page fetches its stream and cover under the share; those aren't a share
        assertNull(ShareLinks.shareId("/share/abc/img"))
        assertNull(ShareLinks.shareId("/share/a%2Fb"))
    }

    @Test
    fun sharedTextGivesTheShareIdOfItsLink() {
        // What the Share menu hands over: a bare link, or a link inside a message
        assertEquals("7lZCnUXUFW", ShareLinks.shareIdInText("https://my.music.com/share/7lZCnUXUFW"))
        assertEquals("7lZCnUXUFW", ShareLinks.shareIdInText("Listen: https://my.music.com/share/7lZCnUXUFW ok?"))
        assertEquals("7lZCnUXUFW", ShareLinks.shareIdInText("http://10.0.2.2:4534/share/7lZCnUXUFW/"))
    }

    @Test
    fun sharedTextWithoutAShareLinkGivesNothing() {
        assertNull(ShareLinks.shareIdInText(null))
        assertNull(ShareLinks.shareIdInText("just some words"))
        assertNull(ShareLinks.shareIdInText("https://my.music.com/app/#/album/abc"))
    }

    @Test
    fun aSharePageGivesItsDescriptionAndSongIdsInOrder() {
        // Navidrome's public page for a two-song share by a non-admin user (nd-writetest, 2026-10-28)
        val page = ShareLinks.parsePage(javaClass.getResourceAsStream("/navidrome/share_page.html")!!.bufferedReader().readText())!!
        assertEquals("probe", page.description)
        assertEquals(listOf("1TbcQmv3erDLM1KZEcqWGA", "0ENRqoVyl2m9Wj3GqkOLEm"), page.songIds)
    }

    @Test
    fun aTrackTokenGivesTheSongId() {
        // A share page's track id is a token whose payload names the song: {"id":"1Tbc...","sid":"7lZ..."}
        val token = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
                "eyJleHAiOjE4MjQ3NjM2MjYsImlkIjoiMVRiY1FtdjNlckRMTTFLWkVjcVdHQSIsImlzcyI6Ik5EIiwic2lkIjoiN2xaQ25VWFVGVyJ9." +
                "5lCy0n-j0cYmnDb0oW7VvM6Ny0sm-ftLqmu4cytztkM"
        assertEquals("1TbcQmv3erDLM1KZEcqWGA", ShareLinks.songId(token))
    }

    @Test
    fun aPlainIdIsTakenAsItIs() {
        assertEquals("1TbcQmv3erDLM1KZEcqWGA", ShareLinks.songId("1TbcQmv3erDLM1KZEcqWGA"))
    }

    @Test
    fun aBrokenTokenGivesNothing() {
        assertNull(ShareLinks.songId(null))
        assertNull(ShareLinks.songId("a.!!!.c"))
        assertNull(ShareLinks.songId("a.e30.c")) // {} has no id
    }

    @Test
    fun aPageWithoutShareInfoIsNotAShare() {
        assertNull(ShareLinks.parsePage(null))
        assertNull(ShareLinks.parsePage("<html><script>window.__APP_CONFIG__ = \"{}\"</script></html>"))
        assertNull(ShareLinks.parsePage("<script>window.__SHARE_INFO__ = \"not json\"</script>"))
    }

    @Test
    fun aShareWithoutDescriptionOrTracksStillParses() {
        val page = ShareLinks.parsePage("<script>window.__SHARE_INFO__ = \"{\\\"id\\\":\\\"x\\\"}\"</script>")!!
        assertNull(page.description)
        assertEquals(emptyList<String>(), page.songIds)
    }

    @Test
    fun aLargeShareIsRead() {
        // 2000 tracks with token ids, as Navidrome writes them: hundreds of KB of escaped JSON
        val ids = (1..2000).map { "song$it" }
        val tracks = ids.map { id ->
            val payload = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"id\":\"$id\",\"sid\":\"big\"}".toByteArray())
            mapOf("id" to "eyJhbGciOiJIUzI1NiJ9.$payload.signature", "title" to "A \"quoted\" title")
        }
        val info = com.google.gson.Gson().toJson(mapOf("description" to "big", "tracks" to tracks))
        val html = "<script>window.__SHARE_INFO__ = ${com.google.gson.Gson().toJson(info)}</script>"

        assertEquals(ids, ShareLinks.parsePage(html)!!.songIds)
    }

    @Test
    fun aShareInfoThatNeverEndsIsNoShare() {
        assertNull(ShareLinks.parsePage("<script>window.__SHARE_INFO__ = \"{\\\"tracks\\\":[]"))
    }
}
