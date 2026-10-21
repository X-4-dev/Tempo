package com.cappielloantonio.tempo.ui.dialog;

import android.os.Bundle;
import android.view.Menu;
import android.view.View;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.smartplaylist.Access;
import com.cappielloantonio.tempo.smartplaylist.PlaylistChanges;
import com.cappielloantonio.tempo.smartplaylist.RulesReader;
import com.cappielloantonio.tempo.smartplaylist.SmartAccess;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow;
import com.cappielloantonio.tempo.smartplaylist.WriteResult;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What a smart playlist row offers, on Library and on the full list (smart playlists spec §2): open
 * it, open its rules, and the ⋮ menu, which shows what the user's access allows.
 */
@OptIn(markerClass = UnstableApi.class)
public final class SmartPlaylistActions {
    private SmartPlaylistActions() {
    }

    /**
     * A playlist held down anywhere: a smart one opens its rules (spec §2), any other runs
     * {@code ordinary} (today's editor). Waits for the smart ids: Home's pinned playlists come from the
     * database without the read-only flag, so before they are known nothing would tell.
     */
    public static void onLongPress(Fragment host, Bundle bundle, Runnable ordinary) {
        Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
        SmartPlaylistRepository smart = SmartPlaylistRepository.get();
        smart.whenIdsKnown(() -> {
            if (!host.isAdded()) return;
            if (playlist != null && smart.isSmart(playlist)) openRules(host, playlist.getId());
            else ordinary.run();
        });
    }

    /** Its songs, on the playlist page. */
    public static void open(Fragment host, SmartPlaylistRow row) {
        Playlist playlist = new Playlist(row.getId());
        playlist.setName(row.getName());
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.PLAYLIST_OBJECT, playlist);
        NavigationUtil.navigate(host, R.id.playlistPageFragment, bundle);
    }

    /** Its rules in the builder: editable or view-only, as the builder decides. */
    public static void openRules(Fragment host, String id) {
        Bundle bundle = new Bundle();
        bundle.putString(Constants.SMART_PLAYLIST_ID, id);
        NavigationUtil.navigate(host, R.id.smartPlaylistBuilderFragment, bundle);
    }

    public static Access access(SmartPlaylistRow row) {
        return SmartAccess.of(row, Preferences.getUser(), RulesReader.read(row.getRules()));
    }

    public static void showMenu(Fragment host, View anchor, SmartPlaylistRow row) {
        PopupMenu popup = new PopupMenu(host.requireContext(), anchor);
        popup.inflate(R.menu.smart_playlist_row_menu);
        Menu menu = popup.getMenu();
        Access access = access(row);
        boolean own = access == Access.EDITABLE || access == Access.OWN_RULES_LOCKED;
        menu.findItem(R.id.smart_edit_rules).setVisible(access == Access.EDITABLE);
        menu.findItem(R.id.smart_view_rules).setVisible(access != Access.EDITABLE);
        menu.findItem(R.id.smart_rename).setVisible(own);
        menu.findItem(R.id.smart_delete).setVisible(own);
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.smart_play) play(host, row, false);
            else if (id == R.id.smart_shuffle) play(host, row, true);
            else if (id == R.id.smart_edit_rules || id == R.id.smart_view_rules) openRules(host, row.getId());
            else if (id == R.id.smart_rename) rename(host, row);
            else if (id == R.id.smart_delete) delete(host, row);
            return true;
        });
        popup.show();
    }

    private static void play(Fragment host, SmartPlaylistRow row, boolean shuffle) {
        MainActivity activity = (MainActivity) host.requireActivity();
        new PlaylistRepository().getPlaylistSongs(row.getId()).observe(host.getViewLifecycleOwner(), songs -> {
            if (songs == null || songs.isEmpty()) return;
            List<Child> queue = new ArrayList<>(songs);
            if (shuffle) Collections.shuffle(queue);
            MediaManager.startQueue(activity.getMediaBrowserListenableFuture(), queue, 0, new QueueSource(QueueSource.Type.PLAYLIST, row.getId(), row.getName()));
            activity.setBottomSheetInPeek(true);
        });
    }

    private static void rename(Fragment host, SmartPlaylistRow row) {
        View content = host.getLayoutInflater().inflate(R.layout.dialog_smart_value, null);
        EditText input = content.findViewById(R.id.chip_input);
        input.setText(row.getName());
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.smart_rename_title)
                .setView(content)
                .setPositiveButton(R.string.smart_menu_rename, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty() || name.equals(row.getName())) return;
                    SmartPlaylistRepository.get().update(row.getId(), new PlaylistChanges(name), result -> reportFailure(host, result));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void delete(Fragment host, SmartPlaylistRow row) {
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(host.getString(R.string.smart_delete_title, row.getName()))
                .setPositiveButton(R.string.smart_menu_delete, (dialog, which) ->
                        SmartPlaylistRepository.get().delete(row.getId(), result -> reportFailure(host, result)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void reportFailure(Fragment host, WriteResult result) {
        if (!(result instanceof WriteResult.Failed) || !host.isAdded()) return;
        String reason = ((WriteResult.Failed) result).getReason();
        Toast.makeText(host.requireContext().getApplicationContext(), host.getString(R.string.smart_save_failed, reason), Toast.LENGTH_LONG).show();
    }
}
