package com.cappielloantonio.tempo.util

import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * When a list page's toolbar takes over the title (Robolectric for a real View). The headers
 * are about 100dp now; the old rule (title once less than two toolbars' height of header shows,
 * 112dp) held at rest, so the title showed twice.
 */
@RunWith(AndroidJUnit4::class)
class HeaderScrollTest {
    private val header = View(ApplicationProvider.getApplicationContext()).apply { layout(0, 0, 360, 100) }

    @Test
    fun atRestTheHeaderKeepsTheTitle() {
        assertFalse(UIUtil.isHeaderScrolledAway(header, 0))
    }

    @Test
    fun aLittleScrollKeepsIt() {
        assertFalse(UIUtil.isHeaderScrolledAway(header, -40))
    }

    @Test
    fun pastHalfwayTheToolbarTakesIt() {
        assertTrue(UIUtil.isHeaderScrolledAway(header, -60))
        assertTrue(UIUtil.isHeaderScrolledAway(header, -100))
    }

    @Test
    fun beforeLayoutNothingHasScrolled() {
        assertFalse(UIUtil.isHeaderScrolledAway(View(ApplicationProvider.getApplicationContext()), 0))
    }
}
