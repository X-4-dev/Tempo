package com.cappielloantonio.tempo.util

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.ArgumentMatchers.anyFloat

/**
 * The sleep timer over time: countdown, expiry, the fade, end of track and the state saved for a
 * restart. Runs on a virtual clock ([VirtualTime]) in place of the main thread's Handler.
 */
class SleepTimerBehaviourTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val time = VirtualTime(start = 1_000_000_000L)

    private val expired = mutableListOf<Long>()
    private val endOfTrackArmed = mutableListOf<Long>()
    private val service = object : SleepTimerManager.ServiceActionListener {
        override fun onExpired() { expired += time.now() }
        override fun onEndOfTrackArmed() { endOfTrackArmed += time.now() }
    }

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
    }

    @After
    fun tearDown() {
        app.close()
    }

    private fun timer() = SleepTimerManager(time)

    // ---- Countdown -----------------------------------------------------------------------------

    @Test
    fun aCountdownTellsTheServiceWhenItRunsOut() {
        val timer = timer().apply { setServiceActionListener(service) }
        timer.startTimer(2)

        time.advance(119_000)
        assertTrue(expired.isEmpty())

        time.advance(1_000)
        assertEquals(listOf(1_000_000_000L + 120_000), expired)
    }

    @Test
    fun anExpiredCountdownStaysActiveForTheFade() {
        // The screen keeps showing the timer until the service's fade has paused the music
        val timer = timer().apply { setServiceActionListener(service) }
        timer.startTimer(1)
        time.advance(60_000)

        assertTrue(timer.isActive)
        assertEquals("0:00", timer.remainingFormatted)
    }

    @Test
    fun withoutTheServiceAnExpiredCountdownJustEnds() {
        val timer = timer()
        timer.startTimer(1)
        time.advance(60_000)

        assertFalse(timer.isActive)
        assertEquals("", timer.remainingFormatted)
    }

    @Test
    fun theScreenIsToldEverySecond() {
        val timer = timer()
        var ticks = 0
        timer.setTickListener { ticks++ }
        assertEquals("told the state on attaching", 1, ticks)

        timer.startTimer(1)
        assertEquals(2, ticks)
        time.advance(10_000)
        assertEquals(12, ticks)
    }

    @Test
    fun theTimeLeftCountsDown() {
        val timer = timer()
        timer.startTimer(1)

        time.advance(15_000)
        assertEquals("0:45", timer.remainingFormatted)
        time.advance(44_500)
        assertEquals("0:01", timer.remainingFormatted)
    }

    @Test
    fun cancellingStopsTheCountdown() {
        val timer = timer().apply { setServiceActionListener(service) }
        timer.startTimer(1)
        time.advance(30_000)
        timer.cancelTimer()
        time.advance(120_000)

        assertTrue(expired.isEmpty())
        assertFalse(timer.isActive)
        assertEquals(0, time.pending())
    }

    @Test
    fun startingAgainReplacesTheCountdown() {
        val timer = timer().apply { setServiceActionListener(service) }
        timer.startTimer(1)
        time.advance(30_000)
        timer.startTimer(5)
        time.advance(60_000)

        assertTrue("the first countdown's end passed unnoticed", expired.isEmpty())
        assertEquals("4:00", timer.remainingFormatted)
    }

    // ---- Saved for a restart -------------------------------------------------------------------

    @Test
    fun aCountdownSurvivesARestartAndEndsOnTime() {
        timer().startTimer(10)
        time.advance(4 * 60_000)
        time.killProcess()

        // The process is killed and started again: a new manager on the same preferences
        val restarted = timer().apply { setServiceActionListener(service) }
        assertTrue(restarted.isActive)
        assertEquals("6:00", restarted.remainingFormatted)

        time.advance(6 * 60_000)
        assertEquals(listOf(1_000_000_000L + 10 * 60_000), expired)
    }

    @Test
    fun aCountdownThatRanOutWhileTheAppWasDeadIsForgotten() {
        timer().startTimer(1)
        time.advance(5 * 60_000)
        time.killProcess()

        val restarted = timer()
        assertFalse(restarted.isActive)
        assertTrue(store.all.isEmpty())
    }

    @Test
    fun cancellingClearsTheSavedTimer() {
        val timer = timer()
        timer.startTimer(10)
        assertFalse(store.all.isEmpty())

        timer.cancelTimer()
        assertTrue(store.all.isEmpty())
        assertFalse(timer().isActive)
    }

    // ---- End of track --------------------------------------------------------------------------

    @Test
    fun endOfTrackIsHandedToTheService() {
        val timer = timer().apply { setServiceActionListener(service) }
        timer.startEndOfTrack()

        assertEquals(1, endOfTrackArmed.size)
        assertTrue(timer.isEndOfTrack)
        assertEquals("no countdown label", "", timer.remainingFormatted)
        time.advance(24 * 60 * 60_000L)
        assertTrue("end of track never expires by itself", expired.isEmpty())
    }

    @Test
    fun endOfTrackSurvivesARestartForThreeHoursOnly() {
        timer().startEndOfTrack()

        time.advance(2 * 60 * 60_000L)
        assertTrue(timer().isEndOfTrack)

        time.advance(60 * 60_000L)
        assertFalse(timer().isEndOfTrack)
    }

    // ---- Fade ----------------------------------------------------------------------------------

    @Test
    fun theFadeLowersTheVolumeOverTenSecondsThenPauses() {
        val player = FakePlayer(volume = 0.8f)
        val timer = timer().apply { setServiceActionListener(service) }
        timer.startTimer(1)
        time.advance(60_000)

        timer.startFadeOutThenPause(player.mock)
        assertTrue(timer.isFading)
        time.advance(5_000)
        // Step 1 runs at once, then one every 250 ms: step 21 of 40 at 5 s
        assertEquals(0.38f, player.volume, 0.0001f)
        verify(player.mock, never()).pause()

        time.advance(5_000)
        assertEquals(0f, player.volume, 0f)
        verify(player.mock).pause()
        assertFalse(timer.isActive)
        assertFalse(timer.isFading)
    }

    @Test
    fun afterTheFadeTheStartingVolumeComesBack() {
        val player = FakePlayer(volume = 0.8f)
        timer().startFadeOutThenPause(player.mock)
        time.advance(10_000)
        assertEquals(0f, player.volume, 0f)

        time.advance(300)
        assertEquals(0.8f, player.volume, 0f)
    }

    @Test
    fun aFadeStartedBeforeTheLastOnesVolumeCameBackStillEndsAtTheStartingVolume() {
        // The finished fade puts the volume back 300 ms after pausing; a new fade in that window
        // read 0 as its starting volume and left the player silent
        val player = FakePlayer(volume = 0.8f)
        val timer = timer()
        timer.startFadeOutThenPause(player.mock)
        time.advance(10_000)
        assertEquals(0f, player.volume, 0f)

        timer.startFadeOutThenPause(player.mock)
        time.advance(10_300)
        assertEquals(0.8f, player.volume, 0f)
    }

    @Test
    fun aDetachedPlayerIsntTouchedByTheFinishedFadesRestore() {
        // The service releases its player right after detaching: the 300 ms restore mustn't reach it
        val player = FakePlayer(volume = 0.8f)
        val timer = timer()
        timer.startFadeOutThenPause(player.mock)
        time.advance(10_000)

        timer.detachPlayer()
        time.advance(300)

        assertEquals(0f, player.volume, 0f)
    }

    @Test
    fun cancellingDuringTheFadePutsTheVolumeBackAndKeepsPlaying() {
        val player = FakePlayer(volume = 0.8f)
        val timer = timer()
        timer.startFadeOutThenPause(player.mock)
        time.advance(5_000)

        timer.cancelTimer()
        assertEquals(0.8f, player.volume, 0f)
        time.advance(10_000)
        assertEquals(0.8f, player.volume, 0f)
        verify(player.mock, never()).pause()
    }

    @Test
    fun detachingThePlayerStopsTheFadeButKeepsTheTimer() {
        val player = FakePlayer(volume = 0.6f)
        val timer = timer()
        timer.startTimer(30)
        timer.startFadeOutThenPause(player.mock)
        time.advance(2_000)

        timer.detachPlayer()
        assertEquals(0.6f, player.volume, 0f)
        assertTrue(timer.isActive)
        time.advance(10_000)
        verify(player.mock, never()).pause()
    }

    // ---- End-of-track fade ---------------------------------------------------------------------

    @Test
    fun theEndOfTrackFadeStartsTenSecondsBeforeTheSongEnds() {
        val player = FakePlayer(volume = 1f, durationMs = 200_000, positionAt = { now -> 180_000 + (now - time.start) })
        val timer = timer()
        timer.startEndOfTrack()
        timer.armEndOfTrackFadePoller(player.mock)

        time.advance(9_500)
        assertEquals("10.5 s left: not yet", 1f, player.volume, 0f)
        time.advance(500)
        assertTrue(timer.isFading)
        time.advance(10_000)
        verify(player.mock).pause()
    }

    @Test
    fun atOneAndAHalfSpeedTheFadeStartsEarlierInTheSong() {
        // 15 s of song at 1.5x is 10 s of real time
        val player = FakePlayer(volume = 1f, durationMs = 200_000, speed = 1.5f,
            positionAt = { now -> 180_000 + ((now - time.start) * 3 / 2) })
        val timer = timer()
        timer.startEndOfTrack()
        timer.armEndOfTrackFadePoller(player.mock)

        time.advance(3_000)
        assertFalse("15.5 s of song left, 10.3 s real", timer.isFading)
        time.advance(500)
        assertTrue("14.75 s of song left, 9.8 s real", timer.isFading)
    }

    @Test
    fun theEndOfTrackPollerWaitsForADuration() {
        val player = FakePlayer(volume = 1f, durationMs = C.TIME_UNSET, positionAt = { 0 })
        val timer = timer()
        timer.startEndOfTrack()
        timer.armEndOfTrackFadePoller(player.mock)
        time.advance(60_000)
        assertFalse(timer.isFading)

        player.durationMs = 5_000
        time.advance(500)
        assertTrue(timer.isFading)
    }

    @Test
    fun theEndOfTrackPollerStopsWhenEndOfTrackIsCancelled() {
        val player = FakePlayer(volume = 1f, durationMs = 200_000, positionAt = { now -> 180_000 + (now - time.start) })
        val timer = timer()
        timer.startEndOfTrack()
        timer.armEndOfTrackFadePoller(player.mock)
        time.advance(2_000)

        timer.cancelTimer()
        time.advance(30_000)
        assertFalse(timer.isFading)
        assertEquals(1f, player.volume, 0f)
        assertEquals(0, time.pending())
    }

    /** A player whose volume, duration and position the test controls. */
    private inner class FakePlayer(
        var volume: Float,
        var durationMs: Long = 200_000,
        speed: Float = 1f,
        val positionAt: (Long) -> Long = { 0 },
    ) {
        val mock: Player = mock(Player::class.java)

        init {
            `when`(mock.volume).thenAnswer { volume }
            doAnswer { volume = it.getArgument(0); null }.`when`(mock).setVolume(anyFloat())
            `when`(mock.duration).thenAnswer { durationMs }
            `when`(mock.currentPosition).thenAnswer { positionAt(time.now()) }
            `when`(mock.playbackParameters).thenReturn(PlaybackParameters(speed))
        }
    }
}

/** A clock and delayed-task queue that only move when the test says so. */
class VirtualTime(val start: Long) : SleepTimerManager.Scheduler {
    private class Task(val at: Long, val order: Long, val runnable: Runnable)

    private var now = start
    private var order = 0L
    private val tasks = mutableListOf<Task>()

    override fun now(): Long = now

    override fun postDelayed(task: Runnable, delayMs: Long) {
        tasks += Task(now + delayMs, order++, task)
    }

    override fun remove(task: Runnable) {
        tasks.removeAll { it.runnable === task }
    }

    /** Moves the clock forward, running each task when its time comes (and any it posts in turn). */
    fun advance(ms: Long) {
        val until = now + ms
        while (true) {
            val next = tasks.filter { it.at <= until }.minWithOrNull(compareBy<Task>({ it.at }, { it.order })) ?: break
            tasks.remove(next)
            now = next.at
            next.runnable.run()
        }
        now = until
    }

    /** The process died: nothing it had scheduled runs (the saved preferences stay). */
    fun killProcess() = tasks.clear()

    fun pending(): Int = tasks.size
}
