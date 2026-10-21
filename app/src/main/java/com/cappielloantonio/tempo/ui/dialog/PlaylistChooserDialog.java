package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogPlaylistChooserBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.adapter.PlaylistDialogHorizontalAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.PlaylistChooserViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * Picks a playlist to add songs to, or creates one with them. Takes the songs as a list
 * ({@link Constants#TRACKS_OBJECT}), so a whole album or artist can be added at once (B9).
 */
public class PlaylistChooserDialog extends DialogFragment implements ClickCallback {
    private DialogPlaylistChooserBinding bind;
    private PlaylistChooserViewModel playlistChooserViewModel;

    private PlaylistDialogHorizontalAdapter playlistDialogHorizontalAdapter;

    /** Opens the chooser for these songs. */
    public static void open(FragmentManager fragmentManager, List<Child> songs) {
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(songs));

        PlaylistChooserDialog dialog = new PlaylistChooserDialog();
        dialog.setArguments(bundle);
        dialog.show(fragmentManager, null);
    }

    /** Opens the chooser to replace a playlist's songs with these (a queue saved as a playlist). */
    public static void openReplace(FragmentManager fragmentManager, List<Child> songs) {
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(songs));
        bundle.putBoolean(Constants.PLAYLIST_REPLACE_MODE, true);

        PlaylistChooserDialog dialog = new PlaylistChooserDialog();
        dialog.setArguments(bundle);
        dialog.show(fragmentManager, null);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        bind = DialogPlaylistChooserBinding.inflate(getLayoutInflater());

        playlistChooserViewModel = new ViewModelProvider(requireActivity()).get(PlaylistChooserViewModel.class);

        bind.playlistChooserDialogCreateButton.setOnClickListener(v -> launchPlaylistEditor());
        bind.playlistChooserDialogCancelButton.setOnClickListener(v -> dismiss());

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(bind.getRoot())
                .setTitle(R.string.playlist_chooser_dialog_title)
                .create();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    @Override
    public void onStart() {
        super.onStart();

        initPlaylistView();
        setSongInfo();
    }

    private void setSongInfo() {
        playlistChooserViewModel.setSongsToAdd(requireArguments().getParcelableArrayList(Constants.TRACKS_OBJECT));
    }

    private void launchPlaylistEditor() {
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, playlistChooserViewModel.getSongsToAdd());

        PlaylistEditorDialog dialog = new PlaylistEditorDialog(null);
        dialog.setArguments(bundle);
        dialog.show(requireActivity().getSupportFragmentManager(), null);

        dismiss();
    }

    private void initPlaylistView() {
        bind.playlistDialogRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.playlistDialogRecyclerView.setHasFixedSize(true);

        playlistDialogHorizontalAdapter = new PlaylistDialogHorizontalAdapter(this);
        bind.playlistDialogRecyclerView.setAdapter(playlistDialogHorizontalAdapter);

        playlistChooserViewModel.getPlaylistList(this).observe(this, playlists -> {
            if (playlists != null) {
                if (!playlists.isEmpty()) {
                    if (bind != null) bind.noPlaylistsCreatedTextView.setVisibility(View.GONE);
                    if (bind != null) bind.playlistDialogRecyclerView.setVisibility(View.VISIBLE);
                    playlistDialogHorizontalAdapter.setItems(playlists);
                } else {
                    if (bind != null) bind.noPlaylistsCreatedTextView.setVisibility(View.VISIBLE);
                    if (bind != null) bind.playlistDialogRecyclerView.setVisibility(View.GONE);
                }
            }
        });
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
        if (playlist == null || playlistChooserViewModel.getSongsToAdd().isEmpty()) {
            Toast.makeText(requireContext(), R.string.playlist_chooser_dialog_toast_add_failure, Toast.LENGTH_SHORT).show();
        } else if (requireArguments().getBoolean(Constants.PLAYLIST_REPLACE_MODE)) {
            // Asked on the activity: this dialog is gone by the time the answer comes
            FragmentActivity activity = requireActivity();
            PlaylistChooserViewModel viewModel = playlistChooserViewModel;
            int count = viewModel.getSongsToAdd().size();
            new MaterialAlertDialogBuilder(activity)
                    .setMessage(activity.getResources().getQuantityString(R.plurals.save_queue_replace_confirm, count, playlist.getName(), count))
                    .setPositiveButton(R.string.save_queue_replace, (d, which) -> viewModel.replaceSongsOfPlaylist(playlist))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else {
            playlistChooserViewModel.addSongsToPlaylist(playlist);
        }
        dismiss();
    }
}
