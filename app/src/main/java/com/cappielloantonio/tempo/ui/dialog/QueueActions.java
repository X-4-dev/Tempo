package com.cappielloantonio.tempo.ui.dialog;

import android.os.Bundle;
import android.view.View;
import android.widget.PopupMenu;

import androidx.annotation.OptIn;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.util.Constants;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.function.LongSupplier;

/**
 * A queue's actions, shared by the chip row's long-press and the Manage sheet: rename, pin or
 * unpin, save as playlist, delete; a generator's queue adds regenerate and edit rules. Commands go through {@code browser}, the activity's, which
 * outlives the page they came from.
 */
@OptIn(markerClass = UnstableApi.class)
public final class QueueActions {
    // Deleting a queue longer than this asks first
    static final int CONFIRM_OVER_SONGS = 20;

    private QueueActions() {
    }

    public static void show(View anchor, FragmentActivity activity, ListenableFuture<MediaBrowser> browser,
                            QueueSummary queue, boolean isCurrent, Runnable onNoneLeft) {
        PopupMenu popup = new PopupMenu(activity, anchor);
        popup.inflate(R.menu.queue_actions_menu);
        boolean pinned = queue.info.getPinned();
        popup.getMenu().findItem(R.id.queue_action_pin).setVisible(!pinned);
        popup.getMenu().findItem(R.id.queue_action_unpin).setVisible(pinned);
        Long generatorId = generatorOf(queue);
        popup.getMenu().findItem(R.id.queue_action_regenerate).setVisible(generatorId != null);
        popup.getMenu().findItem(R.id.queue_action_edit_rules).setVisible(generatorId != null);

        String id = queue.info.getId();
        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.queue_action_rename) RenameQueueDialog.show(activity, id, queue.info.getName());
            else if (itemId == R.id.queue_action_pin) MediaManager.pinQueue(id, true);
            else if (itemId == R.id.queue_action_unpin) MediaManager.pinQueue(id, false);
            else if (itemId == R.id.queue_action_regenerate && generatorId != null) regenerate(activity, generatorId, isCurrent);
            else if (itemId == R.id.queue_action_edit_rules && generatorId != null) editRules(activity, generatorId);
            else if (itemId == R.id.queue_action_save) SaveQueueAsPlaylistDialog.show(activity, queue, isCurrent, browser, savedName(queue, generatorId));
            else if (itemId == R.id.queue_action_delete) confirmDelete(activity, browser, queue, onNoneLeft);
            return true;
        });
        popup.show();
    }

    // When "today" is, for a generator queue saved as a playlist (tests set it)
    @VisibleForTesting
    static LongSupplier clock = System::currentTimeMillis;

    /** The generator a queue belongs to, or null for any other queue. */
    @Nullable
    private static Long generatorOf(QueueSummary queue) {
        if (!QueueSource.Type.GENERATOR.name().equals(queue.info.getSourceType()) || queue.info.getSourceId() == null) return null;
        try {
            return Long.parseLong(queue.info.getSourceId());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // A generator queue's playlist is named "<name> <today>" (spec §8); any other queue's, the queue's
    @Nullable
    private static String savedName(QueueSummary queue, @Nullable Long generatorId) {
        return generatorId != null ? SmartLabels.savedPlaylistName(queue.info.getName(), clock.getAsLong()) : null;
    }

    /** On the playing queue it asks first (§11.4); elsewhere it regenerates without starting playback. */
    private static void regenerate(FragmentActivity activity, long generatorId, boolean isCurrent) {
        GeneratorRunner runner = GeneratorRunner.get();
        if (!isCurrent) {
            runner.later(r -> r.run(generatorId, GeneratorRunner.Trigger.REGENERATE, false));
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setMessage(R.string.generator_replace_playing)
                .setPositiveButton(R.string.generator_replace, (dialog, which) -> runner.later(r -> r.run(generatorId, GeneratorRunner.Trigger.REGENERATE, true)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void editRules(FragmentActivity activity, long generatorId) {
        if (!(activity instanceof MainActivity)) return;
        MainActivity main = (MainActivity) activity;
        Bundle bundle = new Bundle();
        bundle.putLong(Constants.GENERATOR_ID, generatorId);
        main.setBottomSheetInPeek(true);
        main.navController.navigate(R.id.smartPlaylistBuilderFragment, bundle);
    }

    /** Deletes the queue, asking first when it holds more than {@value #CONFIRM_OVER_SONGS} songs. */
    public static void confirmDelete(FragmentActivity activity, ListenableFuture<MediaBrowser> browser,
                                     QueueSummary queue, Runnable onNoneLeft) {
        Runnable delete = () -> MediaManager.deleteQueue(browser, queue.info.getId(), onNoneLeft);
        if (queue.getSongCount() <= CONFIRM_OVER_SONGS) {
            delete.run();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setMessage(activity.getString(R.string.queue_delete_confirm, queue.info.getName(), queue.getSongCount()))
                .setPositiveButton(R.string.queue_delete, (dialog, which) -> delete.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
