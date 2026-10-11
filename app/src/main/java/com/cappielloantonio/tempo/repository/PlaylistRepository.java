package com.cappielloantonio.tempo.repository;

import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.dao.PlaylistDao;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class PlaylistRepository {
    // Bumped after every successful create, rename or delete, so playlist lists can refetch once the
    // server has applied the change (refreshing when the editor closes raced the write)
    private static final MutableLiveData<Integer> playlistsChanged = new MutableLiveData<>(0);

    public static LiveData<Integer> getPlaylistsChanged() {
        return playlistsChanged;
    }

    private static void notifyPlaylistsChanged() {
        Integer version = playlistsChanged.getValue();
        playlistsChanged.setValue(version == null ? 1 : version + 1);
    }

    private final PlaylistDao playlistDao = AppDatabase.getInstance().playlistDao();
    public MutableLiveData<List<Playlist>> getPlaylists(boolean random, int size) {
        MutableLiveData<List<Playlist>> listLivePlaylists = new MutableLiveData<>(new ArrayList<>());

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylists()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getPlaylists() != null && response.body().getSubsonicResponse().getPlaylists().getPlaylists() != null) {
                            List<Playlist> playlists = response.body().getSubsonicResponse().getPlaylists().getPlaylists();

                            if (random) {
                                Collections.shuffle(playlists);
                                listLivePlaylists.setValue(playlists.subList(0, Math.min(playlists.size(), size)));
                            } else {
                                listLivePlaylists.setValue(playlists);
                            }
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                    }
                });

        return listLivePlaylists;
    }

    public MutableLiveData<List<Child>> getPlaylistSongs(String id) {
        MutableLiveData<List<Child>> listLivePlaylistSongs = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(id)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getPlaylist() != null) {
                            List<Child> songs = response.body().getSubsonicResponse().getPlaylist().getEntries();
                            // Servers (e.g. Navidrome) omit "entry" for an empty playlist; that is a loaded,
                            // empty playlist, not a failed load, so report it as an empty list
                            listLivePlaylistSongs.setValue(songs != null ? songs : new ArrayList<>());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                    }
                });

        return listLivePlaylistSongs;
    }

    /**
     * @param isPublic true if the playlist is known to be public, otherwise null. Some servers
     *                 make a playlist private when "public" is omitted, so a known-public playlist
     *                 must send true; sending a hardcoded true would publish private playlists.
     */
    public void addSongToPlaylist(String playlistId, Boolean isPublic, ArrayList<String> songsId) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, null, visibility(isPublic), songsId, null)
                .enqueue(reportFailure(R.string.playlist_chooser_dialog_toast_add_failure));
    }

    public void createPlaylist(String playlistId, String name, ArrayList<String> songsId) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .createPlaylist(playlistId, name, songsId)
                .enqueue(reportResult(R.string.playlist_editor_dialog_action_save_failure, PlaylistRepository::notifyPlaylistsChanged));
    }

    /**
     * Renames the playlist and replaces its contents in place, keeping its id (and anything the
     * server stores against it). Previously the playlist was deleted and recreated, which gave it a
     * new id and dropped its visibility and comment.
     *
     * @param songsId the new contents in order; null leaves the contents untouched
     */
    public void renameAndReplaceSongs(String playlistId, String name, Boolean isPublic, ArrayList<String> songsId, Runnable onRenamed) {
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .updatePlaylist(playlistId, name, visibility(isPublic), null, null)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (isAccepted(response)) {
                            if (onRenamed != null) onRenamed.run();
                            notifyPlaylistsChanged();
                            replacePlaylistSongs(playlistId, isPublic, songsId);
                        } else {
                            showFailure(R.string.playlist_editor_dialog_action_save_failure);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        showFailure(R.string.playlist_editor_dialog_action_save_failure);
                    }
                });
    }

    /** @param songsId the new contents, or null if they were never loaded (then only the rename applies) */
    private void replacePlaylistSongs(String playlistId, Boolean isPublic, ArrayList<String> songsId) {
        if (songsId == null) return;

        if (!songsId.isEmpty()) {
            // createPlaylist with an existing playlistId replaces the contents in the given order
            createPlaylist(playlistId, null, songsId);
            return;
        }

        // Servers disagree on what createPlaylist without songs means, so empty the playlist by
        // removing every current index instead
        App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(playlistId)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (!isAccepted(response) || response.body().getSubsonicResponse().getPlaylist() == null) {
                            showFailure(R.string.playlist_editor_dialog_action_save_failure);
                            return;
                        }

                        List<Child> current = response.body().getSubsonicResponse().getPlaylist().getEntries();
                        if (current == null || current.isEmpty()) return;

                        ArrayList<Integer> indexes = new ArrayList<>();
                        for (int i = 0; i < current.size(); i++) indexes.add(i);

                        App.getSubsonicClientInstance(false)
                                .getPlaylistClient()
                                .updatePlaylist(playlistId, null, visibility(isPublic), null, indexes)
                                .enqueue(reportFailure(R.string.playlist_editor_dialog_action_save_failure));
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        showFailure(R.string.playlist_editor_dialog_action_save_failure);
                    }
                });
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
                .enqueue(reportResult(R.string.playlist_editor_dialog_action_delete_failure, PlaylistRepository::notifyPlaylistsChanged));
    }

    /** Only ever send true; omit the parameter otherwise so the server keeps the current visibility. */
    private static Boolean visibility(Boolean isPublic) {
        return Boolean.TRUE.equals(isPublic) ? Boolean.TRUE : null;
    }

    /** Subsonic reports a refusal as HTTP 200 with status "failed", so the HTTP status alone is not enough. */
    private static boolean isAccepted(Response<ApiResponse> response) {
        return response.isSuccessful()
                && response.body() != null
                && response.body().getSubsonicResponse() != null
                && ResponseStatus.OK.equals(response.body().getSubsonicResponse().getStatus());
    }

    private static Callback<ApiResponse> reportFailure(int messageRes) {
        return reportResult(messageRes, null);
    }

    private static Callback<ApiResponse> reportResult(int messageRes, Runnable onSuccess) {
        return new Callback<ApiResponse>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                if (!isAccepted(response)) {
                    showFailure(messageRes);
                } else if (onSuccess != null) {
                    onSuccess.run();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                showFailure(messageRes);
            }
        };
    }

    private static void showFailure(int messageRes) {
        Toast.makeText(App.getContext(), messageRes, Toast.LENGTH_SHORT).show();
    }

    public LiveData<List<Playlist>> getPinnedPlaylists() {
        return playlistDao.getAll();
    }

    public void insert(Playlist playlist) {
        InsertThreadSafe insert = new InsertThreadSafe(playlistDao, playlist);
        Thread thread = new Thread(insert);
        thread.start();
    }

    public void delete(Playlist playlist) {
        DeleteThreadSafe delete = new DeleteThreadSafe(playlistDao, playlist);
        Thread thread = new Thread(delete);
        thread.start();
    }

    private static class InsertThreadSafe implements Runnable {
        private final PlaylistDao playlistDao;
        private final Playlist playlist;

        public InsertThreadSafe(PlaylistDao playlistDao, Playlist playlist) {
            this.playlistDao = playlistDao;
            this.playlist = playlist;
        }

        @Override
        public void run() {
            playlistDao.insert(playlist);
        }
    }

    private static class DeleteThreadSafe implements Runnable {
        private final PlaylistDao playlistDao;
        private final Playlist playlist;

        public DeleteThreadSafe(PlaylistDao playlistDao, Playlist playlist) {
            this.playlistDao = playlistDao;
            this.playlist = playlist;
        }

        @Override
        public void run() {
            playlistDao.delete(playlist);
        }
    }
}
