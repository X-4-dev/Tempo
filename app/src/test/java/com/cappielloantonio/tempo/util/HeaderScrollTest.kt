package com.cappielloantonio.tempo.util

import android.os.Parcelable
import android.util.SparseArray
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import com.google.android.material.appbar.AppBarLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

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

    // Y1, Y11, W4: a CoordinatorLayout's view state holds its app bar's place, but a view without an
    // id isn't saved, so a list came back at its offset under a header that had opened again
    @Test
    fun everyPageWithAScrollingHeaderSavesIt() {
        val layouts = File("src/main/res/layout").listFiles()!!.filter { it.extension == "xml" }
        val noId = layouts.filter { file ->
            val text = file.readText()
            val hasHeader = "AppBarLayout" in text || "ToolbarFragment" in text
            val coordinator = Regex("""<androidx\.coordinatorlayout\.widget\.CoordinatorLayout\b[^>]*>""").find(text)?.value
            hasHeader && coordinator != null && "android:id=" !in coordinator
        }.map { it.name }

        assertEquals(emptyList<String>(), noId)
    }

    @Test
    fun aCollapsedHeaderComesBackCollapsed() {
        val screens = Screens()
        try {
            val first = catalogue()
            val bar = first.findViewById<AppBarLayout>(R.id.app_bar_layout)
            bar.setExpanded(false, false)
            lay(first)
            val collapsed = bar.top
            assertNotEquals("the test's header has to collapse", 0, collapsed)

            val saved = SparseArray<Parcelable>()
            first.saveHierarchyState(saved)

            val again = catalogue()
            again.restoreHierarchyState(saved)
            lay(again)

            assertEquals(collapsed, again.findViewById<AppBarLayout>(R.id.app_bar_layout).top)
        } finally {
            screens.close()
        }
    }

    private fun catalogue(): View {
        val themed = android.view.ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)
        return LayoutInflater.from(themed).inflate(R.layout.fragment_album_catalogue, null, false)
    }

    private fun lay(root: View) {
        val width = MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY)
        val height = MeasureSpec.makeMeasureSpec(2000, MeasureSpec.EXACTLY)
        root.measure(width, height)
        root.layout(0, 0, 1080, 2000)
    }
}
