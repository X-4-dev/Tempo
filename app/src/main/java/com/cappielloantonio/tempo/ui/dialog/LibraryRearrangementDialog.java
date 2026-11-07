package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogHomeRearrangementBinding;
import com.cappielloantonio.tempo.helper.recyclerview.SectorDrag;
import com.cappielloantonio.tempo.ui.adapter.HomeSectorHorizontalAdapter;
import com.cappielloantonio.tempo.viewmodel.LibraryRearrangementViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Objects;

/**
 * Home's rearrangement, for the Library tab. The tab redraws itself when the dialog closes (the
 * {@link #RESULT} it sets), so no restart is asked for.
 */
public class LibraryRearrangementDialog extends DialogFragment {
    public static final String RESULT = "library_rearranged";

    private DialogHomeRearrangementBinding bind;
    private LibraryRearrangementViewModel libraryRearrangementViewModel;
    private HomeSectorHorizontalAdapter sectorAdapter;
    private boolean viewSetUp;

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        bind = DialogHomeRearrangementBinding.inflate(getLayoutInflater());
        bind.homeRearrangementSubtitle.setVisibility(View.GONE);

        libraryRearrangementViewModel = new ViewModelProvider(requireActivity()).get(LibraryRearrangementViewModel.class);

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(bind.getRoot())
                .setTitle(R.string.library_rearrangement_dialog_title)
                .setPositiveButton(R.string.home_rearrangement_dialog_positive_button, (dialog, id) -> { })
                .setNeutralButton(R.string.home_rearrangement_dialog_neutral_button, (dialog, id) -> { })
                .setNegativeButton(R.string.home_rearrangement_dialog_negative_button, (dialog, id) -> dialog.cancel())
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();

        setButtonAction();
        // Once per view: onStart runs again on every return to the app, which attached another
        // drag handler to the same list (v1 review COMP-4)
        if (!viewSetUp) {
            viewSetUp = true;
            initSectorView();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Kept across a turn of the phone; gone once the dialog is closed
        if (!requireActivity().isChangingConfigurations()) libraryRearrangementViewModel.closeDialog();
        bind = null;
        viewSetUp = false;
    }

    private void setButtonAction() {
        androidx.appcompat.app.AlertDialog alertDialog = (androidx.appcompat.app.AlertDialog) Objects.requireNonNull(getDialog());

        alertDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            libraryRearrangementViewModel.saveLibrarySectorList(sectorAdapter.getItems());
            done();
        });

        alertDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            libraryRearrangementViewModel.resetLibrarySectorList();
            done();
        });
    }

    private void done() {
        getParentFragmentManager().setFragmentResult(RESULT, Bundle.EMPTY);
        dismiss();
    }

    private void initSectorView() {
        bind.homeSectorItemRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.homeSectorItemRecyclerView.setHasFixedSize(true);

        sectorAdapter = new HomeSectorHorizontalAdapter();
        bind.homeSectorItemRecyclerView.setAdapter(sectorAdapter);
        sectorAdapter.setItems(libraryRearrangementViewModel.getLibrarySectorList());

        SectorDrag.attach(bind.homeSectorItemRecyclerView, sectorAdapter,
                () -> libraryRearrangementViewModel.orderSectorLiveListAfterSwap(sectorAdapter.getItems()));
    }
}
