package com.cappielloantonio.tempo.ui.dialog;

import android.content.Context;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Asks before the queue is cleared: clearing stops playback and deletes the stored queue, and
 * there is no way back.
 */
public class ClearQueueDialog {
    private ClearQueueDialog() {
    }

    public static void show(@NonNull Context context, @NonNull Runnable onClear) {
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.clear_queue_dialog_title)
                .setMessage(R.string.clear_queue_dialog_summary)
                .setPositiveButton(R.string.clear_queue_dialog_positive_button, (dialog, which) -> onClear.run())
                .setNegativeButton(R.string.clear_queue_dialog_negative_button, null)
                .show();
    }
}
