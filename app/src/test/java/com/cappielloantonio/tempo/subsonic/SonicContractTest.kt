package com.cappielloantonio.tempo.subsonic

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil
import com.cappielloantonio.tempo.util.Preferences
import com.google.gson.Gson
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The AudioMuse answers and extension names Tempo reads (spec 2026-11-09 §4.6). */
@RunWith(AndroidJUnit4::class)
class SonicContractTest {
    private lateinit var server: FakeSubsonic

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun sonicMatchParses() {
        val json = """{"subsonic-response":{"status":"ok","sonicMatch":[
            {"entry":{"id":"s1","title":"One"},"similarity":0.91},
            {"similarity":0.5},
            {"entry":{"id":"s2","title":"Two"},"similarity":0.42}]}}"""
        val r = Gson().fromJson(json, ApiResponse::class.java).subsonicResponse
        assertEquals(listOf("s1", null, "s2"), r.sonicMatch!!.map { it.entry?.id })
        assertEquals(0.91, r.sonicMatch!![0].similarity!!, 1e-9)
    }

    @Test
    fun anAlchemyAnswerIsSonicMatch() {
        val json = """{"subsonic-response":{"status":"ok","sonicMatch":[
            {"entry":{"id":"s9","title":"Nine"},"similarity":0.77},
            {"entry":{"id":"x1","title":"Other"},"similarity":0.61}]}}"""
        val r = Gson().fromJson(json, ApiResponse::class.java).subsonicResponse
        assertEquals(listOf("s9", "x1"), r.sonicMatch!!.map { it.entry?.id })
        assertEquals(0.77, r.sonicMatch!![0].similarity!!, 1e-9)
        assertEquals("ALCHEMY", QueueSource.Type.ALCHEMY.name)
    }

    @Test
    fun anOkAnswerWithoutSonicMatchHasNone() {
        val r = Gson().fromJson("""{"subsonic-response":{"status":"ok"}}""", ApiResponse::class.java).subsonicResponse
        assertNull(r.sonicMatch)
    }

    @Test
    fun eachExtensionIsDetectedByName() {
        Sonic.advertise("sonicSimilarity", "audioMuseRadio")
        assertTrue(OpenSubsonicExtensionsUtil.isSonicSimilarityAvailable())
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseRadioAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseClapAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseAlchemyAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseLlmAvailable())
    }

    @Test
    fun theOtherThreeAreDetectedToo() {
        Sonic.advertise("audioMuseClap", "audioMuseAlchemy", "audioMuseLlm")
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseClapAvailable())
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseAlchemyAvailable())
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseLlmAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isSonicSimilarityAvailable())
    }

    @Test
    fun noExtensionsBeforeOpenSubsonicIsKnown() {
        Sonic.advertise("sonicSimilarity", "audioMuseRadio", "audioMuseClap", "audioMuseAlchemy", "audioMuseLlm")
        Preferences.setOpenSubsonic(false)
        assertFalse(OpenSubsonicExtensionsUtil.isSonicSimilarityAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseRadioAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseClapAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseAlchemyAvailable())
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseLlmAvailable())
    }

    @Test
    fun suggestionsParse() {
        val json = """{"subsonic-response":{"status":"ok","suggestion":["rainy night","upbeat funk"]}}"""
        val r = Gson().fromJson(json, ApiResponse::class.java).subsonicResponse
        assertEquals(listOf("rainy night", "upbeat funk"), r.suggestion)
    }

    @Test
    fun noSuggestionsIsEmpty() {
        val empty = Gson().fromJson("""{"subsonic-response":{"status":"ok","suggestion":[]}}""", ApiResponse::class.java).subsonicResponse
        assertEquals(emptyList<String>(), empty.suggestion)
        val absent = Gson().fromJson("""{"subsonic-response":{"status":"ok"}}""", ApiResponse::class.java).subsonicResponse
        assertNull(absent.suggestion)
    }

    @Test
    fun aTextSearchAnswerIsSonicMatch() {
        val json = """{"subsonic-response":{"status":"ok","sonicMatch":[
            {"entry":{"id":"s7","title":"Rain"},"similarity":0.31},
            {"entry":{"id":"s2","title":"Night"},"similarity":0.29}]}}"""
        val r = Gson().fromJson(json, ApiResponse::class.java).subsonicResponse
        assertEquals(listOf("s7", "s2"), r.sonicMatch!!.map { it.entry?.id })
        assertEquals(0.31, r.sonicMatch!![0].similarity!!, 1e-9)
    }

    @Test
    fun aSearchBySoundHasItsOwnQueueType() {
        val source = QueueSource(QueueSource.Type.SONIC_TEXT, "rainy night", "rainy night")
        assertEquals("SONIC_TEXT", source.type.name)
    }

    @Test
    fun aPromptAnswerHasItsNameAndMatches() {
        val json = """{"subsonic-response":{"status":"ok","name":"upbeat 90s British guitar music","sonicMatch":[
            {"entry":{"id":"s9","title":"Nine"},"similarity":-1},
            {"entry":{"id":"x1","title":"Other"},"similarity":-1}]}}"""
        val r = Gson().fromJson(json, ApiResponse::class.java).subsonicResponse
        assertEquals("upbeat 90s British guitar music", r.name)
        assertEquals(listOf("s9", "x1"), r.sonicMatch!!.map { it.entry?.id })
        assertEquals(-1.0, r.sonicMatch!![0].similarity!!, 1e-9)
        assertEquals("PROMPT", QueueSource.Type.PROMPT.name)
    }

    @Test
    fun textIsAvailableWithClapOrLlm() {
        Sonic.advertise("audioMuseClap")
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseTextAvailable())
        Sonic.advertise("audioMuseLlm")
        assertTrue(OpenSubsonicExtensionsUtil.isAudioMuseTextAvailable())
        Sonic.advertise("sonicSimilarity", "audioMuseAlchemy", "audioMuseRadio")
        assertFalse(OpenSubsonicExtensionsUtil.isAudioMuseTextAvailable())
    }
}
