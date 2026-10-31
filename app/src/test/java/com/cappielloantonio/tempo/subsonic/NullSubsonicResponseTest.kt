package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus
import com.google.gson.GsonBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.interfaces.SystemCallback
import com.cappielloantonio.tempo.repository.OpenRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.repository.SystemRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * What the API's JSON parsing gives for a reply without a usable "subsonic-response" (code health
 * DATA-5): a body that leaves it out keeps ApiResponse's FAILED default, but one that sends it as
 * null replaces the default with null, although Kotlin declares the property non-null. Callbacks
 * that read `getSubsonicResponse().getX()` then throw a NullPointerException.
 */
class NullSubsonicResponseTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic

    @Before
    fun setUp() {
        server = FakeSubsonic()
    }

    @After
    fun tearDown() {
        server.close()
    }

    /** A 200 reply whose "subsonic-response" is null, as Gson parses {"subsonic-response": null}. */
    private fun nullBody(): ApiResponse = ApiResponse().also {
        ApiResponse::class.java.getDeclaredField("subsonicResponse").apply { isAccessible = true }.set(it, null)
    }

    // As RetrofitClient builds it
    private val gson = GsonBuilder().setLenient().create()

    @Test
    fun aReplyWithoutTheElementKeepsTheFailedDefault() {
        val reply = gson.fromJson("{}", ApiResponse::class.java)
        assertEquals(ResponseStatus.FAILED, reply.subsonicResponse.status)
    }

    @Test
    fun aReplyWithTheElementSetToNullHasNone() {
        val reply = gson.fromJson("""{"subsonic-response": null}""", ApiResponse::class.java)
        assertNull(reply.subsonicResponse as Any?)
    }

    // ---- The callbacks that read it without a check ---------------------------------------------

    @Test
    fun lyricsByArtistAndTitleAnswerNothingInsteadOfCrashing() {
        val lyrics = SongRepository().getSongLyrics(Child(id = "s1", artist = "A", title = "T"))
        server.only("getLyrics").replyBody(nullBody())
        assertNull(lyrics.value)
    }

    @Test
    fun lyricsBySongIdAnswerNothingInsteadOfCrashing() {
        val lyrics = OpenRepository().getLyricsBySongId("s1")
        server.only("getLyricsBySongId").replyBody(nullBody())
        assertFalse(lyrics.isInitialized)
    }

    @Test
    fun theLoginCheckReportsAnEmptyResponseInsteadOfCrashing() {
        var error: Exception? = null
        SystemRepository().checkUserCredential(object : SystemCallback {
            override fun onError(exception: Exception) {
                error = exception
            }
        })
        server.only("ping").replyBody(nullBody())
        assertEquals("Empty response", error?.message)
    }
}
