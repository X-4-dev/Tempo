package com.cappielloantonio.tempo.glide

import android.graphics.drawable.GradientDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Round artist photos (the artist browser, its albums page, the Library card). Glide's crossfade
 * keeps the placeholder drawn under the photo, so a square placeholder showed as a square behind
 * each round photo (emulator, 2026-10-20).
 */
@RunWith(AndroidJUnit4::class)
class CircleAvatarTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    @Test
    fun theStandInUnderARoundPhotoIsRound() {
        val request = CustomGlideRequest.circle(
            screens.context,
            CustomGlideRequest.Builder.from(screens.context, "ar-1", CustomGlideRequest.ResourceType.Artist).build(),
        )

        for (drawable in listOf(request.placeholderDrawable, request.errorPlaceholder, request.fallbackDrawable)) {
            assertTrue("$drawable", drawable is GradientDrawable)
            assertEquals(GradientDrawable.OVAL, (drawable as GradientDrawable).shape)
        }
        assertEquals(0, request.errorId)
        assertEquals(0, request.fallbackId)
    }
}
