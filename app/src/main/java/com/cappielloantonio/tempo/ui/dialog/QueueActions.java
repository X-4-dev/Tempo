package com.cappielloantonio.tempo.ui.dialog;

import android.view.View;
import android.widget.PopupMenu;

import androidx.fragment.app.FragmentActivity;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.service.MediaManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;

/**
 * A queue's actions, shared by the chip row's long-press and the Manage sheet: rename, pin or
 * unpin, save as playlist, delete. Commands go through {@code browser}, the activity's, which
 * outlives the page they came from.
 */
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

        String id = queue.info.getId();
        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.queue_action_rename) RenameQueueDialog.show(activity, id, queue.info.getName());
            else if (itemId == R.id.queue_action_pin) MediaManager.pinQueue(id, true);
            else if (itemId == R.id.queue_action_unpin) MediaManager.pinQueue(id, false);
            else if (itemId == R.id.queue_action_save) SaveQueueAsPlaylistDialog.show(activity, queue, isCurrent, browser, null);
            else if (itemId == R.id.queue_action_delete) confirmDelete(activity, browser, queue, onNoneLeft);
            return true;
        });
        popup.show();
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
