package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import android.os.SystemClock;
import android.widget.Toast;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.PlaylistDao;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.model.PinnedPlaylist;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.PlaylistWithSongs;
import com.cappielloantonio.tempo.util.PlaylistSongIds;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.AnswerCache;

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

    @NonNull
    public static LiveData<Integer> getPlaylistsChanged() {
        return playlistsChanged;
    }

    /** Also called after a smart playlist is created, edited or deleted (SmartPlaylistRepository). */
    public static void notifyPlaylistsChanged() {
        // The next read must see the change
        allPlaylists.invalidate();
        Integer version = playlistsChanged.getValue();
        playlistsChanged.setValue(version == null ? 1 : version + 1);
    }

    /*
     * One getPlaylists answer serves every list that asks within 30 s: on a cold start Home's pinned
     * playlists and Library's sample each sent one, and Home and Library sent another each time they
     * were shown again. A change made in the app is seen at once (notifyPlaylistsChanged); one made
     * elsewhere within 30 s. Another account's are never handed out.
     */
    private static final long PLAYLISTS_KEPT_MS = 30_000;
    private static final AnswerCache<List<Playlist>> allPlaylists = new AnswerCache<List<Playlist>>(
            PLAYLISTS_KEPT_MS, SystemClock::elapsedRealtime, Runnable::run, PlaylistRepository::fetchPlaylists).clearedOnAccountSwitch();

    /** The next read asks the server: a refresh the user asked for, or a test. */
    public static void forgetPlaylists() {
        allPlaylists.invalidate();
    }

    /** Forgets the shared playlists and those waiting: for a test, as a new server (see {@link AnswerCache#reset}). */
    @VisibleForTesting
    public static void resetPlaylists() {
        allPlaylists.reset();
    }

    private final PlaylistDao playlistDao = AppDatabase.getInstance().playlistDao();

    /**
     * The server's playlists, or null when the request fails: an empty list read as "no playlists",
     * which emptied Home's pinned playlists offline and left search's Playlists empty for the visit
     * (v1 review VM-3). No initial value, as in AlbumRepository.getAlbums: an empty list handed out
     * before the answer hid Library's playlist section on every visit and flashed "No playlists
     * created" in the playlist chooser.
     */
    @NonNull
    public MutableLiveData<List<Playlist>> getPlaylists(boolean random, int size) {
        MutableLiveData<List<Playlist>> listLivePlaylists = new MutableLiveData<>();

        allPlaylists.get(all -> {
            if (all == null) {
                listLivePlaylists.setValue(null);
                return;
            }
            // A copy: the answer is shared, and a sample is shuffled
            List<Playlist> playlists = new ArrayList<>(all);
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
     * spec §1); with {@code editableOnly}, also without the ones whose songs this user may not change
     * ({@link SmartPlaylistRepository#songsEditable}: an admin may change another user's).
     * Waits until the smart playlists are known, so none slips into a list shown before. Null when the
     * request fails, as there: an empty list hid Library's playlists offline and had the chooser say
     * "No playlists created".
     */
    @NonNull
    public MutableLiveData<List<Playlist>> getOrdinaryPlaylists(boolean random, int size, boolean editableOnly) {
        MutableLiveData<List<Playlist>> listLivePlaylists = new MutableLiveData<>();
        SmartPlaylistRepository smart = SmartPlaylistRepository.get();

        smart.whenIdsKnown(() -> allPlaylists.get(all ->
                listLivePlaylists.setValue(all != null ? ordinary(all, smart::isSmart, editableOnly ? smart::songsEditable : null, random, size) : null)));

        return listLivePlaylists;
    }

    /** The playlists that aren't smart (and, given {@code songsEditable}, those it keeps), then sampled: left out first, so a sample stays full. */
    @NonNull
    public static List<Playlist> ordinary(List<Playlist> all, @NonNull Predicate<Playlist> isSmart, @Nullable Predicate<Playlist> songsEditable, boolean random, int size) {
        List<Playlist> playlists = new ArrayList<>();
        for (Playlist playlist : all) {
            if (isSmart.test(playlist)) continue;
            if (songsEditable != null && !songsEditable.test(playlist)) continue;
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
                    if (playlists != null) claimPins(playlists);
                    onAnswer.accept(playlists != null ? playlists : new ArrayList<>());
                }));
    }

    @NonNull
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
    @NonNull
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
                    showSynced(entries != null ? entries : new ArrayList<>(), response.getPlaylist().getDuration(), shown::setValue);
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
    @NonNull
    public MutableLiveData<ShownPlaylist> getShownPlaylistSongsKeptFirst(String id, @NonNull Runnable onCurrent) {
        return getShownPlaylistSongsKeptFirst(id, onCurrent, () -> { });
    }

    /**
     * As above, with {@code onFailed} run when the server's songs don't come (before the null, if
     * nothing is shown): the kept songs, if any, are all there will be.
     */
    @NonNull
    public MutableLiveData<ShownPlaylist> getShownPlaylistSongsKeptFirst(String id, @NonNull Runnable onCurrent, @NonNull Runnable onFailed) {
        MutableLiveData<ShownPlaylist> shown = new MutableLiveData<>();
        boolean[] current = {false};

        PlaylistSongsCache.read(id, kept -> {
            if (current[0] || kept == null) return;
            showSynced(kept, null, playlist -> {
                if (!current[0]) shown.setValue(playlist);
            });
        });

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null || response.getPlaylist() == null) {
                        onFailed.run();
                        if (shown.getValue() == null) shown.setValue(null);
                        return;
                    }

                    // As getPlaylistSongs: no "entry" is an empty playlist
                    List<Child> entries = response.getPlaylist().getEntries();
                    List<Child> loaded = entries != null ? entries : new ArrayList<>();
                    current[0] = true;
                    PlaylistSongsCache.write(id, loaded);
                    showSynced(loaded, response.getPlaylist().getDuration(), playlist -> {
                        onCurrent.run();
                        shown.setValue(playlist);
                    });
                }));

        return shown;
    }

    // The synced songs of the whole list, with their places in it
    private static void showSynced(List<Child> all, @Nullable Long serverSeconds, Consumer<ShownPlaylist> onShown) {
        LocalFilter.songsThen(all, synced -> onShown.accept(ShownPlaylist.of(all, synced, serverSeconds)));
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
    public void addSongsToPlaylist(String playlistId, Boolean isPublic, @NonNull List<String> songIds) {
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
                .enqueue(SubsonicCallbacks.onAccepted(
                        response -> addBatches(playlistId, publicParam, batches, index + 1, failureRes, onDone),
                        () -> batchFailed(index, failureRes)));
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
                .enqueue(SubsonicCallbacks.onAccepted(response -> {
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
    public void removeSongFromPlaylist(String playlistId, Boolean isPublic, int index, @NonNull java.util.function.Consumer<Boolean> onDone) {
        ArrayList<Integer> indexes = new ArrayList<>(Collections.singletonList(index));
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, null, visibility(isPublic), null, indexes)
                .enqueue(SubsonicCallbacks.onAccepted(response -> {
                    notifyPlaylistsChanged();
                    onDone.accept(true);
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
    public void renameAndReplaceSongs(String playlistId, String name, Boolean publicParam, ArrayList<String> songsId, @Nullable Runnable onRenamed) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, name, publicParam, null, null)
                .enqueue(SubsonicCallbacks.onAccepted(response -> {
                    if (onRenamed != null) onRenamed.run();
                    notifyPlaylistsChanged();
                    // The visibility is set by now; the song changes leave it alone
                    replacePlaylistSongs(playlistId, Boolean.TRUE.equals(publicParam) ? Boolean.TRUE : null, songsId);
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

        // Emptied by removing every index the server has, in a form: in the address they went over a
        // proxy's 8 KB limit past about 350 songs (v1 review NET-5). createPlaylist with the id and
        // no songs is answered ok but leaves the songs (seen on Navidrome, 2026-11-08)
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(playlistId)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null || response.getPlaylist() == null) {
                        showFailure(R.string.playlist_editor_dialog_action_save_failure);
                        return;
                    }
                    List<Child> entries = response.getPlaylist().getEntries();
                    int count = entries != null ? entries.size() : 0;
                    if (count == 0) {
                        notifyPlaylistsChanged();
                        return;
                    }
                    List<Integer> indexes = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) indexes.add(i);
                    App.getSubsonicClientInstance(false)
                            .getPlaylistClient()
                            .removeAllSongs(playlistId, indexes)
                            .enqueue(reportResult(R.string.playlist_editor_dialog_action_save_failure, PlaylistRepository::notifyPlaylistsChanged));
                }));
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
                    String serverId = orEmpty(Preferences.getServerId());
                    String user = orEmpty(Preferences.getUser());
                    DatabaseWorker.write(() -> playlistDao.delete(playlistId, serverId, user));
                    notifyPlaylistsChanged();
                }));
    }

    /** Only ever send true; omit the parameter otherwise so the server keeps the current visibility. */
    private static Boolean visibility(Boolean isPublic) {
        return Boolean.TRUE.equals(isPublic) ? Boolean.TRUE : null;
    }

    /** The "public" value that leaves a playlist's visibility as it is (for {@link #renameAndReplaceSongs}). */
    @Nullable
    public static Boolean keepVisibility(Boolean isPublic) {
        return visibility(isPublic);
    }

    private static Callback<ApiResponse> reportFailure(int messageRes) {
        return reportResult(messageRes, null);
    }

    private static Callback<ApiResponse> reportResult(int messageRes, Runnable onSuccess) {
        return SubsonicCallbacks.onAccepted(response -> {
            if (onSuccess != null) onSuccess.run();
        }, () -> showFailure(messageRes));
    }

    private static void showFailure(int messageRes) {
        Toast.makeText(App.getContext(), messageRes, Toast.LENGTH_SHORT).show();
    }

    // The pins made before they were kept per login (app database 20) have none: those among this
    // login's playlists on the server are its own from now on. The others wait for their account.
    private static void claimPins(List<Playlist> serverPlaylists) {
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId == null || user == null) return;
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Playlist playlist : serverPlaylists) if (playlist.getId() != null) ids.add(playlist.getId());
        if (ids.isEmpty()) return;
        PlaylistDao dao = AppDatabase.getInstance().playlistDao();
        DatabaseWorker.write(() -> dao.claim(ids, serverId, user));
    }

    private static String orEmpty(String value) {
        return value != null ? value : "";
    }

    /**
     * The playlists this login pinned to Home (code review 2026-11-11, Q5: they were every login's,
     * and Home offline showed another account's). None without a login.
     */
    @NonNull
    public LiveData<List<Playlist>> getPinnedPlaylists() {
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId == null || user == null) return new MutableLiveData<>(new ArrayList<>());
        return Transformations.map(playlistDao.getAll(serverId, user), pins -> {
            List<Playlist> playlists = new ArrayList<>(pins.size());
            for (PinnedPlaylist pin : pins) playlists.add(pin.toPlaylist());
            return playlists;
        });
    }

    /** Pins the playlist to Home for this login. */
    public void insert(Playlist playlist) {
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId == null || user == null) return;
        PinnedPlaylist pin = PinnedPlaylist.of(playlist, serverId, user);
        DatabaseWorker.write(() -> playlistDao.insert(pin));
    }

    /** Unpins it for this login. */
    public void delete(Playlist playlist) {
        String id = playlist.getId();
        String serverId = orEmpty(Preferences.getServerId());
        String user = orEmpty(Preferences.getUser());
        DatabaseWorker.write(() -> playlistDao.delete(id, serverId, user));
    }
}
