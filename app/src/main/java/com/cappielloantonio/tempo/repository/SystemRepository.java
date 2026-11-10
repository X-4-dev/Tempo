package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.interfaces.SystemCallback;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.util.AccountScope;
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
     * Whether the server answered that it doesn't accept the saved login: status "failed" with
     * Subsonic error 40 (wrong user name or password) or 41 (token login not allowed for this user).
     */
    public static boolean isRejectedLogin(@Nullable SubsonicResponse response) {
        if (response == null || !"failed".equals(response.getStatus()) || response.getError() == null) return false;
        Integer code = response.getError().getCode();
        return code != null && (code == 40 || code == 41);
    }

    /**
     * Why a server can't be used: null for Navidrome (in any case), else "Tempo works with Navidrome
     * only" with the server's type, or "unknown" when it gives none.
     */
    @Nullable
    public static String notNavidromeMessage(@NonNull Context context, @NonNull SubsonicResponse response) {
        String type = response.getType();
        if ("navidrome".equalsIgnoreCase(type)) return null;
        String shown = type == null || type.isEmpty() ? context.getString(R.string.login_server_type_unknown) : type;
        return context.getString(R.string.login_not_navidrome, shown);
    }

    public void checkUserCredential(@NonNull SystemCallback callback) {
        App.getSubsonicClientInstance(false)
                .getSystemClient()
                .ping()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull retrofit2.Response<ApiResponse> response) {
                        if (response.body() != null) {
                            // A status-less reply (a JSON 200 from something that isn't a Subsonic server) threw here,
                            // and so did one with "subsonic-response": null (code health DATA-5)
                            SubsonicResponse reply = response.body().getSubsonicResponse();
                            String status = reply != null ? reply.getStatus() : null;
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
                                String token = response.raw().request().url().queryParameter("t");
                                String salt = response.raw().request().url().queryParameter("s");
                                callback.onSuccess(token, salt);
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
    public void probe(@NonNull Subsonic client, long timeoutMs, @NonNull PingAnswer answer) {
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
    @NonNull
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

    /** How long a refreshed extension list stands before {@link #refreshExtensions} asks again. */
    public static final long REFRESH_MS = 60_000L;

    // When the extension list was last asked for again; NEVER: not since start-up or the last account switch
    private static final long NEVER = Long.MIN_VALUE / 2;
    private static volatile long lastRefresh = NEVER;

    static {
        AccountScope.onSwitch(() -> lastRefresh = NEVER);
    }

    /**
     * Reads the server's extension list again and saves it, then runs {@code onDone} on the main
     * thread, whatever happened (plan 3): Navidrome advertises AudioMuse's engines only once its first
     * poll ends, and an engine can come back mid-session, while the session reads the list once. At most
     * once per {@link #REFRESH_MS}; a call within it runs {@code onDone} at once. A failed read, or an
     * answer without a list, keeps the saved one.
     */
    public void refreshExtensions(@NonNull Runnable onDone) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRefresh < REFRESH_MS) {
            onDone.run();
            return;
        }
        lastRefresh = now;
        App.getSubsonicClientInstance(false)
                .getSystemClient()
                .getOpenSubsonicExtensions()
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getOpenSubsonicExtensions() != null) {
                        Preferences.setOpenSubsonicExtensions(response.getOpenSubsonicExtensions());
                    }
                    onDone.run();
                }, onDone));
    }

    @NonNull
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
}
