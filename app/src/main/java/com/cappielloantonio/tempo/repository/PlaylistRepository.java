package com.cappielloantonio.tempo.repository;

import android.os.SystemClock;
import android.widget.Toast;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.PlaylistDao;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.PlaylistWithSongs;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.util.PlaylistSongIds;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.SharedAnswer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

import retrofit2.Callback;

public class PlaylistRepository {
    // Bumped after every successful create, rename or delete, so playlist lists can refetch once the
    // server has applied the change (refreshing when the editor closes raced the write)
    private static final MutableLiveData<Integer> playlistsChanged = new MutableLiveData<>(0);

    public static LiveData<Integer> getPlaylistsChanged() {
        return playlistsChanged;
    }

    /** Also called after a smart playlist is created, edited or deleted (SmartPlaylistRepository). */
    public static void notifyPlaylistsChanged() {
        // The next read must see the change
        allPlaylists.forget();
        Integer version = playlistsChanged.getValue();
        playlistsChanged.setValue(version == null ? 1 : version + 1);
    }

    /*
     * One getPlaylists answer serves every list that asks within 30 s: on a cold start Home's pinned
     * playlists and Library's sample each sent one, and Home and Library sent another each time they
     * were shown again. A change made in the app is seen at once (notifyPlaylistsChanged); one made
     * elsewhere within 30 s.
     */
    private static final long PLAYLISTS_KEPT_MS = 30_000;
    private static final SharedAnswer<List<Playlist>> allPlaylists = new SharedAnswer<>(PLAYLISTS_KEPT_MS, SystemClock::elapsedRealtime);

    /** The next read asks the server: a refresh the user asked for, or a test. */
    public static void forgetPlaylists() {
        allPlaylists.forget();
    }

    private final PlaylistDao playlistDao = AppDatabase.getInstance().playlistDao();

    /**
     * The server's playlists, or an empty list when the request fails. No initial value, as in
     * AlbumRepository.getAlbums: an empty list handed out before the answer hid Library's playlist
     * section on every visit and flashed "No playlists created" in the playlist chooser.
     */
    public MutableLiveData<List<Playlist>> getPlaylists(boolean random, int size) {
        MutableLiveData<List<Playlist>> listLivePlaylists = new MutableLiveData<>();

        allPlaylists.get(App.getSubsonicClientInstance(false), PlaylistRepository::fetchPlaylists, all -> {
            // A copy: the answer is shared, and a sample is shuffled
            List<Playlist> playlists = all != null ? new ArrayList<>(all) : new ArrayList<>();
            if (random) {
                Collections.shuffle(playlists);
                listLivePlaylists.setValue(playlists.subList(0, Math.min(playlists.size(), size)));
            } else {
                listLivePlaylists.setValue(playlists);
            }
        });

        return listLivePlaylists;
    }

    /**
     * As {@link #getPlaylists}, without smart playlists, which have their own section (smart playlists
     * spec §1); with {@code editableOnly}, also without the ones the server won't let this user change.
     * Waits until the smart playlists are known, so none slips into a list shown before.
     */
    public MutableLiveData<List<Playlist>> getOrdinaryPlaylists(boolean random, int size, boolean editableOnly) {
        MutableLiveData<List<Playlist>> listLivePlaylists = new MutableLiveData<>();
        SmartPlaylistRepository smart = SmartPlaylistRepository.get();

        smart.whenIdsKnown(() -> allPlaylists.get(App.getSubsonicClientInstance(false), PlaylistRepository::fetchPlaylists, all ->
                listLivePlaylists.setValue(ordinary(all != null ? all : new ArrayList<>(), smart::isSmart, editableOnly, random, size))));

        return listLivePlaylists;
    }

    /** The playlists that aren't smart (and, if asked, aren't read-only), then sampled: left out first, so a sample stays full. */
    public static List<Playlist> ordinary(List<Playlist> all, Predicate<Playlist> isSmart, boolean editableOnly, boolean random, int size) {
        List<Playlist> playlists = new ArrayList<>();
        for (Playlist playlist : all) {
            if (isSmart.test(playlist)) continue;
            if (editableOnly && Boolean.TRUE.equals(playlist.getReadonly())) continue;
            playlists.add(playlist);
        }
        if (!random) return playlists;
        Collections.shuffle(playlists);
        return playlists.subList(0, Math.min(playlists.size(), size));
    }

