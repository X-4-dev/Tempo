package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.library.LocalListening
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mockStatic

class AlbumRepositoryTest {
    @Test
    fun anAlbumRatingGoesToTheServerAndTheLocalCopy() {
        FakeSubsonic().use { server ->
            mockStatic(LocalListening::class.java).use { local ->
                AlbumRepository().setRating("al", 3)

                assertEquals("al", server.only("setRating").arg<String>(0))
                local.verify { com.cappielloantonio.tempo.testing.callStatic(LocalListening::class.java, "albumRated", "al", 3) }
            }
        }
    }
}
