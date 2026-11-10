package com.cappielloantonio.tempo.sonic

import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.AccountScope
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Test

/** The journey's remembered start belongs to the account that picked it (spec 2026-11-09 T9). */
class SonicJourneyTest {
    @After
    fun tearDown() {
        SonicJourney.start = null
    }

    @Test
    fun anAccountSwitchForgetsTheStart() {
        SonicJourney.start = Child("s1")
        AccountScope.switched()
        assertNull(SonicJourney.start)
    }
}
