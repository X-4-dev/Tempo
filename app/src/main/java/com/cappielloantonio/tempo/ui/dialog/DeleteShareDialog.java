package com.cappielloantonio.tempo.ui.dialog;

import com.cappielloantonio.tempo.AppContainer;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * "Delete this link?" for a share (owner's rule: a destructive action asks first). A dialog fragment,
 * so the question is still there after a rotation: as a plain dialog it went away, and the answer with
 * it. The link is deleted once Delete is tapped; Library's shares are read again once the server has
 * deleted it, and a refusal or no answer is said.
 */
public class DeleteShareDialog extends DialogFragment {
    private static final String TAG = "DeleteShareDialog";

    /** Asks on {@code fragmentManager} (the activity's: the sheet that asks closes at once). */
    public static void show(@NonNull FragmentManager fragmentManager, @NonNull Share share) {
        Bundle args = new Bundle();
        args.putParcelable(Constants.SHARE_OBJECT, share);
        DeleteShareDialog dialog = new DeleteShareDialog();
        dialog.setArguments(args);
        dialog.show(fragmentManager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Share share = requireArguments().getParcelable(Constants.SHARE_OBJECT);
        return new MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.share_delete_confirm)
                .setPositiveButton(R.string.share_bottom_sheet_delete, (dialog, which) -> delete(share))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        // Red, as Delete on the sheet that asked
        Button delete = ((AlertDialog) requireDialog()).getButton(DialogInterface.BUTTON_POSITIVE);
        if (delete != null) delete.setTextColor(MaterialColors.getColor(delete, androidx.appcompat.R.attr.colorError));
    }

    private void delete(@Nullable Share share) {
        if (share == null || share.getId() == null) return;
        // Both outlive this dialog, which closes as the request goes
        LibraryViewModel library = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        Context app = requireContext().getApplicationContext();
        AppContainer.get().sharing().deleteShare(share.getId(), library::refreshShares,
                () -> Toast.makeText(app, R.string.share_delete_failed, Toast.LENGTH_SHORT).show());
    }
}
