package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogHomeRearrangementBinding;
import com.cappielloantonio.tempo.helper.recyclerview.SectorDrag;
import com.cappielloantonio.tempo.ui.adapter.HomeSectorHorizontalAdapter;
import com.cappielloantonio.tempo.viewmodel.HomeRearrangementViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Objects;

public class HomeRearrangementDialog extends DialogFragment {
    private DialogHomeRearrangementBinding bind;
    private HomeRearrangementViewModel homeRearrangementViewModel;
    private HomeSectorHorizontalAdapter homeSectorHorizontalAdapter;

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        bind = DialogHomeRearrangementBinding.inflate(getLayoutInflater());

        homeRearrangementViewModel = new ViewModelProvider(requireActivity()).get(HomeRearrangementViewModel.class);

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(bind.getRoot())
                .setTitle(R.string.home_rearrangement_dialog_title)
                .setPositiveButton(R.string.home_rearrangement_dialog_positive_button, (dialog, id) -> { })
                .setNeutralButton(R.string.home_rearrangement_dialog_neutral_button, (dialog, id) -> { })
                .setNegativeButton(R.string.home_rearrangement_dialog_negative_button, (dialog, id) -> dialog.cancel())
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();

        setButtonAction();
        initSectorView();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        homeRearrangementViewModel.closeDialog();
        bind = null;
    }

    private void setButtonAction() {
        androidx.appcompat.app.AlertDialog alertDialog = (androidx.appcompat.app.AlertDialog) Objects.requireNonNull(getDialog());

        alertDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            homeRearrangementViewModel.saveHomeSectorList(homeSectorHorizontalAdapter.getItems());
            dismiss();
        });

        alertDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            homeRearrangementViewModel.resetHomeSectorList();
            dismiss();
        });
    }

    private void initSectorView() {
        bind.homeSectorItemRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.homeSectorItemRecyclerView.setHasFixedSize(true);

        homeSectorHorizontalAdapter = new HomeSectorHorizontalAdapter();
        bind.homeSectorItemRecyclerView.setAdapter(homeSectorHorizontalAdapter);
        homeSectorHorizontalAdapter.setItems(homeRearrangementViewModel.getHomeSectorList());

        SectorDrag.attach(bind.homeSectorItemRecyclerView, homeSectorHorizontalAdapter,
                () -> homeRearrangementViewModel.orderSectorLiveListAfterSwap(homeSectorHorizontalAdapter.getItems()));
    }
}
