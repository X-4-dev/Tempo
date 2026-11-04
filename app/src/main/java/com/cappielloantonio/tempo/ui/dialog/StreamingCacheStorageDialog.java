package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.DialogFragment;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogStreamingCacheStorageBinding;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

@OptIn(markerClass = UnstableApi.class)
public class StreamingCacheStorageDialog extends DialogFragment {
    /**
     * The fragment result sent on the activity's fragment manager when the storage changes, with
     * {@link #EXTERNAL}: a result, not a callback, so a dialog re-created after a rotation still
     * reaches Settings (code health ARCH-4; the callback was lost then).
     */
    public static final String RESULT = "streaming_cache_storage_changed";
    public static final String EXTERNAL = "external";

    public StreamingCacheStorageDialog() {
    }

    private void changed(boolean external) {
        Bundle result = new Bundle();
        result.putBoolean(EXTERNAL, external);
        getParentFragmentManager().setFragmentResult(RESULT, result);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        DialogStreamingCacheStorageBinding bind = DialogStreamingCacheStorageBinding.inflate(getLayoutInflater());

        return new MaterialAlertDialogBuilder(getActivity())
                .setView(bind.getRoot())
                .setTitle(R.string.streaming_cache_storage_dialog_title)
                .setPositiveButton(R.string.streaming_cache_storage_external_dialog_positive_button, null)
                .setNegativeButton(R.string.streaming_cache_storage_internal_dialog_negative_button, null)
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
                int currentPreference = Preferences.getStreamingCacheStoragePreference();
                int newPreference = 1;

                if (currentPreference != newPreference) {
                    Preferences.setStreamingCacheStoragePreference(newPreference);
                    changed(true);
                }

                dialog.dismiss();
            });

            Button negativeButton = dialog.getButton(Dialog.BUTTON_NEGATIVE);
            negativeButton.setOnClickListener(v -> {
                int currentPreference = Preferences.getStreamingCacheStoragePreference();
                int newPreference = 0;

                if (currentPreference != newPreference) {
                    Preferences.setStreamingCacheStoragePreference(newPreference);
                    changed(false);
                }

                dialog.dismiss();
            });
        }
    }
}
