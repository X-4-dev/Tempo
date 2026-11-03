package com.cappielloantonio.tempo.ui.view

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.util.CoverSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * The player cover's sideways swipe (UI-B7, now on HorizontalSwipeTracker as the lyrics' is):
 * either way to the next or previous track, a tap is a click, and an upright drag is the sheet's.
 */
@RunWith(AndroidJUnit4::class)
class CoverSwipeLayoutTest {
    private lateinit var layout: CoverSwipeLayout
    private val swiped = mutableListOf<Int>()
    private var clicks = 0
    private var parentAskedToLetGo = false

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        layout = CoverSwipeLayout(context).apply {
            addView(ImageView(context))
            addView(ImageView(context))
        }
        // onFinishInflate finds the two covers, as when inflated from the layout
        CoverSwipeLayout::class.java.getDeclaredMethod("onFinishInflate").apply { isAccessible = true }.invoke(layout)
        layout.setCallback(object : CoverSwipeLayout.Callback {
            override fun hasTrack(direction: Int) = true
            override fun loadCover(direction: Int, cover: ImageView) {}
            override fun onSwiped(direction: Int) {
                swiped += direction
            }
        })
        layout.setOnClickListener { clicks++ }
        val parent = object : FrameLayout(context) {
            override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
                if (disallow) parentAskedToLetGo = true
                super.requestDisallowInterceptTouchEvent(disallow)
            }
        }
        parent.addView(layout, ViewGroup.LayoutParams(1000, 1000))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 1000, 1000)
    }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float, steps: Int = 10, durationMs: Long = 100) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float, at: Long) {
            val event = MotionEvent.obtain(start, at, action, x, y, 0)
            layout.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY, start)
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * t, fromY + (toY - fromY) * t, start + durationMs * i / steps)
        }
        send(MotionEvent.ACTION_UP, toX, toY, start + durationMs)
        // The cover settles in an animation; the track changes once it ends
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    @Test
    fun aLeftSwipeGoesToTheNextTrackAndTheSheetLetsGo() {
        drag(800f, 500f, 200f, 500f)
        assertEquals(listOf(CoverSwipe.NEXT), swiped)
        assertTrue(parentAskedToLetGo)
    }

    @Test
    fun aRightSwipeGoesToThePreviousTrack() {
        drag(200f, 500f, 800f, 500f)
        assertEquals(listOf(CoverSwipe.PREVIOUS), swiped)
    }

    @Test
    fun aTapIsAClick() {
        drag(500f, 500f, 500f, 500f, steps = 1)
        assertEquals(1, clicks)
        assertTrue(swiped.isEmpty())
    }

    @Test
    fun anUprightDragIsTheSheetsAndNotAClick() {
        drag(500f, 200f, 500f, 800f)
        assertTrue(swiped.isEmpty())
        assertEquals(0, clicks)
        assertFalse(parentAskedToLetGo)
    }

    @Test
    fun aTouchThatNeverEndedDoesNotStopTheNextSwipe() {
        // A down with no up or cancel (the old tracker was never recycled before UI-B7)
        val start = SystemClock.uptimeMillis()
        MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, 500f, 500f, 0).also { layout.dispatchTouchEvent(it); it.recycle() }

        drag(800f, 500f, 200f, 500f)

        assertEquals(listOf(CoverSwipe.NEXT), swiped)
    }
}
