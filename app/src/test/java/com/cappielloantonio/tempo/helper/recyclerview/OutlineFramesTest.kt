package com.cappielloantonio.tempo.helper.recyclerview

import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.NetworkUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic

/**
 * A section's outlines and its answer. Null is an answer too since every read answers (code health
 * DATA-1): a section whose read couldn't load is hidden at once (VM-2), where it used to keep its
 * outlines until the 35 s give-up.
 */
@RunWith(AndroidJUnit4::class)
class OutlineFramesTest {
    private lateinit var screens: Screens
    private lateinit var network: MockedStatic<NetworkUtil>
    private lateinit var section: FrameLayout
    private lateinit var list: RecyclerView

    @Before
    fun setUp() {
        screens = Screens()
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
        list = RecyclerView(screens.context).apply { layoutManager = LinearLayoutManager(screens.context) }
        section = FrameLayout(screens.context).apply { visibility = View.GONE; addView(list) }
        OutlineFrames.frame(section, list, R.layout.item_library_genre, "test_section", 1)
    }

    @After
    fun tearDown() {
        network.close()
        screens.close()
    }

    private fun framed() = (0 until list.itemDecorationCount).any { list.getItemDecorationAt(it) is OutlineFrames }

    @Test
    fun outlinesShowTheSectionWhileItLoads() {
        assertEquals(View.VISIBLE, section.visibility)
        assertTrue(framed())
    }

    @Test
    fun aSectionThatCouldntLoadIsHiddenAtOnce() {
        assertFalse("nothing for the adapter", OutlineFrames.show(section, list, "test_section", null, 1))

        assertEquals(View.GONE, section.visibility)
        assertFalse(framed())
    }

    @Test
    fun anEmptySectionIsHiddenAndAFullOneShown() {
        assertTrue(OutlineFrames.show(section, list, "test_section", emptyList<Any>(), 1))
        assertEquals(View.GONE, section.visibility)

        assertTrue(OutlineFrames.show(section, list, "test_section", listOf("a"), 1))
        assertEquals(View.VISIBLE, section.visibility)
        assertFalse(framed())
    }
}
