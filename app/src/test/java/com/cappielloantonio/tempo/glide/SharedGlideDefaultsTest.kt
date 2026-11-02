package com.cappielloantonio.tempo.glide

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.EmptySignature
import com.bumptech.glide.signature.ObjectKey
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A cover request carries its own options. It used to set them as the defaults of the context's shared
 * RequestManager, so every later load on that manager, cover or not, took the last cover's signature,
 * corners and stand-ins.
 */
@RunWith(AndroidJUnit4::class)
class SharedGlideDefaultsTest {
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
    fun aCoverRequestLeavesTheSharedDefaultsAlone() {
        CustomGlideRequest.Builder.from(screens.context, "al-1", CustomGlideRequest.ResourceType.Album).build()

        val other = Glide.with(screens.context).load("https://example.org/a.png")

        assertEquals(EmptySignature.obtain(), other.signature)
        assertEquals(0, other.errorId)
        assertFalse(other.isTransformationSet)
    }

    @Test
    fun aCoverRequestStillCarriesItsOwnOptions() {
        val album = CustomGlideRequest.Builder.from(screens.context, "al-1", CustomGlideRequest.ResourceType.Album)

        for (request in listOf(album.build(), album.plain())) {
            assertEquals(ObjectKey("al-1"), request.signature)
            assertEquals(R.drawable.ic_placeholder_album, request.errorId)
            assertTrue(request.isTransformationSet)
        }
    }
}
