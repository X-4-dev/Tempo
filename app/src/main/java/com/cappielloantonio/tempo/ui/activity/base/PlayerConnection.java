package com.cappielloantonio.tempo.ui.activity.base;

import android.util.Log;
import android.widget.Toast;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.VisibleForTesting;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.service.MediaManager;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

/**
 * The one browser connected to the playback service for an activity and every screen in it (code
 * health UI-4). Each fragment and sheet used to connect a browser of its own: 18 binder binds, each
 * told of every player event, and three ways of releasing them.
 *
 * The browser connects when the activity starts (or when a screen first asks for it) and is released
 * when the activity stops, behind the queue commands already sent through it ({@link MediaManager#release}).
 * A screen asks for it in its {@code onStart} with {@link #browser(Fragment)}, and adds its
 * {@link Player.Listener}s with {@link #listen}, which takes them off again when the screen stops:
 * the browser outlives the screen now, so a listener left on it would leak the screen.
 *
 * A failed connection is said once (a toast) and forgotten, so the next screen to ask connects again.
 * Main thread only.
 */
@OptIn(markerClass = UnstableApi.class)
public final class PlayerConnection implements DefaultLifecycleObserver {
    private static final String TAG = "PlayerConnection";

    private static final Map<FragmentActivity, PlayerConnection> connections = new WeakHashMap<>();

    private final FragmentActivity activity;
    @Nullable
    private ListenableFuture<MediaBrowser> future;

    private PlayerConnection(FragmentActivity activity) {
        this.activity = activity;
    }

    /** The activity's connection, made on first use. */
    @MainThread
    @NonNull
    public static PlayerConnection of(@NonNull FragmentActivity activity) {
        PlayerConnection connection = connections.get(activity);
        if (connection == null) {
            connection = new PlayerConnection(activity);
            connections.put(activity, connection);
            activity.getLifecycle().addObserver(connection);
        }
        return connection;
    }

    /** The browser of the activity showing {@code fragment}. */
    @MainThread
    @NonNull
    public static ListenableFuture<MediaBrowser> browser(@NonNull Fragment fragment) {
        return of(fragment.requireActivity()).browser();
    }

    /** The activity's browser, connecting it if it isn't yet. Don't release it: the activity does. */
    @MainThread
    @NonNull
    public ListenableFuture<MediaBrowser> browser() {
        if (future == null) connect();
        return future;
    }

    private void connect() {
        ListenableFuture<MediaBrowser> connecting = MediaManager.connectBrowser(activity);
        future = connecting;
        MediaManager.browserOpened(connecting);
        connecting.addListener(() -> {
            if (!connecting.isDone() || connecting.isCancelled()) return;
            try {
                connecting.get();
            } catch (Exception e) {
                failed(connecting, e);
            }
        }, MoreExecutors.directExecutor());
    }

    // A connection that failed (the service didn't start) is said once and dropped, so the next ask retries
    private void failed(ListenableFuture<MediaBrowser> connecting, Exception e) {
        Log.e(TAG, "Couldn't connect to the playback service", e);
        if (future != connecting) return;
        MediaManager.browserClosed(connecting);
        future = null;
        if (activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
            Toast.makeText(activity, R.string.player_connection_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onStart(@NonNull LifecycleOwner owner) {
        browser();
    }

    @Override
    public void onStop(@NonNull LifecycleOwner owner) {
        release();
    }

    @Override
    public void onDestroy(@NonNull LifecycleOwner owner) {
        release();
        connections.remove(activity);
        owner.getLifecycle().removeObserver(this);
    }

    private void release() {
        if (future == null) return;
        MediaManager.browserClosed(future);
        MediaManager.release(future);
        future = null;
    }

    /**
     * Once {@code future} has connected, and only if {@code owner} is still started: runs
     * {@code onConnected} with the browser, and adds the listener it returns (if any) until
     * {@code owner} stops. A connection that failed or was released runs nothing.
     */
    @MainThread
    public static void listen(@NonNull LifecycleOwner owner, @Nullable ListenableFuture<MediaBrowser> future,
                              @NonNull Function<MediaBrowser, Player.Listener> onConnected) {
        if (future == null) return;
        future.addListener(() -> {
            if (!owner.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
            MediaBrowser browser = connected(future);
            if (browser == null) return;
            Player.Listener listener = onConnected.apply(browser);
            if (listener == null) return;
            browser.addListener(listener);
            owner.getLifecycle().addObserver(new DefaultLifecycleObserver() {
                @Override
                public void onStop(@NonNull LifecycleOwner stopped) {
                    browser.removeListener(listener);
                    stopped.getLifecycle().removeObserver(this);
                }
            });
        }, MoreExecutors.directExecutor());
    }

    /** The browser if {@code future} has connected, else null (still connecting, failed or released). */
    @Nullable
    public static MediaBrowser connected(@Nullable ListenableFuture<MediaBrowser> future) {
        if (future == null || !future.isDone() || future.isCancelled()) return null;
        try {
            return future.get();
        } catch (CancellationException | java.util.concurrent.ExecutionException | InterruptedException e) {
            return null;
        }
    }

    @VisibleForTesting
    static int openConnectionsForTesting() {
        return connections.size();
    }
}
