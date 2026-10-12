package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Directory;
import com.cappielloantonio.tempo.subsonic.models.Indexes;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.util.FolderOrder;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class DirectoryRepository {
    private static final String TAG = "DirectoryRepository";

    public MutableLiveData<List<MusicFolder>> getMusicFolders() {
        MutableLiveData<List<MusicFolder>> liveMusicFolders = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getMusicFolders()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getMusicFolders() != null) {
                            liveMusicFolders.setValue(response.body().getSubsonicResponse().getMusicFolders().getMusicFolders());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });

        return liveMusicFolders;
    }

    public MutableLiveData<Indexes> getIndexes(String musicFolderId, Long ifModifiedSince) {
        MutableLiveData<Indexes> liveIndexes = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getIndexes(musicFolderId, ifModifiedSince)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getIndexes() != null) {
                            liveIndexes.setValue(response.body().getSubsonicResponse().getIndexes());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });

        return liveIndexes;
    }

    public MutableLiveData<Directory> getMusicDirectory(String id) {
        MutableLiveData<Directory> liveMusicDirectory = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getMusicDirectory(id)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getDirectory() != null) {
                            liveMusicDirectory.setValue(response.body().getSubsonicResponse().getDirectory());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        t.printStackTrace();
                    }
                });

        return liveMusicDirectory;
    }

    public interface FolderSongsCallback {
        void onSongs(List<Child> songs);
    }

    /** At most this many folders are read for one "play folder"; deeper or wider trees are cut off. */
    static final int MAX_FOLDERS = 1000;

    /**
     * Every song under the folder, its subfolders included, in the order the folder screens show
     * them (FolderOrder): each subfolder's songs, then the folder's own files (B12, Tempus be33401b).
     * Videos are left out; a folder that fails to load counts as empty. Answers once, on the main
     * thread.
     */
    public void getFolderSongs(String directoryId, FolderSongsCallback callback) {
        new FolderWalk(callback).start(directoryId);
    }

    // One position in the result: a song, or a subfolder whose songs fill it once loaded
    private static final class Slot {
        final Child song;
        List<Slot> children;

        Slot(Child song) {
            this.song = song;
        }

        void flatten(List<Child> out) {
            if (song != null) out.add(song);
            if (children != null) for (Slot child : children) child.flatten(out);
        }
    }

    private static final class FolderWalk {
        private final FolderSongsCallback callback;
        private final Slot root = new Slot(null);
        private int pending;
        private int visited;

        FolderWalk(FolderSongsCallback callback) {
            this.callback = callback;
        }

        void start(String directoryId) {
            visit(directoryId, root);
        }

        private void visit(String directoryId, Slot slot) {
            pending++;
            visited++;
            App.getSubsonicClientInstance(false)
                    .getBrowsingClient()
                    .getMusicDirectory(directoryId)
                    .enqueue(new Callback<ApiResponse>() {
                        @Override
                        public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                            Directory directory = response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse() != null
                                    ? response.body().getSubsonicResponse().getDirectory() : null;
                            fill(slot, directory != null ? directory.getChildren() : null);
                        }

                        @Override
                        public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                            fill(slot, null);
                        }
                    });
        }

        private void fill(Slot slot, List<Child> children) {
            List<Slot> slots = new ArrayList<>();
            List<Child> sorted = FolderOrder.sorted(children);
            for (Child child : sorted) {
                if (child.isDir()) {
                    if (visited >= MAX_FOLDERS) continue;
                    Slot sub = new Slot(null);
                    slots.add(sub);
                    visit(child.getId(), sub);
                } else if (FolderOrder.isPlayableSong(child)) {
                    slots.add(new Slot(child));
                }
            }
            slot.children = slots;

            if (--pending == 0) {
                List<Child> songs = new ArrayList<>();
                root.flatten(songs);
                callback.onSongs(songs);
            }
        }
    }
}
