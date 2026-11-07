package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogStarredSyncBinding;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.StarredSync;
import com.cappielloantonio.tempo.viewmodel.StarredSyncViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Asks before turning on the sync of starred tracks, albums or artists (B20 adds albums and
 * artists, Tempus f854f496 and ee738bc4, as one dialog). Cancel turns the setting back off and
 * tells the caller through {@link #REQUEST_CANCELLED} (Tempus e24063e4), so its switch follows.
 */
@OptIn(markerClass = UnstableApi.class)
public class StarredSyncDialog extends DialogFragment {
    public static final String REQUEST_CANCELLED = "starred_sync_cancelled";
    public static final String ARG_KIND = "kind";

    private StarredSyncViewModel starredSyncViewModel;
    private StarredSync.Kind kind;

    public static StarredSyncDialog newInstance(StarredSync.Kind kind) {
        Bundle args = new Bundle();
        args.putString(ARG_KIND, kind.name());
        StarredSyncDialog dialog = new StarredSyncDialog();
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        DialogStarredSyncBinding bind = DialogStarredSyncBinding.inflate(getLayoutInflater());

        kind = StarredSync.Kind.valueOf(requireArguments().getString(ARG_KIND, StarredSync.Kind.TRACKS.name()));
        starredSyncViewModel = new ViewModelProvider(requireActivity()).get(StarredSyncViewModel.class);

        int title;
        int summary;
        switch (kind) {
            case ALBUMS:
                title = R.string.starred_album_sync_dialog_title;
                summary = R.string.starred_album_sync_dialog_summary;
                break;
            case ARTISTS:
                title = R.string.starred_artist_sync_dialog_title;
                summary = R.string.starred_artist_sync_dialog_summary;
                break;
            default:
                title = R.string.starred_sync_dialog_title;
                summary = R.string.starred_sync_dialog_summary;
                break;
        }
        bind.starredSyncDialogSummary.setText(summary);

        return new MaterialAlertDialogBuilder(requireActivity())
                .setView(bind.getRoot())
                .setTitle(title)
                .setPositiveButton(R.string.starred_sync_dialog_positive_button, null)
                .setNeutralButton(R.string.starred_sync_dialog_neutral_button, null)
                .setNegativeButton(R.string.starred_sync_dialog_negative_button, null)
                .create();
    }

    @Override
    public void onResume() {
        super.onResume();
        setButtonAction();
    }

    private void setButtonAction() {
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog) getDialog();

        if (dialog != null) {
            Button positiveButton = dialog.getButton(Dialog.BUTTON_POSITIVE);
            positiveButton.setOnClickListener(v -> {
                // Waits for the server's answer (a fresh LiveData with no placeholder value), not tied
                // to the dialog: the downloads still start if the screen turns meanwhile
                positiveButton.setEnabled(false);
                Context app = requireContext().getApplicationContext();
                LiveDataUtils.observeAnswer(starredSyncViewModel.getGroups(kind), groups -> {
                    if (groups != null) StarredSyncRepository.downloadMissing(app, groups);
                    if (isAdded()) dialog.dismiss();
                });
            });

            Button neutralButton = dialog.getButton(Dialog.BUTTON_NEUTRAL);
            neutralButton.setOnClickListener(v -> {
                setSyncEnabled(kind, true);
                dialog.dismiss();
            });

            Button negativeButton = dialog.getButton(Dialog.BUTTON_NEGATIVE);
            negativeButton.setOnClickListener(v -> {
                cancelSync();
                dialog.dismiss();
            });
        }
    }

    // Back or a tap outside the dialog: as Cancel, or the switch would stay on without having asked
    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        cancelSync();
    }

    private void cancelSync() {
        setSyncEnabled(kind, false);
        Bundle result = new Bundle();
        result.putString(ARG_KIND, kind.name());
        getParentFragmentManager().setFragmentResult(REQUEST_CANCELLED, result);
    }

    private static void setSyncEnabled(StarredSync.Kind kind, boolean enabled) {
        switch (kind) {
            case ALBUMS:
                Preferences.setStarredAlbumsSyncEnabled(enabled);
                break;
            case ARTISTS:
                Preferences.setStarredArtistsSyncEnabled(enabled);
                break;
            default:
                Preferences.setStarredSyncEnabled(enabled);
                break;
        }
    }
}
