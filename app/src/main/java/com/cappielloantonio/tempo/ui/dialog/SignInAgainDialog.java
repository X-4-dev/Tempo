package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.DialogFragment;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * The server refuses the saved login (Subsonic error 40 or 41: its password changed, say), which
 * nothing said before: every page loaded nothing and songs didn't play (v1 review NET-6). Go to
 * login logs out; Not now isn't asked again for a day.
 */
@OptIn(markerClass = UnstableApi.class)
public class SignInAgainDialog extends DialogFragment {
    public static final String TAG = "SignInAgainDialog";

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Dialog popup = new MaterialAlertDialogBuilder(requireActivity())
                .setTitle(R.string.sign_in_again_dialog_title)
                .setMessage(R.string.sign_in_again_dialog_summary)
                .setPositiveButton(R.string.server_unreachable_dialog_neutral_button, (dialog, id) -> {
                    PlayerHost host = PlayerHost.from(getActivity());
                    if (host != null) host.quit();
                })
                .setNegativeButton(R.string.battery_optimization_negative_button, (dialog, id) -> Preferences.setSignInAgainAsked())
                .create();
        popup.setCanceledOnTouchOutside(false);
        setCancelable(false);
        return popup;
    }
}
