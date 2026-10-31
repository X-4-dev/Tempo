package com.cappielloantonio.tempo.ui.activity

import android.util.TypedValue
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.MainScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The signature colour (UI refresh §1): Slate in both modes (was Indigo until 2026-10-31), never the wallpaper's colours. */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
class ThemeColoursTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun primary(): Int {
        val value = TypedValue()
        screen.activity.theme.resolveAttribute(com.google.android.material.R.attr.colorPrimary, value, true)
        return value.data
    }

    @Test
    fun thePrimaryIsSlate() {
        screen.signedIn().launch()

        assertEquals(Integer.toHexString(0xFF4D6378.toInt()), Integer.toHexString(primary()))
    }

    @Test
    @Config(qualifiers = "night")
    fun theDarkPrimaryIsLightSlate() {
        screen.signedIn().launch()

        assertEquals(Integer.toHexString(0xFFB3C7DA.toInt()), Integer.toHexString(primary()))
    }
}
