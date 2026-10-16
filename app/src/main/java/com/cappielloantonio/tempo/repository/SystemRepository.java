package com.cappielloantonio.tempo.repository;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.github.models.LatestRelease;
import com.cappielloantonio.tempo.interfaces.SystemCallback;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.ServerAddressCheck;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class SystemRepository {
    /**
     * Why a server can't be used: null for Navidrome (in any case), else "Tempo works with Navidrome
     * only" with the server's type, or "unknown" when it gives none.
     */
    public static String notNavidromeMessage(Context context, SubsonicResponse response) {
        String type = response.getType();
        if ("navidrome".equalsIgnoreCase(type)) return null;
        String shown = type == null || type.isEmpty() ? context.getString(R.string.login_server_type_unknown) : type;
        return context.getString(R.string.login_not_navidrome, shown);
    }

    public void checkUserCredential(SystemCallback callback) {
        App.getSubsonicClientInstance(false)
                .getSystemClient()
                .ping()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull retrofit2.Response<ApiResponse> response) {
                        if (response.body() != null) {
                            // A status-less reply (a JSON 200 from something that isn't a Subsonic server) threw here
                            String status = response.body().getSubsonicResponse().getStatus();
                            if (ResponseStatus.FAILED.equals(status)) {
                                com.cappielloantonio.tempo.subsonic.models.Error apiError = response.body().getSubsonicResponse().getError();
                                callback.onError(new Exception(apiError != null ? apiError.getCode() + " - " + apiError.getMessage() : "Unknown server error"));
                            } else if (ResponseStatus.OK.equals(status)) {
                                SubsonicResponse answer = response.body().getSubsonicResponse();
                                String refusal = notNavidromeMessage(App.getContext(), answer);
                                if (refusal != null) {
                                    callback.onError(new Exception(refusal));
                                    return;
                                }
                                Preferences.setServerVersion(answer.getServerVersion());
                                String password = response.raw().request().url().queryParameter("p");
                                String token = response.raw().request().url().queryParameter("t");
                                String salt = response.raw().request().url().queryParameter("s");
                                callback.onSuccess(password, token, salt);
                            } else {
                                callback.onError(new Exception("Empty response"));
                            }
                        } else {
                            callback.onError(new Exception(String.valueOf(response.code())));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        callback.onError(new Exception(t.getMessage()));
                    }
                });
    }

    public interface PingAnswer {
        /** The server's response, or null when it didn't answer or refused. */
        void onAnswer(SubsonicResponse response);
    }

    /**
     * Pings through {@code client} rather than the shared one, giving up after {@code timeoutMs}.
     * Answers on the main thread, exactly once.
     */
    public void probe(Subsonic client, long timeoutMs, PingAnswer answer) {
        Call<ApiResponse> call = client.getSystemClient().ping();
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS);
        call.enqueue(SubsonicCallbacks.onAnswer(answer::onAnswer));
    }

    /**
     * Checks that the address in use reaches the server, giving up after the configured timeout
     * (B19): a server that doesn't answer shows "server unreachable" sooner. The login check and the
     * local-address probe keep their own deadlines.
     *
     * <p>A ping that runs out of its deadline is sent once more before it counts as unanswered: at a
     * cold start the first connection alone outlasted it (4.3 s against the default 4 s on the
     * emulator) and showed "server unreachable" for a server that was answering, while the
     * connection it waited for was open by then. Any other failure answers at once.
     */
    public MutableLiveData<SubsonicResponse> ping() {
        MutableLiveData<SubsonicResponse> pingResult = new MutableLiveData<>();
        ping(pingResult, true);
        return pingResult;
    }

    private void ping(MutableLiveData<SubsonicResponse> pingResult, boolean mayRetry) {
        Call<ApiResponse> call = App.getSubsonicClientInstance(false).getSystemClient().ping();
        call.timeout().timeout(ServerAddressCheck.pingTimeoutSeconds(Preferences.getNetworkPingTimeout(), Preferences.isInUseServerAddressLocal()), TimeUnit.SECONDS);
        call.enqueue(SubsonicCallbacks.onReply(pingResult::postValue, failure -> {
            if (mayRetry && failure instanceof InterruptedIOException) {
                ping(pingResult, false);
            } else {
                pingResult.postValue(null);
            }
        }));
    }

    public MutableLiveData<List<OpenSubsonicExtension>> getOpenSubsonicExtensions() {
        MutableLiveData<List<OpenSubsonicExtension>> extensionsResult = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getSystemClient()
                .getOpenSubsonicExtensions()
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null) extensionsResult.postValue(response.getOpenSubsonicExtensions());
                }, () -> extensionsResult.postValue(null)));

        return extensionsResult;
    }

    public MutableLiveData<LatestRelease> checkTempoUpdate() {
        MutableLiveData<LatestRelease> latestRelease = new MutableLiveData<>();

        App.getGithubClientInstance()
                .getReleaseClient()
                .getLatestRelease()
                .enqueue(new Callback<LatestRelease>() {
                    @Override
                    public void onResponse(@NonNull Call<LatestRelease> call, @NonNull Response<LatestRelease> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            latestRelease.postValue(response.body());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<LatestRelease> call, @NonNull Throwable t) {
                        latestRelease.postValue(null);
                    }
                });

        return latestRelease;
    }
}
