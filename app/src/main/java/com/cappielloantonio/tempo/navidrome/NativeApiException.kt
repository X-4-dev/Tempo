package com.cappielloantonio.tempo.navidrome

import java.io.IOException

/** Why a native API request failed, sorted by what the sync does about it. */
sealed class NativeApiException(message: String) : Exception(message) {
    /** The server answered something this version of Tempo doesn't understand: an update is needed. */
    class ResponseChanged(val serverVersion: String?, detail: String) : NativeApiException(detail)

    /** The server refused the stored user name and password; [message] is the server's reason when it gave one. */
    class SignInAgain(detail: String = "401 after re-login") : NativeApiException(detail)

    /** The server refused a write (4xx); [reason] is its `error` text when it sent one. */
    class Refused(val code: Int, val reason: String?) : NativeApiException("HTTP $code${reason?.let { ": $it" } ?: ""}")

    /** A network failure or a server error: try again later. */
    open class Retryable(cause: Throwable?) : NativeApiException(cause?.toString() ?: "retry") {
        init {
            if (cause != null) initCause(cause)
        }
    }

    /** The server or the proxy in front of it gave up waiting (a read timeout, a 504). */
    class TimedOut(cause: Throwable?) : Retryable(cause)
}

/**
 * A transport failure met while the parser reads a body: the reader [NativeApi] hands the parser
 * rethrows its IOExceptions as this, so the parser doesn't take them for a malformed response.
 */
class TransportFailure(cause: IOException) : RuntimeException(cause) {
    override val cause: IOException get() = super.cause as IOException
}
