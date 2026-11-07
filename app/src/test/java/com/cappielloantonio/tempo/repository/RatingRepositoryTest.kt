package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.database.dao.ChronologyDao
import com.cappielloantonio.tempo.database.dao.DownloadDao
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.library.LocalListening
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.callStatic
import com.cappielloantonio.tempo.util.RatingRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions

class RatingRepositoryTest {
    @After
    fun tearDown() = RatingRegistry.clear()

    private fun rated(id: String, rating: Int, check: (FakeSubsonic, org.mockito.MockedStatic<LocalListening>) -> Unit) {
        withSaved { server, local, _ ->
            RatingRepository().rateSong(id, rating)

            val call = server.only("setRating")
            assertEquals(id, call.arg<String>(0))
            assertEquals(rating, call.arg<Int>(1))
            assertTrue(call.isSent)
            check(server, local)
        }
    }

    private fun withSaved(check: (FakeSubsonic, org.mockito.MockedStatic<LocalListening>, FakeDatabase) -> Unit) {
        FakeSubsonic().use { server ->
            FakeDatabase().use { database ->
                mockStatic(LocalListening::class.java).use { local ->
                    check(server, local, database)
                }
            }
        }
    }

    @Test
    fun anAcceptedRatingReachesTheSavedCopies() = withSaved { server, _, database ->
        RatingRepository().rateSong("s", 4)
        server.only("setRating").reply { }

        verify(database.dao(QueueDao::class.java)).setUserRating("s", 4)
        verify(database.dao(ChronologyDao::class.java)).setUserRating("s", 4)
        verify(database.dao(DownloadDao::class.java)).setUserRating("s", 4)
    }

    @Test
    fun aClearedRatingLeavesTheSavedCopiesUnrated() = withSaved { server, _, database ->
        RatingRepository().rateSong("s", 0)
        server.only("setRating").reply { }

        verify(database.dao(QueueDao::class.java)).setUserRating("s", null)
        verify(database.dao(ChronologyDao::class.java)).setUserRating("s", null)
        verify(database.dao(DownloadDao::class.java)).setUserRating("s", null)
    }

    @Test
    fun aRatingTheServerRefusedStaysOutOfTheSavedCopies() = withSaved { server, _, database ->
        RatingRepository().rateSong("s", 4)
        server.only("setRating").refuse(50, "not allowed")

        verifyNoInteractions(database.dao(QueueDao::class.java))
        assertEquals(2, RatingRegistry.resolve("s", 2))
    }

    @Test
    fun aRatingThatGotNoAnswerStaysOutOfTheSavedCopies() = withSaved { server, _, database ->
        RatingRepository().rateSong("s", 4)
        server.only("setRating").fail()

        verifyNoInteractions(database.dao(QueueDao::class.java))
    }

    @Test
    fun anAcceptedRatingIsKeptForSongsAlreadyLoaded() = withSaved { server, _, _ ->
        RatingRepository().rateSong("s", 4)
        server.only("setRating").reply { }

        assertEquals(4, RatingRegistry.resolve("s", null))
    }

    @Test
    fun aSongRatingGoesToTheServerAndTheLocalCopy() = rated("s", 4) { _, local ->
        local.verify { callStatic(LocalListening::class.java, "songRated", "s", 4) }
    }
}
