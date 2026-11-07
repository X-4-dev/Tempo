package com.cappielloantonio.tempo.ui.dialog;

import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.util.Constants;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** What long-pressing a genre tile offers (Genres catalogue, Library): an instant mix of the genre. */
@OptIn(markerClass = UnstableApi.class)
public final class GenreMixMenu {
    private GenreMixMenu() {}

    public static void show(Fragment fragment, Bundle bundle) {
        Genre genre = bundle.getParcelable(Constants.GENRE_OBJECT);
        if (genre == null || genre.getGenre() == null) return;

        androidx.fragment.app.FragmentActivity activity = fragment.requireActivity();
        PlayerHost host = PlayerHost.of(fragment);
        // The mix outlives the menu and the page, so it uses the activity's browser and the
        // application context for its toasts
        Context appContext = activity.getApplicationContext();
        MediaActions.Later later = MediaActions.later(activity);

        new MaterialAlertDialogBuilder(activity)
                .setTitle(genre.getGenre())
                .setItems(new CharSequence[]{activity.getString(R.string.song_bottom_sheet_instant_mix)}, (dialog, which) -> {
                    Toast.makeText(appContext, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
                    MediaManager.startGenreMix(host.getMediaBrowserListenableFuture(), genre.getGenre(),
                            later::showMiniPlayer,
                            () -> Toast.makeText(appContext, R.string.genre_mix_empty, Toast.LENGTH_SHORT).show());
                })
                .show();
    }
}
