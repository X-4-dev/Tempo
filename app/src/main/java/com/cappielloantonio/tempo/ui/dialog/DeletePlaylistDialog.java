package com.cappielloantonio.tempo.ui.dialog;

import com.cappielloantonio.tempo.AppContainer;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.Constants;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * "Delete … ? The songs stay in your library." for a playlist row's Delete (owner's rule: a
 * destructive action asks first). A dialog fragment, so the question is still there after a rotation:
 * as a plain dialog it went away, and the answer with it. Deleting is PlaylistRepository's: it says
 * so if the server refuses, and the lists showing playlists refetch once it has deleted it.
 */
public class DeletePlaylistDialog extends DialogFragment {
    private static final String TAG = "DeletePlaylistDialog";

    /** Asks on {@code fragmentManager} (the activity's: the sheet that asks closes at once). */
    public static void show(@NonNull FragmentManager fragmentManager, @NonNull Playlist playlist) {
        Bundle args = new Bundle();
        args.putParcelable(Constants.PLAYLIST_OBJECT, playlist);
        DeletePlaylistDialog dialog = new DeletePlaylistDialog();
        dialog.setArguments(args);
        dialog.show(fragmentManager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Playlist playlist = requireArguments().getParcelable(Constants.PLAYLIST_OBJECT);
        String name = playlist != null && playlist.getName() != null ? playlist.getName() : "";
        return new MaterialAlertDialogBuilder(requireContext())
                .setMessage(getString(R.string.playlist_delete_confirm, name))
                .setPositiveButton(R.string.playlist_menu_delete, (dialog, which) -> delete(playlist))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        // Red, as Delete on the sheet that asked
        Button delete = ((AlertDialog) requireDialog()).getButton(DialogInterface.BUTTON_POSITIVE);
        if (delete != null) delete.setTextColor(MaterialColors.getColor(delete, androidx.appcompat.R.attr.colorError));
    }

    private static void delete(@Nullable Playlist playlist) {
        if (playlist == null || playlist.getId() == null) return;
        AppContainer.get().playlists().deletePlaylist(playlist.getId());
    }
}
