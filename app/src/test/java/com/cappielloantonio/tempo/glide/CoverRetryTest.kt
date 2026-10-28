package com.cappielloantonio.tempo.glide

import android.widget.ImageView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.Request
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** A cover whose load failed in a way that may pass by itself is asked for once more, about a second later. */
@RunWith(AndroidJUnit4::class)
class CoverRetryTest {
    private lateinit var screens: Screens
    private lateinit var budget: CoverRetry.Budget
    private lateinit var retry: CoverRetry
    private lateinit var target: DrawableImageViewTarget
    private val failed = FakeRequest()

    @Before
    fun setUp() {
        screens = Screens()
        budget = CoverRetry.Budget()
        retry = CoverRetry(Glide.with(screens.context), budget) { it }
        target = DrawableImageViewTarget(ImageView(screens.context)).apply { setRequest(failed) }
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private class FakeRequest : Request {
        var restarts = 0
        var cleared = false
        override fun begin() { cleared = false; restarts++ }
        override fun clear() { cleared = true }
        override fun pause() {}
        override fun isRunning() = false
        override fun isComplete() = false
        override fun isCleared() = cleared
        override fun isAnyResourceSet() = false
        override fun isEquivalentTo(other: Request?) = other === this
    }

    private fun fail(cause: Exception, retry: CoverRetry = this.retry, target: DrawableImageViewTarget = this.target) {
        retry.onLoadFailed(GlideException("Failed", cause), "url", target, true)
    }

    private fun waitMs(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    @Test
    fun aStandInIsAskedForAgainASecondLater() {
        fail(CoverFailures.standIn())

        waitMs(999)
        assertEquals(0, failed.restarts)
        waitMs(1)
        assertEquals(1, failed.restarts)
    }

    @Test
    fun theServersRetryAfterIsWaitedFor() {
        fail(CoverFailures.Temporary("429", 3_000, null))

        waitMs(2_999)
        assertEquals(0, failed.restarts)
        waitMs(1)
        assertEquals(1, failed.restarts)
    }

    @Test
    fun onlyOnce() {
        fail(CoverFailures.standIn())
        waitMs(1_000)
        fail(CoverFailures.standIn())
        waitMs(10_000)

        assertEquals(1, failed.restarts)
    }

    @Test
    fun aCoverDrawnAgainIsAskedForAgain() {
        fail(CoverFailures.standIn())
        waitMs(1_000)
        fail(CoverFailures.standIn())
        waitMs(10_000)
        // Its row scrolls back: Glide starts the same request, this listener with it
        fail(CoverFailures.standIn())
        waitMs(1_000)

        assertEquals(2, failed.restarts)
    }

    @Test
    fun anArtistPhotoDrawnAgainGetsItsTriesAgain() {
        val photo = artistPhotoRetry()
        for (wait in CoverRetry.ARTIST_PHOTO_WAITS_MS) {
            fail(CoverFailures.standIn(), photo)
            waitMs(wait)
        }
        fail(CoverFailures.standIn(), photo)
        waitMs(60_000)
        assertEquals(CoverRetry.ARTIST_PHOTO_WAITS_MS.size, failed.restarts)

        fail(CoverFailures.standIn(), photo)
        waitMs(CoverRetry.ARTIST_PHOTO_WAITS_MS[0])

        assertEquals(CoverRetry.ARTIST_PHOTO_WAITS_MS.size + 1, failed.restarts)
    }

    @Test
    fun otherFailuresAreNotRetried() {
        fail(IOException("timeout"))
        waitMs(10_000)

        assertEquals(0, failed.restarts)
    }

    @Test
    fun notWhenTheViewHasMovedOnToAnotherCover() {
        fail(CoverFailures.standIn())
        target.request = FakeRequest()
        waitMs(1_000)

        assertEquals(0, failed.restarts)
    }

    @Test
    fun notWhenThePageIsGone() {
        fail(CoverFailures.standIn())
        failed.clear()
        waitMs(1_000)

        assertEquals(0, failed.restarts)
    }

    @Test
    fun manyFailuresAtOnceSpendTheBudgetAndTheRestAreNotRetried() {
        val covers = List(CoverRetry.Budget.RETRIES + 5) { FakeRequest() }
        for (cover in covers) {
            val view = DrawableImageViewTarget(ImageView(screens.context)).apply { setRequest(cover) }
            fail(CoverFailures.standIn(), CoverRetry(Glide.with(screens.context), budget) { it }, view)
        }
        waitMs(1_000)

        assertEquals(CoverRetry.Budget.RETRIES, covers.count { it.restarts == 1 })
    }

    private fun artistPhotoRetry() = CoverRetry(Glide.with(screens.context), budget, { it }, true)

    @Test
    fun anArtistPhotoIsWaitedForLongerAndAskedForAFewTimes() {
        val photo = artistPhotoRetry()
        for (wait in CoverRetry.ARTIST_PHOTO_WAITS_MS) {
            val before = failed.restarts
            fail(CoverFailures.standIn(), photo)
            waitMs(wait - 1)
            assertEquals(before, failed.restarts)
            waitMs(1)
            assertEquals(before + 1, failed.restarts)
        }
        fail(CoverFailures.standIn(), photo)
        waitMs(60_000)

        assertEquals(CoverRetry.ARTIST_PHOTO_WAITS_MS.size, failed.restarts)
    }

    @Test
    fun anArtistPhotoThatTookTooLongIsAskedForAgain() {
        fail(SocketTimeoutException("timeout"), artistPhotoRetry())
        waitMs(CoverRetry.ARTIST_PHOTO_WAITS_MS[0])

        assertEquals(1, failed.restarts)
    }

    @Test
    fun aCoverThatTookTooLongIsNot() {
        fail(SocketTimeoutException("timeout"))
        waitMs(60_000)

        assertEquals(0, failed.restarts)
    }

    @Test
    fun anArtistPhotoTheServerHasNoneForIsNotAskedForAgain() {
        fail(IOException("Request failed with status code: 404"), artistPhotoRetry())
        waitMs(60_000)

        assertEquals(0, failed.restarts)
    }

    @Test
    fun anArtistPhotoWaitsAtLeastAsLongAsTheServerAsks() {
        fail(CoverFailures.Temporary("429", 5_000, null), artistPhotoRetry())
        waitMs(4_999)
        assertEquals(0, failed.restarts)
        waitMs(1)

        assertEquals(1, failed.restarts)
    }

    @Test
    fun theArtistPhotosBudgetIsTheirOwnAndLarger() {
        assertTrue(CoverRetry.Budget.ARTIST_PHOTOS !== CoverRetry.Budget.SHARED)
        // Spent long before any real clock reading, so the shared budget is whole again for later tests
        val longAgo = -2 * CoverRetry.Budget.WINDOW_MS
        repeat(30) { assertTrue(CoverRetry.Budget.ARTIST_PHOTOS.take(longAgo)) }
        assertFalse(CoverRetry.Budget.ARTIST_PHOTOS.take(longAgo + 1))
    }

    @Test
    fun theBudgetComesBackAfterItsWindow() {
        repeat(CoverRetry.Budget.RETRIES) { assertTrue(budget.take(0)) }
        assertFalse(budget.take(CoverRetry.Budget.WINDOW_MS - 1))
        assertTrue(budget.take(CoverRetry.Budget.WINDOW_MS))
    }
}
