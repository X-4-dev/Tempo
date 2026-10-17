package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.db.ArtistRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.LibraryRow;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.LocalFolders;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Directory;
import com.cappielloantonio.tempo.subsonic.models.Indexes;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.util.FolderOrder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The folder view, from the local copy only (plan deviation 26). Navidrome's Subsonic folder view
 * is artist, then album, then song: the index is the album artists by Navidrome's letters, an
 * artist's folder lists its albums, an album's folder its songs. Nothing is asked of the server.
 */
public class DirectoryRepository {
    private static final String TAG = "DirectoryRepository";

    /** The music libraries with synced albums (plan deviation 25); none before the albums are synced. */
    public MutableLiveData<List<MusicFolder>> getMusicFolders() {
        MutableLiveData<List<MusicFolder>> liveMusicFolders = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);

        library.read(() -> {
            List<MusicFolder> folders = new ArrayList<>();
            if (!ready) return folders;
            for (LibraryRow row : db.browseDao().syncedLibraries()) folders.add(new MusicFolder(String.valueOf(row.getId()), row.getName()));
            return folders;
        }, liveMusicFolders::setValue, () -> {
        });

        return liveMusicFolders;
    }

    /**
     * The index of {@code musicFolderId} (a library id), or of the active library when it names
     * none ("0" or null); {@code ifModifiedSince} is unused. Nothing when the read fails.
     */
    public MutableLiveData<Indexes> getIndexes(String musicFolderId, Long ifModifiedSince) {
        MutableLiveData<Indexes> liveIndexes = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ARTISTS) && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? folderLibrary(library, musicFolderId) : null;

        library.read(() -> LocalFolders.index(ready ? db.browseDao().albumArtistsOf(lib) : new ArrayList<>()), liveIndexes::setValue, () -> {
        });

        return liveIndexes;
    }

    // A music folder's own library; otherwise the active one
    private static Integer folderLibrary(LocalLibrary library, String musicFolderId) {
        if (musicFolderId != null) {
            try {
                int id = Integer.parseInt(musicFolderId);
                // The only synced library is all of them: its index reads no album
                if (id > 0) return library.narrow(id);
            } catch (NumberFormatException ignored) {
                // Not a library id: the active library
            }
        }
        return library.libraryFilter();
    }

    /**
     * An artist's folder (its albums in the active library) or an album's (its songs); nothing for
     * an id that is neither, as a failed request answered.
     */
    public MutableLiveData<Directory> getMusicDirectory(String id) {
        MutableLiveData<Directory> liveMusicDirectory = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS) && library.isReady(Stage.SONGS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> ready ? folder(db, id, lib) : null, directory -> {
            if (directory != null) liveMusicDirectory.setValue(directory);
        }, () -> {
        });

        return liveMusicDirectory;
    }

    private static Directory folder(LibraryDatabase db, String id, Integer lib) {
        if (id == null) return null;
        ArtistRow artist = db.browseDao().artist(id);
        if (artist != null) return LocalFolders.artistFolder(artist, db.browseDao().folderAlbumsOfArtist(id, lib));
        AlbumRow album = db.browseDao().album(id);
        if (album != null) return LocalFolders.albumFolder(album, db.browseDao().songsOfAlbum(id));
        return null;
    }

    public interface FolderSongsCallback {
        void onSongs(List<Child> songs);
    }

    /**
     * Every song under the folder, in the order the folder screens show them (FolderOrder): an
     * artist's albums by title, each album's songs by disc and track; an album's songs (B12, Tempus
     * be33401b). Nothing for a folder that isn't synced or a failed read. Answers once, on the main
     * thread.
     */
    public void getFolderSongs(String directoryId, FolderSongsCallback callback) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS) && library.isReady(Stage.SONGS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            List<Child> songs = new ArrayList<>();
            Directory directory = ready ? folder(db, directoryId, lib) : null;
            if (directory == null || directory.getChildren() == null) return songs;

            List<String> albumIds = new ArrayList<>();
            for (Child child : FolderOrder.sorted(directory.getChildren())) {
                if (child.isDir()) albumIds.add(child.getId());
                else if (FolderOrder.isPlayableSong(child)) songs.add(child);
            }
            if (albumIds.isEmpty()) return songs;

            Map<String, List<SongRow>> byAlbum = new HashMap<>();
            for (SongRow row : db.browseDao().songsOfAlbums(albumIds)) {
                byAlbum.computeIfAbsent(row.getAlbumId(), key -> new ArrayList<>()).add(row);
            }
            for (String albumId : albumIds) {
                List<SongRow> rows = byAlbum.get(albumId);
                if (rows != null) for (SongRow row : rows) songs.add(LocalMapping.song(row));
            }
            return songs;
        }, callback::onSongs, () -> callback.onSongs(new ArrayList<>()));
    }
}
