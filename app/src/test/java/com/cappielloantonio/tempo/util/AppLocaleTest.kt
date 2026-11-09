package com.cappielloantonio.tempo.util

import android.content.Context
import android.os.Build
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The application's and the services' strings in the in-app language on Android 11 and 12, where
 * AppCompat applies it only to its activities (v1 review UTIL-3): queue names were saved in the
 * phone's language. Robolectric runs Android 15 here, so the version is passed in, and the
 * language comes from Settings: on 15 AppCompat keeps it in the system's LocaleManager, which
 * Robolectric doesn't store (AppCompat's own answer, used once an activity has read it, was checked
 * on an Android 12 emulator).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en")
class AppLocaleTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val plain = context.resources
    private val holder = AppLocale.Holder()

    @After
    fun tearDown() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    private fun queueName(sdk: Int) = holder.resources(context, plain, sdk).getString(R.string.queue_name_manual)

    private fun greekInSettings() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString("language", "el").commit()
    }

    @Test
    fun onAndroid12TheSettingsLanguageIsUsedBeforeAnyScreenHasOpened() {
        // A service started with no screen: AppCompat doesn't know the language yet
        greekInSettings()
        assertEquals("Ουρά", queueName(Build.VERSION_CODES.S))
    }

    @Test
    fun onAndroid11TooTheChosenLanguageIsUsed() {
        greekInSettings()
        assertEquals("Ουρά", queueName(Build.VERSION_CODES.R))
    }

    @Test
    fun thePhonesLanguageWhenNoneIsChosen() {
        assertEquals("Queue", queueName(Build.VERSION_CODES.S))
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString("language", "default").commit()
        assertSame(plain, holder.resources(context, plain, Build.VERSION_CODES.S))
    }

    @Test
    fun fromAndroid13TheSystemDoesItSoTheResourcesAreLeftAlone() {
        greekInSettings()
        assertSame(plain, holder.resources(context, plain, Build.VERSION_CODES.TIRAMISU))
    }

    @Test
    fun theLocalizedResourcesAreKeptUntilTheLanguageChanges() {
        greekInSettings()
        val first = holder.resources(context, plain, Build.VERSION_CODES.S)
        assertSame(first, holder.resources(context, plain, Build.VERSION_CODES.S))

        PreferenceManager.getDefaultSharedPreferences(context).edit().putString("language", "fr").commit()
        val other = holder.resources(context, plain, Build.VERSION_CODES.S)
        assertNotSame(first, other)
        assertEquals("fr", other.configuration.locales[0].language)
    }

    @Test
    fun notYetAttachedTheContextsOwnResourcesAreUsed() {
        greekInSettings()
        assertSame(plain, holder.resources(null, plain, Build.VERSION_CODES.S))
    }
}