    // The playlists, an empty list for a reply without any, or null when the request fails
    private static void fetchPlaylists(Consumer<List<Playlist>> onAnswer) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylists()
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null) {
                        onAnswer.accept(null);
                        return;
                    }
                    List<Playlist> playlists = response.getPlaylists() != null ? response.getPlaylists().getPlaylists() : null;
                    onAnswer.accept(playlists != null ? playlists : new ArrayList<>());
                }));
    }

    public MutableLiveData<List<Child>> getPlaylistSongs(String id) {
        MutableLiveData<List<Child>> listLivePlaylistSongs = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null || response.getPlaylist() == null) {
                        listLivePlaylistSongs.setValue(null);
                        return;
                    }
                    List<Child> songs = response.getPlaylist().getEntries();
                    // Servers (e.g. Navidrome) omit "entry" for an empty playlist; that is a loaded,
                    // empty playlist, not a failed load, so report it as an empty list
                    listLivePlaylistSongs.setValue(songs != null ? songs : new ArrayList<>());
                }));

        return listLivePlaylistSongs;
    }

    /**
     * The playlist as the editor shows it: the server's songs, the synced ones shown (plan deviation
     * 22). Null when the request fails. Never from a kept copy: the editor saves what it has back
     * to the server.
     */
    public MutableLiveData<ShownPlaylist> getShownPlaylistSongs(String id) {
        MutableLiveData<ShownPlaylist> shown = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null || response.getPlaylist() == null) {
                        shown.setValue(null);
                        return;
                    }
                    // As getPlaylistSongs: no "entry" is an empty playlist
                    List<Child> entries = response.getPlaylist().getEntries();
                    showSynced(entries != null ? entries : new ArrayList<>(), shown::setValue);
                }));

        return shown;
    }

    /**
     * As {@link #getShownPlaylistSongs}, for the playlist page: the songs kept from the last load
     * first, at once if there are any (PlaylistSongsCache), then the server's, which are kept for
     * next time. {@code onCurrent} runs just before the server's songs are set. When the request fails
     * the kept songs stay; with none shown, it answers null. Only for showing a playlist: the editor
     * must never start from a stale copy.
     */
    public MutableLiveData<ShownPlaylist> getShownPlaylistSongsKeptFirst(String id, Runnable onCurrent) {
        MutableLiveData<ShownPlaylist> shown = new MutableLiveData<>();
        boolean[] current = {false};

        PlaylistSongsCache.read(id, kept -> {
            if (current[0] || kept == null) return;
            showSynced(kept, playlist -> {
                if (!current[0]) shown.setValue(playlist);
            });
        });

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null || response.getPlaylist() == null) {
                        if (shown.getValue() == null) shown.setValue(null);
                        return;
                    }

                    // As getPlaylistSongs: no "entry" is an empty playlist
                    List<Child> entries = response.getPlaylist().getEntries();
                    List<Child> loaded = entries != null ? entries : new ArrayList<>();
                    current[0] = true;
                    PlaylistSongsCache.write(id, loaded);
                    showSynced(loaded, playlist -> {
                        onCurrent.run();
                        shown.setValue(playlist);
                    });
                }));

        return shown;
    }

    // The synced songs of the whole list, with their places in it
    private static void showSynced(List<Child> all, Consumer<ShownPlaylist> onShown) {
        LocalFilter.songsThen(all, synced -> onShown.accept(ShownPlaylist.of(all, synced)));
    }

    /**
     * Adds songs to the end of a playlist, a batch per request (every id goes in the URL, so a
     * whole artist in one request is too long), and confirms with the number added. Adding never
     * changes the playlist's visibility.
     *
     * @param isPublic true if the playlist is known to be public, otherwise null. Some servers
     *                 make a playlist private when "public" is omitted, so a known-public playlist
     *                 must send true; sending a hardcoded true would publish private playlists.
     */
    public void addSongsToPlaylist(String playlistId, Boolean isPublic, List<String> songIds) {
        int count = songIds.size();
        addBatches(playlistId, visibility(isPublic), PlaylistSongIds.batches(songIds), 0,
                R.string.playlist_chooser_dialog_toast_add_failure,
                () -> Toast.makeText(App.getContext(), App.getContext().getResources()
                        .getQuantityString(R.plurals.playlist_chooser_dialog_toast_added, count, count), Toast.LENGTH_SHORT).show());
    }

    private void addBatches(String playlistId, Boolean publicParam, List<List<String>> batches, int index, int failureRes, Runnable onDone) {
        if (index >= batches.size()) {
            notifyPlaylistsChanged();
            if (onDone != null) onDone.run();
            return;
        }

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, null, publicParam, new ArrayList<>(batches.get(index)), null)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (isAccepted(response)) {
                        addBatches(playlistId, publicParam, batches, index + 1, failureRes, onDone);
                    } else {
                        batchFailed(index, failureRes);
                    }
                }, () -> batchFailed(index, failureRes)));
    }

    // The batches before this one (the first went with a create or a replace) are on the server:
    // lists must not keep showing the playlist without them. A first batch refused changed nothing.
    private static void batchFailed(int index, int failureRes) {
        showFailure(failureRes);
        if (index > 0) notifyPlaylistsChanged();
    }

    /**
     * Creates a playlist with the given songs, public or private (B10). The first batch goes with
     * the create; the rest, and the visibility, follow on the new playlist's id.
     */
    public void createPlaylist(String name, List<String> songIds, boolean makePublic) {
        List<List<String>> batches = PlaylistSongIds.batches(songIds);
        ArrayList<String> first = batches.isEmpty() ? new ArrayList<>() : new ArrayList<>(batches.get(0));
        List<List<String>> rest = batches.size() > 1 ? batches.subList(1, batches.size()) : Collections.emptyList();

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .createPlaylist(null, name, first)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (!isAccepted(response)) {
                        showFailure(R.string.playlist_editor_dialog_action_save_failure);
                        return;
                    }

                    // Servers before Subsonic 1.14 don't return the new playlist: then only the
                    // first batch and the default visibility apply
                    PlaylistWithSongs created = response.getPlaylist();
                    // serverId, not getId(): see PlaylistWithSongs
                    String createdId = created != null ? created.getServerId() : null;
                    if (createdId == null || (rest.isEmpty() && !makePublic)) {
                        notifyPlaylistsChanged();
                        return;
                    }

                    Boolean publicParam = makePublic ? Boolean.TRUE : null;
                    if (rest.isEmpty()) {
                        App.getSubsonicClientInstance(false)
                                .getPlaylistClient()
                                .updatePlaylist(createdId, null, publicParam, null, null)
                                .enqueue(reportResult(R.string.playlist_editor_dialog_action_save_failure, PlaylistRepository::notifyPlaylistsChanged));
                    } else {
                        addBatches(createdId, publicParam, batches, 1, R.string.playlist_editor_dialog_action_save_failure, null);
                    }
                }, () -> showFailure(R.string.playlist_editor_dialog_action_save_failure)));
    }

    /**
     * Removes the song at {@code index} (its position in the whole playlist) (B8). Keeps the
     * playlist's visibility, where Tempus sent public=true on every removal.
     */
    public void removeSongFromPlaylist(String playlistId, Boolean isPublic, int index, java.util.function.Consumer<Boolean> onDone) {
        ArrayList<Integer> indexes = new ArrayList<>(Collections.singletonList(index));
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, null, visibility(isPublic), null, indexes)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    boolean removed = isAccepted(response);
                    if (removed) notifyPlaylistsChanged();
                    else showFailure(R.string.playlist_chooser_dialog_toast_remove_failure);
                    onDone.accept(removed);
                }, () -> {
                    showFailure(R.string.playlist_chooser_dialog_toast_remove_failure);
                    onDone.accept(false);
                }));
    }

    /**
     * Renames the playlist and replaces its contents in place, keeping its id (and anything the
     * server stores against it). Previously the playlist was deleted and recreated, which gave it a
     * new id and dropped its visibility and comment.
     *
     * @param publicParam the "public" value to send as is: {@link #keepVisibility} of the current
     *                    visibility, or true/false when the user changed it in the editor
     * @param songsId the new contents in order; null leaves the contents untouched
     */
    public void renameAndReplaceSongs(String playlistId, String name, Boolean publicParam, ArrayList<String> songsId, Runnable onRenamed) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, name, publicParam, null, null)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (isAccepted(response)) {
                        if (onRenamed != null) onRenamed.run();
                        notifyPlaylistsChanged();
                        // The visibility is set by now; the song changes leave it alone
                        replacePlaylistSongs(playlistId, Boolean.TRUE.equals(publicParam) ? Boolean.TRUE : null, songsId);
                    } else {
                        showFailure(R.string.playlist_editor_dialog_action_save_failure);
                    }
                }, () -> showFailure(R.string.playlist_editor_dialog_action_save_failure)));
    }

    /** @param songsId the new contents, or null if they were never loaded (then only the rename applies) */
    private void replacePlaylistSongs(String playlistId, Boolean isPublic, ArrayList<String> songsId) {
        if (songsId == null) return;

        if (!songsId.isEmpty()) {
            // createPlaylist with an existing playlistId replaces the contents in the given order;
            // songs past the first batch are then added in order
            List<List<String>> batches = PlaylistSongIds.batches(songsId);
            App.getSubsonicClientInstance(false)
                    .getPlaylistClient()
                    .createPlaylist(playlistId, null, new ArrayList<>(batches.get(0)))
                    .enqueue(reportResult(R.string.playlist_editor_dialog_action_save_failure, () ->
                            addBatches(playlistId, visibility(isPublic), batches, 1, R.string.playlist_editor_dialog_action_save_failure, null)));
            return;
        }

        // Servers disagree on what createPlaylist without songs means, so empty the playlist by
        // removing every current index instead
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(playlistId)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (!isAccepted(response) || response.getPlaylist() == null) {
                        showFailure(R.string.playlist_editor_dialog_action_save_failure);
                        return;
                    }

                    List<Child> current = response.getPlaylist().getEntries();
                    if (current == null || current.isEmpty()) return;

                    ArrayList<Integer> indexes = new ArrayList<>();
                    for (int i = 0; i < current.size(); i++) indexes.add(i);

                    App.getSubsonicClientInstance(false)
                            .getPlaylistClient()
                            .updatePlaylist(playlistId, null, visibility(isPublic), null, indexes)
                            .enqueue(reportFailure(R.string.playlist_editor_dialog_action_save_failure));
                }, () -> showFailure(R.string.playlist_editor_dialog_action_save_failure)));
    }

    public void updatePlaylist(String playlistId, String name, Boolean isPublic, ArrayList<String> songIdToAdd, ArrayList<Integer> songIndexToRemove) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, name, visibility(isPublic), songIdToAdd, songIndexToRemove)
                .enqueue(reportFailure(R.string.playlist_editor_dialog_action_save_failure));
    }

    public void deletePlaylist(String playlistId) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .deletePlaylist(playlistId)
                .enqueue(reportResult(R.string.playlist_editor_dialog_action_delete_failure, () -> {
                    PlaylistSongsCache.forget(playlistId);
                    // A deleted playlist no longer stays pinned to Home in the local database
                    DatabaseWorker.write(() -> playlistDao.delete(new Playlist(playlistId)));
                    notifyPlaylistsChanged();
                }));
    }

    /** Only ever send true; omit the parameter otherwise so the server keeps the current visibility. */
    private static Boolean visibility(Boolean isPublic) {
        return Boolean.TRUE.equals(isPublic) ? Boolean.TRUE : null;
    }

    /** The "public" value that leaves a playlist's visibility as it is (for {@link #renameAndReplaceSongs}). */
    public static Boolean keepVisibility(Boolean isPublic) {
        return visibility(isPublic);
    }

    /** Subsonic reports a refusal as HTTP 200 with status "failed", so the HTTP status alone is not enough. */
    private static boolean isAccepted(SubsonicResponse response) {
        return response != null && ResponseStatus.OK.equals(response.getStatus());
    }

    private static Callback<ApiResponse> reportFailure(int messageRes) {
        return reportResult(messageRes, null);
    }

    private static Callback<ApiResponse> reportResult(int messageRes, Runnable onSuccess) {
        return SubsonicCallbacks.onReply(response -> {
            if (!isAccepted(response)) {
                showFailure(messageRes);
            } else if (onSuccess != null) {
                onSuccess.run();
            }
        }, () -> showFailure(messageRes));
    }

    private static void showFailure(int messageRes) {
        Toast.makeText(App.getContext(), messageRes, Toast.LENGTH_SHORT).show();
    }

    public LiveData<List<Playlist>> getPinnedPlaylists() {
        return playlistDao.getAll();
    }

    public void insert(Playlist playlist) {
        DatabaseWorker.write(() -> playlistDao.insert(playlist));
    }

    public void delete(Playlist playlist) {
        DatabaseWorker.write(() -> playlistDao.delete(playlist));
    }
}
