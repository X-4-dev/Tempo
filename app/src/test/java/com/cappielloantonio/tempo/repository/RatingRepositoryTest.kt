package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.library.LocalListening
import com.cappielloantonio.tempo.repository.RatingRepository.Kind
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.callStatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mockStatic

class RatingRepositoryTest {
    private fun rated(kind: Kind, id: String, rating: Int, check: (FakeSubsonic, org.mockito.MockedStatic<LocalListening>) -> Unit) {
        FakeSubsonic().use { server ->
            mockStatic(LocalListening::class.java).use { local ->
                RatingRepository().rate(kind, id, rating)

                val call = server.only("setRating")
                assertEquals(id, call.arg<String>(0))
                assertEquals(rating, call.arg<Int>(1))
                assertTrue(call.isSent)
                check(server, local)
            }
        }
    }

    @Test
    fun aSongRatingGoesToTheServerAndTheLocalCopy() = rated(Kind.SONG, "s", 4) { _, local ->
        local.verify { callStatic(LocalListening::class.java, "songRated", "s", 4) }
    }

    @Test
    fun anAlbumRatingGoesToTheServerAndTheLocalCopy() = rated(Kind.ALBUM, "al", 3) { _, local ->
        local.verify { callStatic(LocalListening::class.java, "albumRated", "al", 3) }
    }

    @Test
    fun anArtistRatingGoesToTheServerOnly() = rated(Kind.ARTIST, "ar", 5) { _, local ->
        local.verifyNoInteractions()
    }
}
