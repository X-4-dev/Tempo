package com.cappielloantonio.tempo.testing;

import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Error;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;

import java.io.IOException;
import java.util.function.Consumer;

import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.ResponseBody;
import okio.Timeout;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * A Subsonic request that a test answers by hand: a reply, an HTTP error or a network failure. The
 * repository under test enqueues it as it would a Retrofit call.
 */
public final class FakeCall implements Call<ApiResponse> {
    public final String method;
    private final Object[] args;
    private final Timeout timeout = new Timeout();
    private Callback<ApiResponse> callback;
    private boolean canceled;
    private boolean sentInBackground;

    FakeCall(String method, Object[] args) {
        this.method = method;
        this.args = args != null ? args : new Object[0];
    }

    @SuppressWarnings("unchecked")
    public <T> T arg(int index) {
        return (T) args[index];
    }

    public boolean isSent() {
        return callback != null;
    }

    /** Whether it was sent from {@code SubsonicHttpClient.runInBackground}, in the background lane. */
    public boolean isSentInBackground() {
        return sentInBackground;
    }

    /** Answers with status "ok" and whatever {@code fill} puts in the response. */
    public void reply(Consumer<SubsonicResponse> fill) {
        reply(fill, "http://localhost/rest/" + method);
    }

    /** As {@link #reply(Consumer)}, for a request sent to {@code url} (its query is read by some callers). */
    public void reply(Consumer<SubsonicResponse> fill, String url) {
        SubsonicResponse response = new SubsonicResponse();
        response.setStatus(ResponseStatus.OK);
        fill.accept(response);
        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(response);
        replyBody(body, url);
    }

    /** Answers with status "failed", as a server refusing the request does (with HTTP 200). */
    public void refuse(int code, String message) {
        Error error = new Error();
        error.setCode(code);
        error.setMessage(message);
        SubsonicResponse response = new SubsonicResponse();
        response.setStatus(ResponseStatus.FAILED);
        response.setError(error);
        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(response);
        replyBody(body, "http://localhost/rest/" + method);
    }

    /** Answers HTTP 200 with this body; {@code new ApiResponse()} is a JSON body without "subsonic-response". */
    public void replyBody(ApiResponse body) {
        replyBody(body, "http://localhost/rest/" + method);
    }

    private void replyBody(ApiResponse body, String url) {
        okhttp3.Response raw = new okhttp3.Response.Builder()
                .request(new Request.Builder().url(url).build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .build();
        callback().onResponse(this, Response.success(body, raw));
    }

    /** Answers with an HTTP error status and no Subsonic body. */
    public void httpError(int code) {
        callback().onResponse(this, Response.error(code, ResponseBody.create("error", MediaType.get("text/plain"))));
    }

    /** The request never got a reply: no network, a timeout, or a body that wasn't JSON. */
    public void fail() {
        callback().onFailure(this, new IOException("no network"));
    }

    /** The request ran out of its deadline, as OkHttp reports a call timeout. */
    public void timeOut() {
        callback().onFailure(this, new java.io.InterruptedIOException("timeout"));
    }

    private Callback<ApiResponse> callback() {
        if (callback == null) throw new AssertionError(method + " was built but never sent");
        return callback;
    }

    @Override
    public void enqueue(@NonNull Callback<ApiResponse> callback) {
        if (this.callback != null) throw new IllegalStateException("Already executed: " + method);
        this.callback = callback;
        sentInBackground = SubsonicHttpClient.isInBackground();
    }

    @NonNull
    @Override
    public Response<ApiResponse> execute() {
        throw new UnsupportedOperationException("The app only enqueues Subsonic calls");
    }

    @Override
    public boolean isExecuted() {
        return callback != null;
    }

    @Override
    public void cancel() {
        canceled = true;
    }

    @Override
    public boolean isCanceled() {
        return canceled;
    }

    @NonNull
    @Override
    public Call<ApiResponse> clone() {
        return new FakeCall(method, args);
    }

    @NonNull
    @Override
    public Request request() {
        return new Request.Builder().url("http://localhost/rest/" + method).build();
    }

    @NonNull
    @Override
    public Timeout timeout() {
        return timeout;
    }

    @NonNull
    @Override
    public String toString() {
        return method;
    }
}
