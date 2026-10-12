package com.cappielloantonio.tempo.util

import androidx.media3.common.PlaybackParameters

/**
 * Playback speed and pitch (Tempus #376, #413, #857): the player parameters for a speed, and the
 * speed dialog's arithmetic. The sliders are piecewise linear so 1.0 sits in the middle: the left
 * half covers [MIN_SPEED, 1.0], the right half [1.0, MAX_SPEED].
 */
object PlaybackSpeed {
    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 2.0f
    const val SPEED_STEP = 0.05f
    const val DEFAULT_SPEED = 1.0f
    const val MIN_PITCH = 0.25f
    const val MAX_PITCH = 2.0f
    const val PITCH_STEP = 0.05f
    const val DEFAULT_PITCH = 1.0f
    const val SLIDER_FROM = 0.5f
    const val SLIDER_TO = 1.5f

    /** The parameters for [speed] with the saved pitch settings. */
    @JvmStatic
    fun parameters(speed: Float): PlaybackParameters = parameters(
        speed,
        Preferences.isPlaybackSpeedPitchEnabled(),
        Preferences.isPlaybackSpeedManualPitchEnabled(),
        Preferences.getPlaybackSpeedManualPitch()
    )

    /** Pitch stays as recorded unless [pitchEnabled]; then it follows the speed, or [manualPitch]. */
    @JvmStatic
    fun parameters(speed: Float, pitchEnabled: Boolean, manualPitchEnabled: Boolean, manualPitch: Float): PlaybackParameters {
        val pitch = when {
            !pitchEnabled -> DEFAULT_PITCH
            manualPitchEnabled -> manualPitch
            else -> speed
        }
        return PlaybackParameters(speed, pitch)
    }

    /** Clamps [value] to [min, max] and rounds it to a multiple of [step]. */
    @JvmStatic
    fun normalize(value: Float, min: Float, max: Float, step: Float): Float {
        val clamped = value.coerceIn(min, max)
        return Math.round(clamped / step) * step
    }

    @JvmStatic
    fun normalizeSpeed(speed: Float): Float = normalize(speed, MIN_SPEED, MAX_SPEED, SPEED_STEP)

    @JvmStatic
    fun normalizePitch(pitch: Float): Float = normalize(pitch, MIN_PITCH, MAX_PITCH, PITCH_STEP)

    /** The slider position for a speed or pitch [value] in [min, max]. */
    @JvmStatic
    fun toSlider(value: Float, min: Float, max: Float): Float {
        val clamped = value.coerceIn(min, max)
        return if (clamped <= 1f) {
            SLIDER_FROM + (clamped - min) / (1f - min) * (1f - SLIDER_FROM)
        } else {
            1f + (clamped - 1f) / (max - 1f) * (SLIDER_TO - 1f)
        }
    }

    /** The speed or pitch in [min, max] for a slider position. */
    @JvmStatic
    fun fromSlider(sliderValue: Float, min: Float, max: Float): Float {
        return if (sliderValue <= 1f) {
            min + (sliderValue - SLIDER_FROM) / (1f - SLIDER_FROM) * (1f - min)
        } else {
            1f + (sliderValue - 1f) / (SLIDER_TO - 1f) * (max - 1f)
        }
    }

    /** Whether [a] and [b] are the same step (float steps never compare exactly). */
    @JvmStatic
    fun isSame(a: Float, b: Float): Boolean = Math.abs(a - b) < 0.001f
}
