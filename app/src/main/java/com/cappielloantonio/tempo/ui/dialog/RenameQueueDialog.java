package com.cappielloantonio.tempo.ui.dialog;

import android.widget.FrameLayout;

import androidx.fragment.app.FragmentActivity;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.service.MediaManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/** Renames a queue; a blank name changes nothing (QueueManager ignores it). */
public final class RenameQueueDialog {
    private RenameQueueDialog() {
    }

    public static void show(FragmentActivity activity, String queueId, String currentName) {
        TextInputLayout layout = new TextInputLayout(activity);
        TextInputEditText field = new TextInputEditText(layout.getContext());
        field.setSingleLine(true);
        field.setText(currentName);
        field.setSelectAllOnFocus(true);
        layout.addView(field);

        FrameLayout frame = new FrameLayout(activity);
        int side = activity.getResources().getDimensionPixelSize(R.dimen.spacing_xl);
        frame.setPadding(side, activity.getResources().getDimensionPixelSize(R.dimen.spacing_sm), side, 0);
        frame.addView(layout);

        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.queue_rename)
                .setView(frame)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        MediaManager.renameQueue(queueId, field.getText() != null ? field.getText().toString() : ""))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
