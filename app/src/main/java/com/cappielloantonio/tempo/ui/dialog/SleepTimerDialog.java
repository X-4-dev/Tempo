package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.util.SleepTimerManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Picks a sleep timer: a number of minutes, the end of the current song, or a custom time
 * (Tempus #617). It sets {@link SleepTimerManager} directly, so it keeps working after the
 * screen is recreated (e.g. rotated) while it is open.
 */
public class SleepTimerDialog extends DialogFragment {
    private static final int[] MINUTES = {5, 10, 15, 20, 30, 45, 60};

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        // The minute choices, then "End of track" and "Custom…"
        String[] labels = new String[MINUTES.length + 2];
        for (int i = 0; i < MINUTES.length; i++) {
            labels[i] = getResources().getQuantityString(R.plurals.sleep_timer_minutes, MINUTES[i], MINUTES[i]);
        }
        int endOfTrack = MINUTES.length;
        int custom = MINUTES.length + 1;
        labels[endOfTrack] = getString(R.string.sleep_timer_end_of_track_label);
        labels[custom] = getString(R.string.sleep_timer_custom);

        SleepTimerManager timer = SleepTimerManager.getInstance();

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireActivity())
                .setTitle(R.string.sleep_timer_dialog_title)
                .setNegativeButton(R.string.sleep_timer_dialog_close, (dialog, id) -> dialog.cancel());

        if (timer.isActive()) {
            // A timer is running: say so and offer to cancel it (as Tempus, no new choice until then)
            builder.setMessage(timer.isEndOfTrack()
                    ? getString(R.string.sleep_timer_dialog_end_of_track_active)
                    : getString(R.string.sleep_timer_dialog_active_message, timer.getRemainingFormatted()));
            builder.setNeutralButton(R.string.sleep_timer_dialog_cancel_timer, (dialog, id) -> timer.cancelTimer());
        } else {
            builder.setItems(labels, (dialog, which) -> {
                if (which == custom) {
                    showCustomInputDialog();
                } else if (which == endOfTrack) {
                    timer.startEndOfTrack();
                } else {
                    timer.startTimer(MINUTES[which]);
                }
            });
        }

        return builder.create();
    }

    private void showCustomInputDialog() {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint(getString(R.string.sleep_timer_custom_hint));
        int dp16 = Math.round(16 * getResources().getDisplayMetrics().density);
        input.setPadding(dp16, dp16, dp16, dp16);

        new MaterialAlertDialogBuilder(requireActivity())
                .setTitle(R.string.sleep_timer_dialog_title)
                .setView(input)
                .setPositiveButton(R.string.sleep_timer_custom_set, (d, which) -> {
                    try {
                        int minutes = Integer.parseInt(input.getText().toString().trim());
                        if (minutes > 0) SleepTimerManager.getInstance().startTimer(minutes);
                    } catch (NumberFormatException ignored) {
                        // Empty or too long: nothing is set
                    }
                })
                .setNegativeButton(R.string.sleep_timer_dialog_close, null)
                .show();
    }
}
