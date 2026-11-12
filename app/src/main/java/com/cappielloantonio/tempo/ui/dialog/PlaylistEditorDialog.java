package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogPlaylistEditorBinding;
import com.cappielloantonio.tempo.ui.adapter.PlaylistDialogSongHorizontalAdapter;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.PlaylistSongIds;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.PlaylistEditorViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Objects;

public class PlaylistEditorDialog extends DialogFragment {
    private DialogPlaylistEditorBinding bind;
    private PlaylistEditorViewModel playlistEditorViewModel;

    private String playlistName;
    private boolean viewSetUp;
    // Restored after a rotation (a new fragment, so viewSetUp is false again): the views put back
    // what was typed, and filling them from the arguments would overwrite it (v1 review COMP-2)
    private boolean restored;
    private PlaylistDialogSongHorizontalAdapter playlistDialogSongHorizontalAdapter;

    // The fragment manager re-creates a dialog left open across a rotation or a theme change
    // with no arguments, so it has no other constructor (code health ARCH-4)
    public PlaylistEditorDialog() {
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        bind = DialogPlaylistEditorBinding.inflate(getLayoutInflater());
        restored = savedInstanceState != null;

        playlistEditorViewModel = new ViewModelProvider(requireActivity()).get(PlaylistEditorViewModel.class);

        return new MaterialAlertDialogBuilder(getActivity())
                .setView(bind.getRoot())
                .setTitle(requireArguments().getParcelable(Constants.PLAYLIST_OBJECT) != null ? R.string.playlist_editor_dialog_title : R.string.playlist_chooser_dialog_new)
                .setPositiveButton(R.string.playlist_editor_dialog_positive_button, (dialog, id) -> { })
                .setNegativeButton(R.string.playlist_editor_dialog_negative_button, (dialog, id) -> dialog.cancel())
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();

        // Once per view: onStart runs again on every return to the app, which typed the saved name
        // back over the user's and attached another swipe handler (code health UI-C2)
        if (!viewSetUp) {
            viewSetUp = true;
            setParameterInfo();
            initSongsView();
        }
        setButtonAction();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
        viewSetUp = false;
    }

    private void setParameterInfo() {
        ArrayList<Child> songs = PlaylistSongIds.songs(requireArguments());
        if (songs != null) {
            // Creating, with these songs: private unless switched on; no playlist yet to share or delete
            playlistEditorViewModel.setSongsToAdd(songs);
            playlistEditorViewModel.setPlaylistToEdit(null);
            bind.playlistShareButton.setVisibility(View.GONE);
            // Named from a description (plan 5, board 8): says so, with the song count
            boolean described = requireArguments().getBoolean(Constants.PLAYLIST_FROM_DESCRIPTION);
            bind.playlistFromDescriptionNote.setVisibility(described ? View.VISIBLE : View.GONE);
            if (described) {
                bind.playlistFromDescriptionNote.setText(getResources().getQuantityString(R.plurals.playlist_from_description_note, songs.size(), songs.size()));
            }
            if (!restored) {
                bind.playlistPublicSwitch.setChecked(false);
                // A queue saved as a playlist suggests its name; what the user typed is kept
                String suggestion = requireArguments().getString(Constants.PLAYLIST_NAME_SUGGESTION);
                if (suggestion != null && bind.playlistNameTextView.getText().length() == 0) {
                    bind.playlistNameTextView.setText(suggestion);
                }
            }
        } else if (requireArguments().getParcelable(Constants.PLAYLIST_OBJECT) != null) {
            playlistEditorViewModel.setSongsToAdd(null);
            Playlist playlist = requireArguments().getParcelable(Constants.PLAYLIST_OBJECT);
            // A rotation keeps the songs removed and moved (the view model outlives the dialog)
            if (restored) playlistEditorViewModel.keepEditing(playlist);
            else playlistEditorViewModel.setPlaylistToEdit(playlist);

            if (!restored && playlistEditorViewModel.getPlaylistToEdit() != null) {
                bind.playlistNameTextView.setText(playlistEditorViewModel.getPlaylistToEdit().getName());
                bind.playlistPublicSwitch.setChecked(Boolean.TRUE.equals(playlistEditorViewModel.getPlaylistToEdit().isUniversal()));
            }
        }
    }

