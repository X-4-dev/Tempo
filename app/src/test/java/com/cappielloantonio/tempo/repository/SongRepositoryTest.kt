package com.cappielloantonio.tempo.repository

import org.junit.Test

class SongRepositoryTest {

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
