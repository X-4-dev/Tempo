package com.cappielloantonio.tempo.ui.dialog;

import androidx.appcompat.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogShareUpdateBinding;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.cappielloantonio.tempo.viewmodel.ShareBottomSheetViewModel;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointForward;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Date;
import java.util.Objects;

/**
 * Edits a share link's description and expiry. The link comes in the arguments (v1 review COMP-1:
 * it was read from the share sheet's view model, filled just before the sheet closed, so after
 * process death the dialog came back alone with none and crashed). A link with no expiry keeps
 * none unless a date is picked.
 */
public class ShareUpdateDialog extends DialogFragment {
    private static final String TAG = "ShareUpdateDialog";
    private static final String STATE_EXPIRATION = "expiration";

    /** Shown on {@code fragmentManager} (the activity's: the sheet that asks closes at once). */
    public static void show(@NonNull FragmentManager fragmentManager, @NonNull Share share) {
        Bundle args = new Bundle();
        args.putParcelable(Constants.SHARE_OBJECT, share);
        ShareUpdateDialog dialog = new ShareUpdateDialog();
        dialog.setArguments(args);
        dialog.show(fragmentManager, TAG);
    }

    private DialogShareUpdateBinding bind;
    private LibraryViewModel libraryViewModel;
    private ShareBottomSheetViewModel shareBottomSheetViewModel;

    private MaterialDatePicker<Long> datePicker;

    private String descriptionTextView;
    private String expirationTextView;
    /** Milliseconds; null while the link has no expiry and none was picked (the server's is kept). */
    @Nullable
    private Long expiration;

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        libraryViewModel = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);

        shareBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(ShareBottomSheetViewModel.class);
        Share share = getArguments() == null ? null : getArguments().getParcelable(Constants.SHARE_OBJECT);
        if (share != null) shareBottomSheetViewModel.setShare(share);

        bind = DialogShareUpdateBinding.inflate(getLayoutInflater());

        if (share != null) {
            // Once per dialog: onStart runs again on every return to the app and would overwrite
            // what was typed (COMP-2); a re-created dialog's fields restore their own text
            if (savedInstanceState == null) {
                bind.shareDescriptionTextView.setText(share.getDescription());
                expiration = share.getExpires() == null ? null : share.getExpires().getTime();
            } else if (savedInstanceState.containsKey(STATE_EXPIRATION)) {
                expiration = savedInstanceState.getLong(STATE_EXPIRATION);
            }
            setShareCalendar();
        }

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(bind.getRoot())
                .setTitle(R.string.share_update_dialog_title)
                .setPositiveButton(R.string.share_update_dialog_positive_button, (dialog, id) -> {
                })
                .setNegativeButton(R.string.share_update_dialog_negative_button, (dialog, id) -> dialog.cancel())
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();

        if (shareBottomSheetViewModel.getShare() == null) {
            dismissAllowingStateLoss();
            return;
        }
        setButtonAction();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (expiration != null) outState.putLong(STATE_EXPIRATION, expiration);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void setShareCalendar() {
        bind.shareExpirationTextView.setText(UIUtil.getReadableDate(expiration == null ? null : new Date(expiration)));

        bind.shareExpirationTextView.setFocusable(false);
        bind.shareExpirationTextView.setOnLongClickListener(null);

        bind.shareExpirationTextView.setOnClickListener(view -> {
            CalendarConstraints constraints = new CalendarConstraints.Builder()
                    .setValidator(DateValidatorPointForward.now())
                    .build();

            datePicker = MaterialDatePicker.Builder.datePicker()
                    .setCalendarConstraints(constraints)
                    .setSelection(expiration != null ? expiration : MaterialDatePicker.todayInUtcMilliseconds())
                    .build();

            datePicker.addOnPositiveButtonClickListener(selection -> {
                expiration = selection;
                bind.shareExpirationTextView.setText(UIUtil.getReadableDate(new Date(selection)));
            });

            datePicker.show(requireActivity().getSupportFragmentManager(), null);
        });
    }

    private void setButtonAction() {
        ((AlertDialog) Objects.requireNonNull(getDialog())).getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (validateInput()) {
                updateShare();
                Objects.requireNonNull(getDialog()).dismiss();
            }
        });
    }

    private boolean validateInput() {
        descriptionTextView = Objects.requireNonNull(bind.shareDescriptionTextView.getText()).toString().trim();
        expirationTextView = Objects.requireNonNull(bind.shareExpirationTextView.getText()).toString().trim();

        if (TextUtils.isEmpty(descriptionTextView)) {
            bind.shareDescriptionTextView.setError(getString(R.string.error_required));
            return false;
        }

        if (TextUtils.isEmpty(expirationTextView)) {
            bind.shareExpirationTextView.setError(getString(R.string.error_required));
            return false;
        }

        return true;
    }

    private void updateShare() {
        // The list is read again once the server has the change, not straight after it was sent
        LibraryViewModel library = libraryViewModel;
        shareBottomSheetViewModel.updateShare(descriptionTextView, expiration, library::refreshShares);
    }
}
