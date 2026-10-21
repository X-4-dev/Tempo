package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongRepositoryTest {

    private fun songs(vararg ids: String): List<Child> = ids.map { Child(id = it) }

    private fun ids(songs: List<Child>): List<String> = songs.map { it.id }

    @Test
    fun seedIsDropped() {
        // the seed is already playing, so it must not be queued a second time
        val result = SongRepository.withoutSeed(songs("a", "seed", "b"), "seed", 30)

        assertEquals(listOf("a", "b"), ids(result))
    }

    @Test
    fun repeatsAreDropped() {
        val result = SongRepository.withoutSeed(songs("a", "b", "a"), "seed", 30)

        assertEquals(listOf("a", "b"), ids(result))
    }

    @Test
    fun resultIsCappedAtCount() {
        val result = SongRepository.withoutSeed(songs("a", "b", "c", "d"), "seed", 2)

        assertEquals(listOf("a", "b"), ids(result))
    }

    @Test
    fun onlySeedLeavesNothing() {
        // an empty result is what tells the user that no mix was found
        assertTrue(SongRepository.withoutSeed(songs("seed"), "seed", 30).isEmpty())
    }

    @Test
    fun resultIsMutableForRatingFilter() {
        val result = SongRepository.withoutSeed(songs("a"), "seed", 30)

        result.clear()

        assertTrue(result.isEmpty())
    }

    @Test
    fun aSubmittedPlayAndARatingReachTheLocalCopy() {
        com.cappielloantonio.tempo.testing.FakeSubsonic().use {
            org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.library.LocalListening::class.java).use { local ->
                val repository = SongRepository()

                repository.scrobble("s", false)
                local.verifyNoInteractions()

                repository.scrobble("s", true)
                repository.setRating("s", 4)

                local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "played", org.mockito.ArgumentMatchers.eq("s"), org.mockito.ArgumentMatchers.anyLong()) }
                local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "songRated", "s", 4) }
            }
        }
    }
}
