package com.cappielloantonio.tempo.ui.dialog;

import com.cappielloantonio.tempo.AppContainer;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogSaveQueueAsPlaylistBinding;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.PlaylistSongIds;
import com.cappielloantonio.tempo.util.QueuePlaylistSelection;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * "Save as playlist…" for a queue: its songs in track order (not shuffle order), optionally only
 * from the current song on, into a new playlist, added to one, or replacing one's songs. Saving
 * never changes the queue.
 */
public final class SaveQueueAsPlaylistDialog {
    private SaveQueueAsPlaylistDialog() {
    }

    /**
     * Reads the queue's songs off the main thread, then asks. {@code browser} gives the current
     * queue's playing song; {@code nameSuggestion} (null: the queue's name) prefills a new playlist.
     */
    public static void show(FragmentActivity activity, QueueSummary summary, boolean isCurrent,
                            @Nullable ListenableFuture<MediaBrowser> browser, @Nullable String nameSuggestion) {
        String queueId = summary.getInfo().getId();
        String name = nameSuggestion != null ? nameSuggestion : summary.getInfo().getName();
        boolean offersFromCurrent = QueuePlaylistSelection.offersFromCurrent(isCurrent, summary.getCurrentTrackOrder());
        Executor main = ContextCompat.getMainExecutor(activity);

        MediaManager.runInBackground(() -> {
            List<Child> rows = AppContainer.get().queues().getMedia(queueId);
            main.execute(() -> {
                if (activity.isFinishing() || activity.isDestroyed() || rows.isEmpty()) return;

                int playerIndex = -1;
                String currentId = null;
                MediaBrowser connected = isCurrent ? done(browser) : null;
                if (connected != null) {
                    playerIndex = connected.getCurrentMediaItemIndex();
                    MediaItem item = connected.getCurrentMediaItem();
                    currentId = item != null ? item.mediaId : null;
                }
                ask(activity, rows, name, offersFromCurrent && currentId != null, currentId, playerIndex);
            });
        });
    }

    @Nullable
    private static MediaBrowser done(@Nullable ListenableFuture<MediaBrowser> browser) {
        if (browser == null || !browser.isDone() || browser.isCancelled()) return null;
        try {
            return browser.get();
        } catch (Exception e) {
            return null;
        }
    }

    private static void ask(FragmentActivity activity, List<Child> rows, String name, boolean offersFromCurrent,
                            @Nullable String currentId, int playerIndex) {
        DialogSaveQueueAsPlaylistBinding bind = DialogSaveQueueAsPlaylistBinding.inflate(LayoutInflater.from(activity));
        bind.saveQueueFromCurrent.setVisibility(offersFromCurrent ? View.VISIBLE : View.GONE);

        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.save_queue_title)
                .setView(bind.getRoot())
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        Selection songs = () -> new ArrayList<>(QueuePlaylistSelection.select(rows,
                offersFromCurrent && bind.saveQueueFromCurrent.isChecked(), currentId, playerIndex));

        bind.saveQueueNew.setOnClickListener(v -> {
            Bundle bundle = new Bundle();
            PlaylistSongIds.put(bundle, songs.get());
            bundle.putString(Constants.PLAYLIST_NAME_SUGGESTION, name);
            PlaylistEditorDialog editor = new PlaylistEditorDialog();
            editor.setArguments(bundle);
            editor.show(activity.getSupportFragmentManager(), null);
            dialog.dismiss();
        });
        bind.saveQueueAdd.setOnClickListener(v -> {
            PlaylistChooserDialog.open(activity.getSupportFragmentManager(), songs.get());
            dialog.dismiss();
        });
        bind.saveQueueReplace.setOnClickListener(v -> {
            PlaylistChooserDialog.openReplace(activity.getSupportFragmentManager(), songs.get());
            dialog.dismiss();
        });

        dialog.show();
    }

    private interface Selection {
        ArrayList<Child> get();
    }
}
