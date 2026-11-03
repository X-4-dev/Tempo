package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog;

import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.dialog.ActionSheet;
import com.cappielloantonio.tempo.ui.dialog.ShareUpdateDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.cappielloantonio.tempo.viewmodel.ShareBottomSheetViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

/**
 * A share link's sheet: its header (cover, description, expiry), then the rows of
 * {@code R.menu.sheet_share} (code health UI-B3). Delete link asks first (owner's rule: a destructive
 * action asks; it deleted at once before).
 */
public class ShareBottomSheetDialog extends BottomSheetDialogFragment {
    private LibraryViewModel libraryViewModel;
    private ShareBottomSheetViewModel shareBottomSheetViewModel;
    private Share share;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_share_dialog, container, false);

        Bundle args = getArguments();
        if (args == null || (share = args.getParcelable(Constants.SHARE_OBJECT)) == null || UIUtil.hasLostArguments(args)) {
            dismissAllowingStateLoss();
            return view;
        }

        libraryViewModel = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        shareBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(ShareBottomSheetViewModel.class);
        shareBottomSheetViewModel.setShare(share);

        initHeader(view);
        Context context = requireContext();
        Menu menu = ActionSheet.menu(context, R.menu.sheet_share);
        ActionSheet.addRows(context, view.findViewById(R.id.option_linear_layout), menu, null, this::onAction);
        return view;
    }

    private void initHeader(View view) {
        String coverArtId = null;
        List<Child> entries = share.getEntries();
        if (entries != null && !entries.isEmpty()) coverArtId = entries.get(0).getCoverArtId();

        ImageView shareCover = view.findViewById(R.id.share_cover_image_view);
        CustomGlideRequest.Builder
                .from(requireContext(), coverArtId, CustomGlideRequest.ResourceType.Unknown)
                .build()
                .into(shareCover);

        TextView shareTitle = view.findViewById(R.id.share_title_text_view);
        shareTitle.setText(share.getDescription());
        shareTitle.setSelected(true);

        TextView shareSubtitle = view.findViewById(R.id.share_subtitle_text_view);
        shareSubtitle.setText(requireContext().getString(R.string.share_subtitle_item, UIUtil.getReadableDate(share.getExpires())));
        shareSubtitle.setSelected(true);
    }

    private boolean onAction(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.sheet_copy_link) {
            if (share.getUrl() != null) MediaActions.copyLink(requireContext(), share.getUrl());
        } else if (id == R.id.sheet_edit_share) {
            new ShareUpdateDialog().show(requireActivity().getSupportFragmentManager(), null);
        } else if (id == R.id.sheet_delete_share) {
            confirmDelete();
        }
        dismiss();
        return true;
    }

    // Asked on the activity, as this sheet closes; the shares list refreshes once it is deleted
    private void confirmDelete() {
        ShareBottomSheetViewModel viewModel = shareBottomSheetViewModel;
        LibraryViewModel library = libraryViewModel;
        Fragment parent = getParentFragment();
        AlertDialog confirm = new MaterialAlertDialogBuilder(requireActivity())
                .setMessage(R.string.share_delete_confirm)
                .setPositiveButton(R.string.share_bottom_sheet_delete, (dialog, which) -> {
                    viewModel.deleteShare();
                    library.refreshShares(parent);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        // Red, as Delete on the sheet that asked
        Button delete = confirm.getButton(DialogInterface.BUTTON_POSITIVE);
        delete.setTextColor(MaterialColors.getColor(delete, androidx.appcompat.R.attr.colorError));
    }
}
