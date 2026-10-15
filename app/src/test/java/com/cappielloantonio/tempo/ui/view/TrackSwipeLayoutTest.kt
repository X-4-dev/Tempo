package com.cappielloantonio.tempo.ui.view

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.util.CoverSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The lyrics page's sideways swipe: it changes the track either way, even over the scrolling
 * lyrics, and leaves upright drags and taps to the views inside.
 */
@RunWith(AndroidJUnit4::class)
class TrackSwipeLayoutTest {
    private lateinit var layout: TrackSwipeLayout
    private lateinit var lyrics: TextView
    private val swiped = mutableListOf<Int>()
    private var hasNext = true
    private var hasPrevious = true
    private val lyricsTouches = mutableListOf<Int>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        layout = TrackSwipeLayout(context)
        lyrics = TextView(context).apply {
            text = "line\n".repeat(200)
            // Like synced lyrics, whose lines are links
            isClickable = true
            setOnTouchListener { _, event -> lyricsTouches += event.actionMasked; false }
        }
        val scroll = ScrollView(context).apply { addView(lyrics) }
        layout.addView(scroll, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        layout.setCallback(object : TrackSwipeLayout.Callback {
            override fun hasTrack(direction: Int) = if (direction == CoverSwipe.NEXT) hasNext else hasPrevious
            override fun onSwiped(direction: Int) {
                swiped += direction
            }
        })
        layout.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
        )
        layout.layout(0, 0, 1000, 1000)
    }

    @Test
    fun leftSwipeGoesToTheNextTrack() {
        drag(800f, 500f, 200f, 500f)
        assertEquals(listOf(CoverSwipe.NEXT), swiped)
        // The lyrics under the finger see the swipe cancelled, so it doesn't seek to a line
        assertEquals(MotionEvent.ACTION_CANCEL, lyricsTouches.last())
    }

    @Test
    fun rightSwipeGoesToThePreviousTrack() {
        drag(200f, 500f, 800f, 500f)
        assertEquals(listOf(CoverSwipe.PREVIOUS), swiped)
    }

    @Test
    fun noSwipeTowardsATrackThatIsNotThere() {
        hasNext = false
        drag(800f, 500f, 200f, 500f)
        assertTrue(swiped.isEmpty())
    }

    @Test
    fun shortSlowDragDoesNothing() {
        drag(500f, 500f, 450f, 500f, steps = 50, durationMs = 2000)
        assertTrue(swiped.isEmpty())
    }

    @Test
    fun uprightDragIsLeftToTheScrolling() {
        drag(500f, 800f, 300f, 100f)
        assertTrue(swiped.isEmpty())
    }

    @Test
    fun tapReachesTheLyrics() {
        drag(500f, 500f, 500f, 500f, steps = 0)
        assertTrue(swiped.isEmpty())
        // The whole tap reaches the lyrics (a synced line seeks on it), none of it cancelled
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), lyricsTouches)
    }

    @Test
    fun withoutACallbackNothingIsTaken() {
        layout.setCallback(null)
        drag(800f, 500f, 200f, 500f)
        assertTrue(swiped.isEmpty())
    }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float, steps: Int = 10, durationMs: Long = 100) {
        val downTime = SystemClock.uptimeMillis()
        dispatch(downTime, downTime, MotionEvent.ACTION_DOWN, fromX, fromY)
        for (i in 1..steps) {
            val f = i.toFloat() / steps
            dispatch(downTime, downTime + durationMs * i / steps, MotionEvent.ACTION_MOVE,
                fromX + (toX - fromX) * f, fromY + (toY - fromY) * f)
        }
        dispatch(downTime, downTime + durationMs, MotionEvent.ACTION_UP, toX, toY)
    }

    private fun dispatch(downTime: Long, time: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(downTime, time, action, x, y, 0)
        layout.dispatchTouchEvent(event)
        event.recycle()
    }
}