    private void setButtonAction() {
        androidx.appcompat.app.AlertDialog alertDialog = (androidx.appcompat.app.AlertDialog) Objects.requireNonNull(getDialog());

        alertDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (validateInput()) {
                boolean isPublic = bind.playlistPublicSwitch.isChecked();
                if (playlistEditorViewModel.getSongsToAdd() != null) {
                    playlistEditorViewModel.createPlaylist(playlistName, isPublic);
                } else if (playlistEditorViewModel.getPlaylistToEdit() != null) {
                    playlistEditorViewModel.updatePlaylist(playlistName, isPublic);
                }

                dialogDismiss();
            }
        });

        bind.playlistShareButton.setOnClickListener(view -> {
            // The share is made on the server whatever happens to the screen: its link still goes on
            // the clipboard after a rotation (the application's context, taken at the tap), once
            Context app = requireContext().getApplicationContext();
            LiveDataUtils.observeAnswer(playlistEditorViewModel.sharePlaylist(), sharedPlaylist -> {
                // As the song and album sheets: a failed share answers null
                if (sharedPlaylist == null) {
                    Toast.makeText(app, R.string.share_create_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                MediaActions.copyLink(app, sharedPlaylist.getUrl());
            });
        });

        // Only an existing playlist can be shared (sharing a new one crashed: it has no id yet)
        bind.playlistShareButton.setVisibility(Preferences.isSharingEnabled() && playlistEditorViewModel.getPlaylistToEdit() != null ? View.VISIBLE : View.GONE);
    }

    private void initSongsView() {
        bind.playlistSongRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.playlistSongRecyclerView.setHasFixedSize(true);

        playlistDialogSongHorizontalAdapter = new PlaylistDialogSongHorizontalAdapter();
        bind.playlistSongRecyclerView.setAdapter(playlistDialogSongHorizontalAdapter);

        playlistEditorViewModel.getPlaylistSongLiveList().observe(this, songs -> {
            if (songs != null) playlistDialogSongHorizontalAdapter.setItems(songs);
        });

        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, ItemTouchHelper.LEFT) {
            int originalPosition = -1;
            int fromPosition = -1;
            int toPosition = -1;

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                if (originalPosition == -1)
                    originalPosition = viewHolder.getBindingAdapterPosition();

                fromPosition = viewHolder.getBindingAdapterPosition();
                toPosition = target.getBindingAdapterPosition();
                // A row being laid out again has no position, and moving it threw
                if (fromPosition == RecyclerView.NO_POSITION || toPosition == RecyclerView.NO_POSITION) return false;

                playlistDialogSongHorizontalAdapter.moveItem(fromPosition, toPosition);

                return false;
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);

                /*
                 * Qui vado a riscivere tutta la table Queue, quando teoricamente potrei solo swappare l'ordine degli elementi interessati
                 * Nel caso la coda contenesse parecchi brani, potrebbero verificarsi rallentamenti pesanti
                 */
                // A copy: the view model's list is changed in place by a removal
                playlistEditorViewModel.orderPlaylistSongLiveListAfterSwap(new ArrayList<>(playlistDialogSongHorizontalAdapter.getItems()));

                originalPosition = -1;
                fromPosition = -1;
                toPosition = -1;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int position = viewHolder.getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return;
                // The view model publishes its shorter list, and the row goes with it
                playlistEditorViewModel.removeFromPlaylistSongLiveList(position);
            }
        }
        ).attachToRecyclerView(bind.playlistSongRecyclerView);
    }

    private boolean validateInput() {
        playlistName = Objects.requireNonNull(bind.playlistNameTextView.getText()).toString().trim();

        if (TextUtils.isEmpty(playlistName)) {
            bind.playlistNameTextView.setError(getString(R.string.error_required));
            return false;
        }

        return true;
    }

    private void dialogDismiss() {
        Objects.requireNonNull(getDialog()).dismiss();
    }
}
