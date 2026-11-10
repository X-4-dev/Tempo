package com.cappielloantonio.tempo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.ChronologyRepository;
import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.repository.DownloadRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.FavoriteToggle;
import com.cappielloantonio.tempo.repository.GenreRepository;
import com.cappielloantonio.tempo.repository.LyricsRepository;
import com.cappielloantonio.tempo.repository.OpenRepository;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.repository.ServerRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.repository.SystemRepository;

import java.util.function.Supplier;

/**
 * The app's repositories, one of each, built when first asked for (code health VM-1). View models
 * take theirs through their constructor; their public constructor (the one the default
 * ViewModelProvider factory calls) asks this container. Repositories hold no state of their own,
 * so one instance serves every screen; tests pass mocks to a view model's constructor instead, or
 * {@link #install} a container of their own.
 */
public class AppContainer {
    private static volatile AppContainer instance;

    @NonNull
    public static AppContainer get() {
        AppContainer current = instance;
        if (current != null) return current;
        synchronized (AppContainer.class) {
            if (instance == null) instance = new AppContainer();
            return instance;
        }
    }

    /** Makes {@code container} the app's; null goes back to a new one at the next {@link #get}. */
    @VisibleForTesting
    public static void install(@Nullable AppContainer container) {
        instance = container;
    }

    private final Lazy<AlbumRepository> albums = new Lazy<>(AlbumRepository::new);
    private final Lazy<ArtistRepository> artists = new Lazy<>(ArtistRepository::new);
    private final Lazy<ChronologyRepository> chronology = new Lazy<>(ChronologyRepository::new);
    private final Lazy<DirectoryRepository> directories = new Lazy<>(DirectoryRepository::new);
    private final Lazy<DownloadRepository> downloads = new Lazy<>(DownloadRepository::new);
    private final Lazy<FavoriteRepository> favorites = new Lazy<>(FavoriteRepository::new);
    private final Lazy<FavoriteToggle> favoriteToggle = new Lazy<>(() -> new FavoriteToggle(favorites(), starredSync()));
    private final Lazy<GenreRepository> genres = new Lazy<>(GenreRepository::new);
    private final Lazy<LyricsRepository> lyrics = new Lazy<>(LyricsRepository::new);
    private final Lazy<OpenRepository> open = new Lazy<>(OpenRepository::new);
    private final Lazy<PlaylistRepository> playlists = new Lazy<>(PlaylistRepository::new);
    private final Lazy<QueueRepository> queues = new Lazy<>(QueueRepository::new);
    private final Lazy<RatingRepository> ratings = new Lazy<>(RatingRepository::new);
    private final Lazy<ServerRepository> servers = new Lazy<>(ServerRepository::new);
    private final Lazy<SharingRepository> sharing = new Lazy<>(SharingRepository::new);
    private final Lazy<SongRepository> songs = new Lazy<>(SongRepository::new);
    private final Lazy<com.cappielloantonio.tempo.sonic.SonicRepository> sonic = new Lazy<>(com.cappielloantonio.tempo.sonic.SonicRepository::new);
    private final Lazy<StarredSyncRepository> starredSync = new Lazy<>(StarredSyncRepository::new);
    private final Lazy<SystemRepository> system = new Lazy<>(SystemRepository::new);

    public AlbumRepository albums() { return albums.get(); }
    public ArtistRepository artists() { return artists.get(); }
    public ChronologyRepository chronology() { return chronology.get(); }
    public DirectoryRepository directories() { return directories.get(); }
    public DownloadRepository downloads() { return downloads.get(); }
    public FavoriteRepository favorites() { return favorites.get(); }
    public FavoriteToggle favoriteToggle() { return favoriteToggle.get(); }
    public GenreRepository genres() { return genres.get(); }
    public LyricsRepository lyrics() { return lyrics.get(); }
    public OpenRepository open() { return open.get(); }
    public PlaylistRepository playlists() { return playlists.get(); }
    public QueueRepository queues() { return queues.get(); }
    public RatingRepository ratings() { return ratings.get(); }
    public ServerRepository servers() { return servers.get(); }
    public SharingRepository sharing() { return sharing.get(); }
    public SongRepository songs() { return songs.get(); }
    public com.cappielloantonio.tempo.sonic.SonicRepository sonic() { return sonic.get(); }
    public StarredSyncRepository starredSync() { return starredSync.get(); }
    public SystemRepository system() { return system.get(); }

    /** Built once, on first use, by whichever thread asks first. */
    private static final class Lazy<T> {
        private final Supplier<T> make;
        private volatile T value;

        Lazy(Supplier<T> make) {
            this.make = make;
        }

        T get() {
            T current = value;
            if (current != null) return current;
            synchronized (this) {
                if (value == null) value = make.get();
                return value;
            }
        }
    }
}
