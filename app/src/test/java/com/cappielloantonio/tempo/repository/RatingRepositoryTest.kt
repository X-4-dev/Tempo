package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.library.LocalListening
import com.cappielloantonio.tempo.repository.RatingRepository.Kind
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.callStatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions

class RatingRepositoryTest {
    private fun rated(kind: Kind, id: String, rating: Int, check: (FakeSubsonic, org.mockito.MockedStatic<LocalListening>) -> Unit) {
        withQueue { server, local, _ ->
            RatingRepository().rate(kind, id, rating)

            val call = server.only("setRating")
            assertEquals(id, call.arg<String>(0))
            assertEquals(rating, call.arg<Int>(1))
            assertTrue(call.isSent)
            check(server, local)
        }
    }

    private fun withQueue(check: (FakeSubsonic, org.mockito.MockedStatic<LocalListening>, QueueDao) -> Unit) {
        FakeSubsonic().use { server ->
            FakeDatabase().use { database ->
                mockStatic(LocalListening::class.java).use { local ->
                    check(server, local, database.dao(QueueDao::class.java))
                }
            }
        }
    }

    @Test
    fun aSongRatingReachesItsQueuedCopies() = withQueue { _, _, queue ->
        RatingRepository().rate(Kind.SONG, "s", 4)

        verify(queue).setUserRating("s", 4)
    }

    @Test
    fun aClearedRatingLeavesTheQueuedCopiesUnrated() = withQueue { _, _, queue ->
        RatingRepository().rate(Kind.SONG, "s", 0)

        verify(queue).setUserRating("s", null)
    }

    @Test
    fun anAlbumRatingLeavesTheQueuesAlone() = withQueue { _, _, queue ->
        RatingRepository().rate(Kind.ALBUM, "al", 3)

        verifyNoInteractions(queue)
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
