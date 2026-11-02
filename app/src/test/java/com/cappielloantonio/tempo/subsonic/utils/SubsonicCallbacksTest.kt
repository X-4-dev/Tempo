package com.cappielloantonio.tempo.subsonic.utils

import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.Mockito.mock
import retrofit2.Call
import retrofit2.Response
import java.io.IOException

class SubsonicCallbacksTest {
    @Suppress("UNCHECKED_CAST")
    private val call = mock(Call::class.java) as Call<ApiResponse>

    private val events = mutableListOf<String>()

    private fun ok(): Pair<ApiResponse, SubsonicResponse> {
        val response = SubsonicResponse().apply { status = ResponseStatus.OK }
        return ApiResponse().apply { subsonicResponse = response } to response
    }

    private fun httpError(): Response<ApiResponse> =
        Response.error(500, "down".toResponseBody("text/plain".toMediaType()))

    @Test
    fun theResponseOfASuccessfulReply() {
        val (body, response) = ok()

        assertSame(response, SubsonicCallbacks.responseOf(Response.success(body)))
    }

    @Test
    fun noResponseForAnHttpErrorOrAnEmptyBody() {
        assertNull(SubsonicCallbacks.responseOf(httpError()))
        assertNull(SubsonicCallbacks.responseOf(Response.success<ApiResponse>(null)))
    }

    @Test
    fun aRefusalIsAResponse() {
        // "failed" replies come with HTTP 200 and are for the caller to read
        val refusal = SubsonicResponse().apply { status = ResponseStatus.FAILED }

        assertSame(refusal, SubsonicCallbacks.responseOf(Response.success(ApiResponse().apply { subsonicResponse = refusal })))
    }

    @Test
    fun onReplyWithAFailureRunsIt() {
        val callback = SubsonicCallbacks.onReply({ events.add("reply") }, Runnable { events.add("no reply") })

        callback.onFailure(call, IOException("offline"))

        assertEquals(listOf("no reply"), events)
    }

    @Test
    fun aFailureHandlerGetsTheReason() {
        val callback = SubsonicCallbacks.onReply({ events.add("reply") }, SubsonicCallbacks.Failure { events.add("failed: " + it.message) })

        callback.onFailure(call, IOException("timeout"))

        assertEquals(listOf("failed: timeout"), events)
    }

    @Test
    fun onAnswerAnswersAMissingReplyAsNull() {
        val callback = SubsonicCallbacks.onAnswer { events.add("answer ${it?.status}") }

        callback.onResponse(call, Response.success(ok().first))
        callback.onFailure(call, IOException("offline"))

        assertEquals(listOf("answer ok", "answer null"), events)
    }

    @Test
    fun ignoredTakesAnything() {
        SubsonicCallbacks.IGNORED.onResponse(call, httpError())
        SubsonicCallbacks.IGNORED.onFailure(call, IOException("offline"))
    }

    // ---- onAccepted: requests that change something (DATA-7) ----------------------------------------

    private fun accepted() = SubsonicCallbacks.onAccepted({ events.add("accepted") }, { events.add("refused") }, { events.add("failed") })

    @Test
    fun onAcceptedTellsAnOkFromARefusal() {
        val refusal = ApiResponse().apply { subsonicResponse = SubsonicResponse().apply { status = ResponseStatus.FAILED } }

        accepted().onResponse(call, Response.success(ok().first))
        accepted().onResponse(call, Response.success(refusal))

        assertEquals(listOf("accepted", "refused"), events)
    }

    @Test
    fun onAcceptedCountsNoWordFromTheServerAsAFailure() {
        accepted().onFailure(call, IOException("offline"))
        accepted().onResponse(call, httpError())
        // A 200 whose body isn't a Subsonic response: a proxy or captive portal
        accepted().onResponse(call, Response.success(com.google.gson.Gson().fromJson("{\"subsonic-response\": null}", ApiResponse::class.java)))

        assertEquals(listOf("failed", "failed", "failed"), events)
    }

    // ---- Answers for an account no longer in use (code health NET-3) ----------------------------

    @Test
    fun aReadAnsweredAfterASwitchOfAccountAnswersCouldntLoad() {
        val callback = SubsonicCallbacks.onAnswer { response -> events.add(if (response == null) "couldn't load" else "data") }

        com.cappielloantonio.tempo.util.AccountScope.switched()
        callback.onResponse(call, Response.success(ok().first))

        assertEquals(listOf("couldn't load"), events)
    }

    @Test
    fun aChangeAnsweredAfterASwitchOfAccountIsDropped() {
        // A failure would queue it to be sent again, to the new account
        val accepted = SubsonicCallbacks.onAccepted({ events.add("accepted") }, Runnable { events.add("refused") }, Runnable { events.add("failed") })
        val cancelled = SubsonicCallbacks.onAccepted({ events.add("accepted") }, Runnable { events.add("refused") }, Runnable { events.add("failed") })

        com.cappielloantonio.tempo.util.AccountScope.switched()
        accepted.onResponse(call, Response.success(ok().first))
        cancelled.onFailure(call, IOException("Canceled"))

        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun aChangeAnsweredForTheSameAccountStillFails() {
        val callback = SubsonicCallbacks.onAccepted({ events.add("accepted") }, Runnable { events.add("refused") }, Runnable { events.add("failed") })

        callback.onFailure(call, IOException("offline"))

        assertEquals(listOf("failed"), events)
    }
}
