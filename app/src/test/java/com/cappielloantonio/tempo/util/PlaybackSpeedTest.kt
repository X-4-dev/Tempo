package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.util.PlaybackSpeed.MAX_SPEED
import com.cappielloantonio.tempo.util.PlaybackSpeed.MIN_SPEED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSpeedTest {

    @Test
    fun pitchStaysAsRecordedByDefault() {
        val parameters = PlaybackSpeed.parameters(1.5f, false, true, 0.8f)

        assertEquals(1.5f, parameters.speed, 0f)
        assertEquals(1.0f, parameters.pitch, 0f)
    }

    @Test
    fun pitchFollowsTheSpeedWhenEnabled() {
        assertEquals(1.5f, PlaybackSpeed.parameters(1.5f, true, false, 0.8f).pitch, 0f)
    }

    @Test
    fun manualPitchWinsWhenBothAreEnabled() {
        assertEquals(0.8f, PlaybackSpeed.parameters(1.5f, true, true, 0.8f).pitch, 0f)
    }

    @Test
    fun normalizeClampsAndRoundsToSteps() {
        assertEquals(0.25f, PlaybackSpeed.normalizeSpeed(0.1f), 0.0001f)
        assertEquals(2.0f, PlaybackSpeed.normalizeSpeed(3.0f), 0.0001f)
        assertEquals(1.25f, PlaybackSpeed.normalizeSpeed(1.26f), 0.0001f)
        // An old cycle-button value is kept
        assertEquals(0.8f, PlaybackSpeed.normalizeSpeed(0.8f), 0.0001f)
    }

    @Test
    fun normalSpeedSitsInTheMiddleOfTheSlider() {
        assertEquals(1.0f, PlaybackSpeed.toSlider(1.0f, MIN_SPEED, MAX_SPEED), 0.0001f)
        assertEquals(PlaybackSpeed.SLIDER_FROM, PlaybackSpeed.toSlider(MIN_SPEED, MIN_SPEED, MAX_SPEED), 0.0001f)
        assertEquals(PlaybackSpeed.SLIDER_TO, PlaybackSpeed.toSlider(MAX_SPEED, MIN_SPEED, MAX_SPEED), 0.0001f)
    }

    @Test
    fun sliderPositionsRoundTrip() {
        for (step in 5..40) {
            val speed = step * PlaybackSpeed.SPEED_STEP
            val back = PlaybackSpeed.fromSlider(PlaybackSpeed.toSlider(speed, MIN_SPEED, MAX_SPEED), MIN_SPEED, MAX_SPEED)
            assertEquals(speed, PlaybackSpeed.normalizeSpeed(back), 0.0001f)
        }
    }

    @Test
    fun sameStepComparesEqualDespiteFloatError() {
        assertTrue(PlaybackSpeed.isSame(PlaybackSpeed.normalizeSpeed(0.95f + 0.05f), 1.0f))
        assertFalse(PlaybackSpeed.isSame(1.05f, 1.0f))
    }
}
