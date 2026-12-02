package com.cappielloantonio.tempo.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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
import com.cappielloantonio.tempo.util.PlaylistSongIds;
import com.cappielloantonio.tempo.viewmodel.PlaylistChooserViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

/**
 * Picks a playlist to add songs to, or creates one with them. Takes the songs as a list
 * ({@link Constants#TRACKS_OBJECT}), so a whole album or artist can be added at once (B9).
 */
public class PlaylistChooserDialog extends BottomSheetDialogFragment implements ClickCallback {
    private DialogPlaylistChooserBinding bind;
    private PlaylistChooserViewModel playlistChooserViewModel;

    private PlaylistDialogHorizontalAdapter playlistDialogHorizontalAdapter;
    private boolean viewSetUp;

    // "Title · Artist" of a single song, kept apart: the arguments hold only song ids
    private static final String SONG_LABEL = "playlist_chooser_song_label";

    private static void putLabel(Bundle bundle, List<Child> songs) {
        if (songs.size() != 1 || songs.get(0).getTitle() == null) return;
        bundle.putString(SONG_LABEL, label(songs.get(0)));
    }

    private static String label(Child song) {
        return song.getArtist() != null ? song.getTitle() + " · " + song.getArtist() : song.getTitle();
    }

    // Set on the fragment manager once a playlist (or New playlist) is picked, not when cancelled
    private static final String CHOSEN_RESULT = "playlist_chooser_chosen_result";

    // New playlist's suggested name, from a description
    private static final String DESCRIPTION = "playlist_chooser_description";

    /** Opens the chooser for these songs. */
    public static void open(FragmentManager fragmentManager, List<Child> songs) {
        open(fragmentManager, songs, null);
    }

    /**
     * Opens the chooser for these songs; once a playlist is picked, sets the result
     * {@code chosenResult} on {@code fragmentManager} (Downloads ends its selection then).
     */
    public static void open(FragmentManager fragmentManager, List<Child> songs, @Nullable String chosenResult) {
        open(fragmentManager, songs, chosenResult, null);
    }

    /**
     * As {@link #open(FragmentManager, List, String)}; a {@code description} (Describe's words, Ask's
     * name, plan 5) is New playlist's suggested name, and the editor says where it came from.
     */
    public static void open(FragmentManager fragmentManager, List<Child> songs, @Nullable String chosenResult, @Nullable String description) {
        Bundle bundle = new Bundle();
        PlaylistSongIds.put(bundle, songs);
        putLabel(bundle, songs);
        if (chosenResult != null) bundle.putString(CHOSEN_RESULT, chosenResult);
        if (description != null && !description.trim().isEmpty()) bundle.putString(DESCRIPTION, description.trim());

        PlaylistChooserDialog dialog = new PlaylistChooserDialog();
        dialog.setArguments(bundle);
        dialog.show(fragmentManager, null);
    }

    /** Opens the chooser to replace a playlist's songs with these (a queue saved as a playlist). */
    public static void openReplace(FragmentManager fragmentManager, List<Child> songs) {
        Bundle bundle = new Bundle();
        PlaylistSongIds.put(bundle, songs);
        putLabel(bundle, songs);
        bundle.putBoolean(Constants.PLAYLIST_REPLACE_MODE, true);

        PlaylistChooserDialog dialog = new PlaylistChooserDialog();
        dialog.setArguments(bundle);
        dialog.show(fragmentManager, null);
    }

    // A bottom sheet since 2026-10-28 (UI polish): what is added, a New playlist row, then the
    // playlists with their covers; swiping it down cancels
    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        bind = DialogPlaylistChooserBinding.inflate(inflater, container, false);

        playlistChooserViewModel = new ViewModelProvider(requireActivity()).get(PlaylistChooserViewModel.class);

        bind.playlistChooserDialogCreateButton.setOnClickListener(v -> launchPlaylistEditor());
        showWhatIsAdded(PlaylistSongIds.songs(requireArguments()));

        return bind.getRoot();
    }

    /** "Clockwork · Inanimate Existence" for one song, "12 songs" for more. */
    private void showWhatIsAdded(@Nullable List<Child> songs) {
        String text = requireArguments().getString(SONG_LABEL);
        if (text == null && songs != null && songs.size() == 1 && songs.get(0).getTitle() != null) {
            text = label(songs.get(0));
        } else if (songs != null && songs.size() > 1) {
            text = getResources().getQuantityString(R.plurals.list_count_songs, songs.size(), songs.size());
        }
        bind.playlistChooserSubtitle.setText(text);
        bind.playlistChooserSubtitle.setVisibility(text != null ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
        viewSetUp = false;
    }

    @Override
    public void onStart() {
        super.onStart();

        // Once per view: onStart runs again on every return to the app, which built a new list and
        // added another observer (code health UI-C2)
        if (viewSetUp) return;
        viewSetUp = true;
        initPlaylistView();
        setSongInfo();
    }

    private void setSongInfo() {
        playlistChooserViewModel.setSongsToAdd(PlaylistSongIds.songs(requireArguments()));
    }

    private void launchPlaylistEditor() {
        Bundle bundle = new Bundle();
        PlaylistSongIds.put(bundle, playlistChooserViewModel.getSongsToAdd());
        String description = requireArguments().getString(DESCRIPTION);
        if (description != null) {
            bundle.putString(Constants.PLAYLIST_NAME_SUGGESTION, description);
            bundle.putBoolean(Constants.PLAYLIST_FROM_DESCRIPTION, true);
        }

        PlaylistEditorDialog dialog = new PlaylistEditorDialog();
        dialog.setArguments(bundle);
        dialog.show(requireActivity().getSupportFragmentManager(), null);

        sendChosen();
        dismiss();
    }

    private void sendChosen() {
        String chosenResult = requireArguments().getString(CHOSEN_RESULT);
        if (chosenResult != null) getParentFragmentManager().setFragmentResult(chosenResult, Bundle.EMPTY);
    }

    private void initPlaylistView() {
        bind.playlistDialogRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.playlistDialogRecyclerView.setHasFixedSize(true);

        playlistDialogHorizontalAdapter = new PlaylistDialogHorizontalAdapter(this);
        bind.playlistDialogRecyclerView.setAdapter(playlistDialogHorizontalAdapter);

        boolean replacing = requireArguments().getBoolean(Constants.PLAYLIST_REPLACE_MODE);
        playlistChooserViewModel.getPlaylistList().observe(this, answer -> {
            List<Playlist> playlists = answer != null && replacing ? PlaylistChooserViewModel.forReplacing(answer) : answer;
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
            sendChosen();
        }
        dismiss();
    }
}
