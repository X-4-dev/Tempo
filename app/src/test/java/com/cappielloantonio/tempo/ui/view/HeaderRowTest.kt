package com.cappielloantonio.tempo.ui.view

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A page header's line: the count at the start and the buttons at the end, or the buttons on a
 * line of their own when they don't fit beside the count.
 */
@RunWith(AndroidJUnit4::class)
class HeaderRowTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val density = context.resources.displayMetrics.density

    // A child of a fixed size, as a measured label or button
    private class Box(context: Context, private val w: Int, private val h: Int) : View(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(resolveSize(w, widthMeasureSpec), h)
        }
    }

    private fun row(width: Int, vararg children: View): HeaderRow {
        val row = HeaderRow(context)
        children.forEach { row.addView(it) }
        row.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        row.layout(0, 0, row.measuredWidth, row.measuredHeight)
        return row
    }

    private fun dp(value: Int) = Math.round(value * density)

    @Test
    fun countAtStartAndButtonsAtEndWhenTheyFit() {
        val count = Box(context, 100, 20)
        val shuffle = Box(context, 80, 40)
        val sort = Box(context, 60, 40)
        val row = row(400, count, shuffle, sort)

        assertFalse(row.isWrapped)
        assertEquals(40, row.measuredHeight)
        assertEquals(0, count.left)
        assertEquals(10, count.top)
        assertEquals(400, sort.right)
        assertEquals(400 - 60 - dp(8), shuffle.right)
    }

    @Test
    fun buttonsDropUnderTheCountWhenTheyDontFit() {
        val count = Box(context, 200, 20)
        val shuffle = Box(context, 150, 40)
        val sort = Box(context, 140, 40)
        val row = row(400, count, shuffle, sort)

        assertTrue(row.isWrapped)
        assertEquals(20 + dp(8) + 40, row.measuredHeight)
        assertEquals(0, shuffle.left)
        assertEquals(20 + dp(8), shuffle.top)
        assertEquals(150 + dp(8), sort.left)
    }

    @Test
    fun goneButtonsTakeNoRoom() {
        val count = Box(context, 200, 20)
        val shuffle = Box(context, 150, 40)
        val sort = Box(context, 140, 40).apply { visibility = View.GONE }
        val row = row(400, count, shuffle, sort)

        assertFalse(row.isWrapped)
        assertEquals(400, shuffle.right)
    }

    @Test
    fun aCountAloneFillsTheLine() {
        val count = Box(context, 120, 20)
        val row = row(400, count)

        assertFalse(row.isWrapped)
        assertEquals(20, row.measuredHeight)
        assertEquals(0, count.left)
    }
}
