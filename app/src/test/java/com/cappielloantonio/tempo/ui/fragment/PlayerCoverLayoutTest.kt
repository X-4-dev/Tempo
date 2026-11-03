package com.cappielloantonio.tempo.ui.fragment

import android.view.LayoutInflater
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.databinding.InnerFragmentPlayerCoverBinding
import com.cappielloantonio.tempo.testing.ThemedActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * The cover's tap overlay and its tap hint are drawn over the cover. The cover was raised to 8dp
 * for its shadow (5f3d51e), which drew it above both: a tap opened the overlay, but behind the
 * cover, where it couldn't be seen or used (emulator check K10).
 */
@RunWith(AndroidJUnit4::class)
class PlayerCoverLayoutTest {
    private fun z(view: View) = view.elevation + view.translationZ

    @Test
    fun theOverlayAndTheTapHintAreAboveTheCover() {
        val activity = Robolectric.buildActivity(ThemedActivity::class.java).setup().get()
        val bind = InnerFragmentPlayerCoverBinding.inflate(LayoutInflater.from(activity))
        val cover = z(bind.nowPlayingSongCoverSwipeLayout)

        assertTrue("overlay above the cover", z(bind.nowPlayingSongCoverButtonGroup) > cover)
        assertTrue("tap hint above the cover", z(bind.nowPlayingTapButton) > cover)
    }
}
