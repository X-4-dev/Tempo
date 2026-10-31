package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;

import com.cappielloantonio.tempo.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Asks before the songs picked on Downloads are removed from the device (they would have to be
 * downloaded again). A dialog fragment, so the question outlives a rotation; Remove sets
 * {@link #RESULT} on the fragment manager it was shown on, and the page removes its picks.
 */
public class RemoveDownloadsDialog extends DialogFragment {
    public static final String RESULT = "remove_downloads_confirmed";
    private static final String COUNT = "remove_downloads_count";

    public static RemoveDownloadsDialog newInstance(int count) {
        Bundle args = new Bundle();
        args.putInt(COUNT, count);
        RemoveDownloadsDialog dialog = new RemoveDownloadsDialog();
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        int count = requireArguments().getInt(COUNT);
        return new MaterialAlertDialogBuilder(requireContext())
                .setMessage(getResources().getQuantityString(R.plurals.download_select_remove_confirm, count, count))
                .setPositiveButton(R.string.downloaded_bottom_sheet_remove, (dialog, which) -> getParentFragmentManager().setFragmentResult(RESULT, Bundle.EMPTY))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }
}
