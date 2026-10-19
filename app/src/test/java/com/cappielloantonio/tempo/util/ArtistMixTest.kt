package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ArtistMixTest {
    private val random = Random(42)

    private fun song(id: String, artist: String?) = Child(id = id).apply { artistId = artist }

    private fun tracks(artist: String, count: Int) = (1..count).map { song("$artist-$it", artist) }

    private fun relatedArtists(count: Int, tracksEach: Int) = (1..count).map { tracks("r$it", tracksEach) }

    @Test
    fun eightRelatedArtistsGiveTenSeedTracksAndFiveEach() {
        val mix = ArtistMix.build(tracks("seed", 20), relatedArtists(8, 10), random)

        assertEquals(50, mix.size)
        assertEquals(10, mix.count { it.artistId == "seed" })
        (1..8).forEach { assertEquals(5, mix.count { song -> song.artistId == "r$it" }) }
    }

    @Test
    fun theFirstSongIsTheSeedsTopTrack() {
        val mix = ArtistMix.build(tracks("seed", 20), relatedArtists(8, 10), random)

        assertEquals("seed-1", mix[0].id)
    }

    @Test
    fun eachArtistsTopTracksAreTakenInOrder() {
        val mix = ArtistMix.build(tracks("seed", 20), relatedArtists(8, 10), random)

        assertEquals((1..10).map { "seed-$it" }.toSet(), mix.filter { it.artistId == "seed" }.map { it.id }.toSet())
        assertEquals((1..5).map { "r1-$it" }.toSet(), mix.filter { it.artistId == "r1" }.map { it.id }.toSet())
    }

    @Test
    fun fewRelatedArtistsGetUpToTenEachAndTheSeedFillsTheRest() {
        val mix = ArtistMix.build(tracks("seed", 30), relatedArtists(3, 15), random)

        assertEquals(50, mix.size)
        (1..3).forEach { assertEquals(10, mix.count { song -> song.artistId == "r$it" }) }
        assertEquals(20, mix.count { it.artistId == "seed" })
    }

    @Test
    fun shortRelatedListsLeaveAShorterMix() {
        val mix = ArtistMix.build(tracks("seed", 30), relatedArtists(3, 2), random)

        assertEquals(26, mix.size)
        assertEquals(20, mix.count { it.artistId == "seed" })
    }

    @Test
    fun onlyTheFirstEightRelatedArtistsWithTracksAreUsed() {
        val related = listOf(emptyList<Child>()) + relatedArtists(9, 10)

        val mix = ArtistMix.build(tracks("seed", 20), related, random)

        (1..8).forEach { assertEquals(5, mix.count { song -> song.artistId == "r$it" }) }
        assertEquals(0, mix.count { it.artistId == "r9" })
    }

    @Test
    fun noRelatedArtistsGiveASeedOnlyMixOfUpToFifty() {
        val mix = ArtistMix.build(tracks("seed", 60), emptyList(), random)

        assertEquals(50, mix.size)
        assertEquals("seed-1", mix[0].id)
    }

    @Test
    fun noSeedTracksStillMixesTheRelatedArtists() {
        val mix = ArtistMix.build(emptyList(), relatedArtists(8, 10), random)

        assertEquals(40, mix.size)
        assertTrue(mix.none { it.artistId == "seed" })
    }

    @Test
    fun nothingAtAllIsAnEmptyMix() {
        assertTrue(ArtistMix.build(emptyList(), listOf(emptyList()), random).isEmpty())
    }

    @Test
    fun repeatsAreDroppedKeepingTheFirst() {
        val seed = listOf(song("x", "seed"), song("s2", "seed"))
        val related = listOf(listOf(song("x", "r1"), song("a", "r1")))

        val mix = ArtistMix.build(seed, related, random)

        assertEquals(1, mix.count { it.id == "x" })
        assertEquals("seed", mix.first { it.id == "x" }.artistId)
        assertEquals(3, mix.size)
    }

    @Test
    fun noArtistPlaysTwiceInARowWhenAvoidable() {
        for (seedValue in 1..20) {
            val mix = ArtistMix.build(tracks("seed", 20), relatedArtists(8, 10), Random(seedValue))
            for (i in 1 until mix.size) {
                assertNotEquals("same artist at $i (seed $seedValue)", mix[i - 1].artistId, mix[i].artistId)
            }
        }
    }

    @Test
    fun oneArtistOnlyStillGivesEverySong() {
        val mix = ArtistMix.build(tracks("seed", 5), emptyList(), random)

        assertEquals((1..5).map { "seed-$it" }.toSet(), mix.map { it.id }.toSet())
    }

    @Test
    fun ownedByKeepsTheArtistsSongsAndThoseWithoutAnId() {
        val songs = listOf(song("a", "seed"), song("b", "other"), song("c", null))

        assertEquals(listOf("a", "c"), ArtistMix.ownedBy(songs, "seed").map { it.id })
        assertTrue(ArtistMix.ownedBy(null, "seed").isEmpty())
    }

    @Test
    fun aSampleIsAtMostTheCountWithoutRepeats() {
        val picked = ArtistMix.sample(tracks("x", 30), 10, random)

        assertEquals(10, picked.size)
        assertEquals(10, picked.map { it.id }.toSet().size)
        assertEquals(3, ArtistMix.sample(tracks("x", 3), 10, random).size)
    }
}
