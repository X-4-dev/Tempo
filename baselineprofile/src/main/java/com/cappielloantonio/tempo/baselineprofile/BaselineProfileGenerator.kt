package com.cappielloantonio.tempo.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the app's Baseline Profile (code health BLD-1): the classes and methods of a cold start
 * and the first minutes ([firstMinutes]), compiled ahead of time when the app is installed, so the
 * first runs after an install or update aren't interpreted. Run with
 * `./gradlew :app:generateDegoogledReleaseBaselineProfile`; the profile lands in the app's sources.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    // Start-up alone: the startup profile says which code to place first, so a whole session in it
    // would leave start-up with no advantage
    @Test
    fun startUp() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
    }

    @Test
    fun session() = rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
        pressHome()
        startActivityAndWait()
        firstMinutes()
    }
}
