package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.subsonic.models.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Playlists, Library's sample and the "Add to playlist" list leave smart playlists out (spec §1). */
class OrdinaryPlaylistsTest {
    private val smartIds = setOf("s1", "s2", "s3")

    private fun all() = (1..9).map { Playlist("o$it") } + smartIds.map { Playlist(it) } +
        listOf(Playlist("theirs").apply { readonly = true })

    @Test
    fun smartPlaylistsAreLeftOut() {
        val shown = PlaylistRepository.ordinary(all(), { it.id in smartIds }, null, false, -1)

        assertEquals((1..9).map { "o$it" } + "theirs", shown.map { it.id })
    }

    @Test
    fun forAddingSongsThoseWhoseSongsCantChangeAreLeftOutToo() {
        val shown = PlaylistRepository.ordinary(all(), { it.id in smartIds }, { it.readonly != true && it.id != "o9" }, false, -1)

        assertEquals((1..8).map { "o$it" }, shown.map { it.id })
    }

    @Test
    fun aSampleIsCutAfterTheSmartOnesAreLeftOut() {
        // 13 playlists, 3 smart: a sample of 10 holds all 10 ordinary ones, not 10 minus the smart ones drawn
        val shown = PlaylistRepository.ordinary(all(), { it.id in smartIds }, null, true, 10)

        assertEquals(10, shown.size)
        assertTrue(shown.none { it.id in smartIds })
    }
}
