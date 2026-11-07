package com.cappielloantonio.tempo.ui.activity;

import android.app.Activity;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.subsonic.models.Share;
import com.google.common.util.concurrent.ListenableFuture;

/**
 * What the pages, sheets and dialogs ask of the activity they live in (code health UI-B4): its player
 * (the browser, the mini player and its sheet), the bottom navigation, and the login. MainActivity is
 * the one host; the pages reach it through {@link #of} instead of casting to MainActivity.
 */
public interface PlayerHost {
    /** The host of {@code fragment}'s activity. */
    @NonNull
    static PlayerHost of(@NonNull Fragment fragment) {
        return (PlayerHost) fragment.requireActivity();
    }

    /** The host {@code activity} is, or null if it is none (a test's activity, or none any more). */
    @Nullable
    static PlayerHost from(@Nullable Activity activity) {
        return activity instanceof PlayerHost ? (PlayerHost) activity : null;
    }

    /** The activity's one player browser (PlayerConnection). */
    ListenableFuture<MediaBrowser> getMediaBrowserListenableFuture();

    /** Shows the mini player (collapsed) or hides it. */
    void setBottomSheetInPeek(boolean isVisible);

    /** Shows the mini player: what a page does once it has started something playing. */
    default void showMiniPlayer() {
        setBottomSheetInPeek(true);
    }

    /**
     * Shows {@code activity}'s mini player after a wait (songs read or fetched after the tap), unless
     * the activity is gone: the screen turned meanwhile, and the new one brings its own mini player
     * up once the songs play (MainActivity.peekWhilePlaying).
     */
    static void showMiniPlayerOf(@Nullable Activity activity) {
        if (activity == null || activity.isDestroyed()) return;
        PlayerHost host = from(activity);
        if (host != null) host.showMiniPlayer();
    }

    /** The player's sheet shown at all (pages that cover the whole screen hide it). */
    void setBottomSheetVisibility(boolean visibility);

    void setBottomNavigationBarVisibility(boolean visibility);

    void collapseBottomSheetDelayed();

    void expandBottomSheet();

    void setBottomSheetDraggableState(boolean isDraggable);

    /** The player's sheet, to anchor a snackbar above it. */
    @NonNull
    View playerSheet();

    /** Plays a share from its first song, as its own queue. */
    void playShare(@NonNull Share share);

    /** Logs out. */
    void quit();

    /** Opens the app once logged in. */
    void goFromLogin();
}
