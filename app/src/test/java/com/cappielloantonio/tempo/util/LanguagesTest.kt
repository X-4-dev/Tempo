package com.cappielloantonio.tempo.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Tempo is in English and Greek only (2026-10-26): its users speak those two. */
@RunWith(AndroidJUnit4::class)
class LanguagesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun settingsOffersTheSystemLanguageEnglishAndGreek() {
        assertEquals(listOf("default", "en", "el"), UIUtil.getLangPreferenceDropdownEntries(context).values.toList())
    }

    @Test
    @Config(qualifiers = "el")
    fun inGreekTheAppIsInGreek() {
        assertEquals("Ρυθμίσεις", context.getString(R.string.menu_settings_button))
        assertEquals("Δεκαετία 1960", context.getString(R.string.song_list_page_decade, 1960))
    }

    // Someone stuck in a language they can't read can still find their own (v1 review UTIL-10)
    @Test
    fun eachLanguageIsNamedInItself() {
        assertEquals(listOf("English", "Ελληνικά"), UIUtil.getLangPreferenceDropdownEntries(context).keys.drop(1))
    }

    // A language Tempo no longer has falls back to English
    @Test
    @Config(qualifiers = "de")
    fun inGermanTheAppIsInEnglish() {
        assertEquals("Settings", context.getString(R.string.menu_settings_button))
    }
}
