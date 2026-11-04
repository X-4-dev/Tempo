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

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        firstMinutes()
    }
}
