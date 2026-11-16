package com.cappielloantonio.tempo.glide;

import androidx.annotation.Nullable;

import com.bumptech.glide.load.HttpException;

import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLException;

import okhttp3.MediaType;
import okhttp3.Response;
import okhttp3.internal.http2.ConnectionShutdownException;
import okhttp3.internal.http2.StreamResetException;

/**
 * Which failed cover loads are worth asking again for ({@link Temporary}, retried once by
 * {@link CoverRetry}). Only failures that pass by themselves: a server that is down, refuses us, or
 * doesn't have the cover is not asked again, and neither is a timeout, which the plain-address
 * fallback already tries again and which most likely means the server is busy.
 */
final class CoverFailures {
    static final long RETRY_MS = 1_000;
    /** A server asking us to wait longer than this isn't asked again until the cover is next drawn. */
    static final long LONGEST_RETRY_AFTER_MS = 5_000;

    private static final Pattern SUBSONIC_ERROR_CODE = Pattern.compile("\"code\"\\s*:\\s*(\\d+)|\\bcode=\"(\\d+)\"");

    private CoverFailures() {
    }

    /** A failure that may pass by itself, worth asking again for after {@link #delayMs}. */
    static final class Temporary extends IOException {
        final long delayMs;

        Temporary(String message, long delayMs, @Nullable Throwable cause) {
            super(message, cause);
            this.delayMs = delayMs;
        }
    }

    /**
     * Navidrome answers a cover it can't resolve yet (during a scan, or before its artwork worker
     * reaches the album) with its stand-in image, marked no-store. Glide kept it in the disk cache,
     * so the album showed it until the cache was cleared.
     */
    static Temporary standIn() {
        return new Temporary("The server sent a stand-in, not the cover", RETRY_MS, null);
    }

    /** For an answer that isn't 2xx: 429 and 5xx from a busy server or a proxy are temporary. */
    static IOException forStatus(Response response) {
        int code = response.code();
        String message = "Request failed with status code: " + code;
        switch (code) {
            case 429:
            case 503: {
                long delay = retryAfterMs(response.header("Retry-After"));
                if (delay > LONGEST_RETRY_AFTER_MS) break;
                return new Temporary(message, Math.max(RETRY_MS, delay), new HttpException(message, code));
            }
            case 500:
            case 502:
            case 504:
                return new Temporary(message, RETRY_MS, new HttpException(message, code));
        }
        return new HttpException(message, code);
    }

    /** Retry-After in seconds, or 0 when there is none or it is a date. */
    private static long retryAfterMs(@Nullable String header) {
        if (header == null) return 0;
        try {
            return Math.max(0, Long.parseLong(header.trim())) * 1_000;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Navidrome sends most errors as a 200 with a Subsonic error, in JSON or XML. Glide saved such
     * an answer in its disk cache before it tried to decode it, so the cover was stuck like the
     * stand-in. Any text answer is an error; a missing or binary type is left to the decoder.
     */
    static boolean isErrorReply(@Nullable MediaType type) {
        if (type == null) return false;
        String subtype = type.subtype();
        return type.type().equals("text") || subtype.equals("json") || subtype.equals("xml")
                || subtype.endsWith("+json") || subtype.endsWith("+xml");
    }

    /** A generic Subsonic error (code 0, such as a locked database during a scan) is temporary. */
    static IOException forErrorReply(String reply) {
        Matcher matcher = SUBSONIC_ERROR_CODE.matcher(reply);
        if (matcher.find()) {
            String code = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            String message = "The server answered with Subsonic error " + code;
            // Compared as text: a code of more digits than an int holds threw here, in the image loader
            if (code.matches("0+")) return new Temporary(message, RETRY_MS, null);
            return new IOException(message);
        }
        return new IOException("The server answered with text, not an image");
    }

    /**
     * A connection that dropped (reset, closed by a proxy, a network handover, a body cut short)
     * is temporary. One that couldn't be made, a timeout, or a call we cancelled is not.
     */
    static IOException forException(IOException e, boolean cancelled) {
        if (cancelled || e instanceof Temporary) return e;
        if (e instanceof InterruptedIOException // timeouts
                || e instanceof UnknownHostException || e instanceof ConnectException
                || e instanceof NoRouteToHostException || e instanceof SSLException) {
            return e;
        }
        String message = e.getMessage();
        if (e instanceof StreamResetException || e instanceof ConnectionShutdownException
                || e instanceof SocketException || e instanceof EOFException
                || (message != null && message.contains("unexpected end of stream"))) {
            return new Temporary("The connection dropped", RETRY_MS, e);
        }
        return e;
    }
}
