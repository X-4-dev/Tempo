package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogRatingBinding;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.RatingViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class RatingDialog extends DialogFragment {
    private static final String TAG = "ServerSignupDialog";

    private DialogRatingBinding bind;
    private RatingViewModel ratingViewModel;
    private boolean viewSetUp;

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        bind = DialogRatingBinding.inflate(getLayoutInflater());
        ratingViewModel = new ViewModelProvider(requireActivity()).get(RatingViewModel.class);

        return new MaterialAlertDialogBuilder(getActivity())
                .setView(bind.getRoot())
                .setTitle(R.string.rating_dialog_title)
                .setNegativeButton(R.string.rating_dialog_negative_button, (dialog, id) -> dialog.cancel())
                .setPositiveButton(R.string.rating_dialog_positive_button, (dialog, id) -> ratingViewModel.rate((int) bind.ratingBar.getRating()))
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();

        // Once per view: onStart runs again on every return to the app, which asked the server for
        // the song again and added another observer (code health UI-C2)
        if (viewSetUp) return;
        viewSetUp = true;
        setElementInfo();
        setRating();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
        viewSetUp = false;
    }

    private void setElementInfo() {
        if (requireArguments().getParcelable(Constants.TRACK_OBJECT) != null) {
            ratingViewModel.setSong(requireArguments().getParcelable(Constants.TRACK_OBJECT));
        } else if (requireArguments().getParcelable(Constants.ALBUM_OBJECT) != null) {
            ratingViewModel.setAlbum(requireArguments().getParcelable(Constants.ALBUM_OBJECT));
        } else if (requireArguments().getParcelable(Constants.ARTIST_OBJECT) != null) {
            ratingViewModel.setArtist(requireArguments().getParcelable(Constants.ARTIST_OBJECT));
        }
    }

    private void setRating() {
        if (ratingViewModel.getSong() != null) {
            ratingViewModel.getLiveSong().observe(this, song -> {
                // An answer can come after the view is gone, and a refused request answers null
                if (bind == null || song == null) return;
                bind.ratingBar.setRating(song.getUserRating() != null ? song.getUserRating() : 0);
            });
        } else if (ratingViewModel.getAlbum() != null) {
            ratingViewModel.getLiveAlbum().observe(this, album -> { if (bind != null) bind.ratingBar.setRating(/*album.getRating()*/ 0); });
        } else if (ratingViewModel.getArtist() != null) {
            ratingViewModel.getLiveArtist().observe(this, artist -> { if (bind != null) bind.ratingBar.setRating(/*artist.getRating()*/ 0); });
        }
    }
}
