package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogGithubTempoUpdateBinding;
import com.cappielloantonio.tempo.github.models.LatestRelease;
import com.cappielloantonio.tempo.util.IntentUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Objects;

public class GithubTempoUpdateDialog extends DialogFragment {
    private final LatestRelease latestRelease;

    public GithubTempoUpdateDialog(LatestRelease latestRelease) {
        this.latestRelease = latestRelease;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        DialogGithubTempoUpdateBinding bind = DialogGithubTempoUpdateBinding.inflate(getLayoutInflater());

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireActivity())
                .setView(bind.getRoot())
                .setTitle(R.string.github_update_dialog_title)
                .setPositiveButton(R.string.github_update_dialog_positive_button, (dialog, id) -> { })
                .setNegativeButton(R.string.github_update_dialog_negative_button, (dialog, id) -> { })
                .setNeutralButton(R.string.github_update_dialog_neutral_button, (dialog, id) -> { });

        return builder.create();
    }

    @Override
    public void onStart() {
        super.onStart();

        setButtonAction();
    }

    private void setButtonAction() {
        AlertDialog alertDialog = (AlertDialog) Objects.requireNonNull(getDialog());

        alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            openLink(latestRelease.getHtmlUrl());
            Objects.requireNonNull(getDialog()).dismiss();
        });

        alertDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            Preferences.setTempoUpdateReminder();
            Objects.requireNonNull(getDialog()).dismiss();
        });

        alertDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            openLink(getString(R.string.support_url));
            Objects.requireNonNull(getDialog()).dismiss();
        });
    }

    private void openLink(String link) {
        IntentUtil.openUrl(requireContext(), link);
    }
}