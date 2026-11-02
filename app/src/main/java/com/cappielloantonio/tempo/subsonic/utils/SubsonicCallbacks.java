package com.cappielloantonio.tempo.subsonic.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Retrofit callbacks for Subsonic requests. Each repository request used to spell out its own
 * anonymous callback and its own "successful, has a body, has a subsonic-response" test, with
 * slightly different null checks; a missed one crashed on a reply that left an element out.
 *
 * <p><b>Every read answers</b> (code health DATA-1): a repository read sets its LiveData, or calls
 * back, exactly once, whatever happens. Its data when the server answered (an empty list when it
 * answered "none"), and null when it didn't: no reply, an HTTP error or a refusal. So a LiveData not
 * yet set means "still loading", null means "couldn't load", and a screen never waits for good.
 * There is no one-argument {@code onReply}: a callback always says what a request with no reply does,
 * usually through {@link #onAnswer}.
 */
public final class SubsonicCallbacks {
    private SubsonicCallbacks() {}

    public interface Reply {
        /** @param response the reply's Subsonic response, or null (see {@link #responseOf}) */
        void onReply(@Nullable SubsonicResponse response);
    }

    /** For a request whose answer nobody reads: scrobbles, ratings, and server-side edits. */
    public static final Callback<ApiResponse> IGNORED = new Callback<ApiResponse>() {
        @Override
        public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
        }

        @Override
        public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
        }
    };

    /**
     * The Subsonic response of a 2xx reply, or null for an HTTP error, an empty body or a body
     * without one. A server's refusal is a response with status "failed" and no content.
     */
    @Nullable
    public static SubsonicResponse responseOf(@NonNull Response<ApiResponse> response) {
        ApiResponse body = response.isSuccessful() ? response.body() : null;
        return body != null ? body.getSubsonicResponse() : null;
    }

    /** Hands every reply to {@code onReply}, and runs {@code onFailure} when there was none. */
    public static Callback<ApiResponse> onReply(Reply onReply, Runnable onFailure) {
        return onReply(onReply, failure -> onFailure.run());
    }

    public interface Failure {
        void onFailure(@NonNull Throwable failure);
    }

    /** As {@link #onReply(Reply, Runnable)}, for a caller that reports why there was no reply. */
    public static Callback<ApiResponse> onReply(Reply onReply, Failure onFailure) {
        return new Callback<ApiResponse>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                onReply.onReply(responseOf(response));
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                onFailure.onFailure(t);
            }
        };
    }

    /** Hands every reply to {@code onAnswer}, and null for a request that got none (see the class's rule). */
    public static Callback<ApiResponse> onAnswer(Reply onAnswer) {
        return onReply(onAnswer, () -> onAnswer.onReply(null));
    }

    public interface Accepted {
        void onAccepted(@NonNull SubsonicResponse response);
    }

    /**
     * For a request that changes something on the server. Subsonic reports a refusal as HTTP 200
     * with status "failed", so the HTTP status alone can't tell a stored change from a rejected one.
     *
     * @param accepted the server said "ok"
     * @param refused  the server said "failed": it got the request and won't do it
     * @param failed   no word from the server: no reply, an HTTP error, or a body without a
     *                 Subsonic response (a proxy or captive portal)
     */
    public static Callback<ApiResponse> onAccepted(Accepted accepted, Runnable refused, Runnable failed) {
        return onReply(response -> {
            if (response == null) failed.run();
            else if (ResponseStatus.OK.equals(response.getStatus())) accepted.onAccepted(response);
            else refused.run();
        }, failed);
    }

    /** As {@link #onAccepted(Accepted, Runnable, Runnable)}, for a caller that treats a refusal as any failure. */
    public static Callback<ApiResponse> onAccepted(Accepted accepted, Runnable notAccepted) {
        return onAccepted(accepted, notAccepted, notAccepted);
    }
}
