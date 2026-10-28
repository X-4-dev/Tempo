package com.cappielloantonio.tempo.ui.dialog;

import android.content.Context;
import android.os.Bundle;
import android.view.Menu;

import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.PlaylistCallback;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * An ordinary playlist's ⋮ (and long-press), wherever its row is: an ActionSheet with what the
 * playlist page offers, play, shuffle, queue, download and pin, then edit and delete. It used to open
 * the editor straight away, with Delete behind a long-press in it (UI polish, 2026-10-28).
 */
@OptIn(markerClass = UnstableApi.class)
public final class PlaylistActions {
    private PlaylistActions() {
    }

    /** {@code onChanged} runs once the playlist was edited or deleted, for the caller to refresh its list. */
    public static void showMenu(Fragment host, Playlist playlist, Runnable onChanged) {
        PlaylistRepository repository = new PlaylistRepository();
        // Pin or unpin: whichever applies, so the pinned list is read first (from the database, at once)
        once(repository.getPinnedPlaylists(), host.getViewLifecycleOwner(), pinned -> {
            if (!host.isAdded()) return;
            boolean isPinned = pinned != null && pinned.stream().anyMatch(p -> p.getId().equals(playlist.getId()));
            show(host, repository, playlist, isPinned, onChanged);
        });
    }

    private static void show(Fragment host, PlaylistRepository repository, Playlist playlist, boolean isPinned, Runnable onChanged) {
        Context context = host.requireContext();
        Menu menu = ActionSheet.menu(context, R.menu.playlist_row_menu);
        menu.findItem(R.id.playlist_pin).setVisible(!isPinned);
        menu.findItem(R.id.playlist_unpin).setVisible(isPinned);

        String subtitle = context.getString(R.string.playlist_counted_tracks, playlist.getSongCount(),
                MusicUtil.getReadableDurationString(playlist.getDuration(), false));
        ActionSheet.show(context, playlist.getName(), subtitle,
                art -> CustomGlideRequest.Builder.from(context, playlist.getCoverArtId(), CustomGlideRequest.ResourceType.Playlist).build().into(art),
                menu, item -> {
                    int id = item.getItemId();
                    if (id == R.id.playlist_play) withSongs(host, repository, playlist, songs -> play(host, playlist, songs, false));
                    else if (id == R.id.playlist_shuffle) withSongs(host, repository, playlist, songs -> play(host, playlist, songs, true));
                    else if (id == R.id.playlist_add_to_queue) withSongs(host, repository, playlist, songs -> {
                        MediaManager.enqueue(((MainActivity) host.requireActivity()).getMediaBrowserListenableFuture(), songs, false);
                        ((MainActivity) host.requireActivity()).setBottomSheetInPeek(true);
                    });
                    else if (id == R.id.playlist_download) withSongs(host, repository, playlist, songs -> download(host, playlist, songs));
                    else if (id == R.id.playlist_pin) repository.insert(playlist);
                    else if (id == R.id.playlist_unpin) repository.delete(playlist);
                    else if (id == R.id.playlist_edit) edit(host, playlist, onChanged);
                    else if (id == R.id.playlist_delete) confirmDelete(host, repository, playlist, onChanged);
                    return true;
                });
    }

    /** The playlist's songs from the server, once; nothing happens for an empty or unreachable playlist. */
    private static void withSongs(Fragment host, PlaylistRepository repository, Playlist playlist, Consumer<List<Child>> use) {
        once(repository.getPlaylistSongs(playlist.getId()), host.getViewLifecycleOwner(), songs -> {
            if (host.isAdded() && songs != null && !songs.isEmpty()) use.accept(songs);
        });
    }

    private static void play(Fragment host, Playlist playlist, List<Child> songs, boolean shuffle) {
        List<Child> queue = new ArrayList<>(songs);
        if (shuffle) Collections.shuffle(queue);
        MainActivity activity = (MainActivity) host.requireActivity();
        MediaManager.startQueue(activity.getMediaBrowserListenableFuture(), queue, 0,
                new QueueSource(QueueSource.Type.PLAYLIST, playlist.getId(), playlist.getName() != null ? playlist.getName() : ""));
        activity.setBottomSheetInPeek(true);
    }

    /** As the playlist page's Download: each song remembers the playlist it came with. */
    private static void download(Fragment host, Playlist playlist, List<Child> songs) {
        List<Download> downloads = songs.stream().map(song -> {
            Download download = new Download(song);
            download.setPlaylistId(playlist.getId());
            download.setPlaylistName(playlist.getName());
            return download;
        }).collect(Collectors.toList());
        DownloadUtil.getDownloadTracker(host.requireContext()).download(MappingUtil.mapDownloads(songs), downloads);
    }

    private static void edit(Fragment host, Playlist playlist, Runnable onChanged) {
        PlaylistEditorDialog dialog = new PlaylistEditorDialog(new PlaylistCallback() {
            @Override
            public void onDismiss() {
                onChanged.run();
            }
        });
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.PLAYLIST_OBJECT, playlist);
        dialog.setArguments(bundle);
        dialog.show(host.requireActivity().getSupportFragmentManager(), null);
    }

    /** A destructive action asks first (owner's rule, handoff/ui-review). */
    private static void confirmDelete(Fragment host, PlaylistRepository repository, Playlist playlist, Runnable onChanged) {
        androidx.appcompat.app.AlertDialog confirm = new MaterialAlertDialogBuilder(host.requireContext())
                .setMessage(host.getString(R.string.playlist_delete_confirm, playlist.getName()))
                .setPositiveButton(R.string.playlist_menu_delete, (dialog, which) -> {
                    repository.deletePlaylist(playlist.getId());
                    onChanged.run();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        // Red, as Delete on the sheet that asked
        android.widget.Button delete = confirm.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        delete.setTextColor(com.google.android.material.color.MaterialColors.getColor(delete, androidx.appcompat.R.attr.colorError));
    }

    private static <T> void once(LiveData<T> live, LifecycleOwner owner, Observer<T> then) {
        live.observe(owner, new Observer<T>() {
            @Override
            public void onChanged(T value) {
                live.removeObserver(this);
                then.onChanged(value);
            }
        });
    }
}
