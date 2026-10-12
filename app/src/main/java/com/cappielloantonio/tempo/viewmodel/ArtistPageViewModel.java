package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.content.Context;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.interfaces.StarCallback;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.Date;
import java.util.List;
import java.util.Objects;

public class ArtistPageViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteRepository favoriteRepository;
    private final StarredSyncRepository starredSyncRepository;

    private ArtistID3 artist;

    // One artist's getArtistInfo2 answer, shared by the bio and Similar artists and kept for
    // returning to the page. The repository posts nothing on failure, so a request with no answer
    // counts as in flight for this long and is then sent again, as in LibraryViewModel.
    private static final long ARTIST_INFO_IN_FLIGHT_MS = 30_000;
    private String artistInfoId;
    private LiveData<ArtistInfo2> artistInfo;
    private long artistInfoSentAt;

    // One artist's album list, kept for redrawing the page and for Shuffle. The repository starts
    // it with an empty placeholder and posts nothing on failure, so a request still on the
    // placeholder counts as in flight for this long and is then sent again.
    private static final long ARTIST_ALBUMS_IN_FLIGHT_MS = 30_000;
    private String albumsRequestedFor;
    private LiveData<List<AlbumID3>> artistAlbums;
    private List<AlbumID3> artistAlbumsPlaceholder;
    private long artistAlbumsSentAt;

    // One artist's top songs, kept so returning to the page draws them without asking again.
    private String topSongsArtistId;
    private LiveData<List<Child>> topSongs;
    private List<Child> topSongsPlaceholder;

    public ArtistPageViewModel(@NonNull Application application) {
        super(application);

        albumRepository = new AlbumRepository();
        artistRepository = new ArtistRepository();
        favoriteRepository = new FavoriteRepository();
        starredSyncRepository = new StarredSyncRepository();
    }

    /**
     * The artist's albums, asked for once per artist. The page asked again on every redraw; only a
     * new artist, or an earlier request that never answered, sends getArtist now.
     */
    public LiveData<List<AlbumID3>> getAlbumList() {
        long now = SystemClock.elapsedRealtime();
        boolean unanswered = artistAlbums != null && artistAlbums.getValue() == artistAlbumsPlaceholder;

        if (artistAlbums == null || !Objects.equals(albumsRequestedFor, artist.getId())
                || (unanswered && now - artistAlbumsSentAt >= ARTIST_ALBUMS_IN_FLIGHT_MS)) {
            albumsRequestedFor = artist.getId();
            artistAlbums = albumRepository.getArtistAlbums(albumsRequestedFor);
            artistAlbumsPlaceholder = artistAlbums.getValue();
            artistAlbumsSentAt = now;
        }

        return artistAlbums;
    }

    /**
     * The artist's info: bio, image and similar artists. The page reads it twice, for the bio and
     * for Similar artists, and each read used to send its own getArtistInfo2.
     */
    public LiveData<ArtistInfo2> getArtistInfo(String id) {
        long now = SystemClock.elapsedRealtime();
        boolean unanswered = artistInfo != null && artistInfo.getValue() == null;

        if (artistInfo == null || !Objects.equals(artistInfoId, id)
                || (unanswered && now - artistInfoSentAt >= ARTIST_INFO_IN_FLIGHT_MS)) {
            artistInfoId = id;
            artistInfo = artistRepository.getArtistFullInfo(id);
            artistInfoSentAt = now;
        }

        return artistInfo;
    }

    /**
     * The current artist's top songs. Asks the server once per artist; an empty answer, which is
     * also what a failed request gives, is asked for again next time instead of being kept.
     */
    public LiveData<List<Child>> getArtistTopSongList() {
        List<Child> current = topSongs != null ? topSongs.getValue() : null;
        boolean answeredEmpty = current != null && current != topSongsPlaceholder && current.isEmpty();

        if (topSongs == null || answeredEmpty || !Objects.equals(topSongsArtistId, artist.getId())) {
            topSongsArtistId = artist.getId();
            topSongs = artistRepository.getTopSongs(artist.getName(), 20);
            topSongsPlaceholder = topSongs.getValue();
        }

        return topSongs;
    }

    /** Shuffles from the albums the page has loaded, without asking for the artist again. */
    public LiveData<List<Child>> getArtistShuffleList() {
        List<AlbumID3> albums = artistAlbums != null && Objects.equals(albumsRequestedFor, artist.getId())
                ? artistAlbums.getValue() : null;
        if (albums != null && albums != artistAlbumsPlaceholder && !albums.isEmpty()) {
            return artistRepository.getRandomSong(albums, 50);
        }
        return artistRepository.getRandomSong(artist, 50);
    }

    /** All of the artist's songs, album by album (B9): for Play next, Add to queue and Add to playlist. */
    public LiveData<List<Child>> getArtistAllSongs() {
        return artistRepository.getArtistAllSongs(artist.getId());
    }

    public LiveData<List<Child>> getArtistInstantMix() {
        return artistRepository.getInstantMix(artist, 20);
    }

    public ArtistID3 getArtist() {
        return artist;
    }

    public void setArtist(ArtistID3 artist) {
        this.artist = artist;
    }

    public void setFavorite(Context context) {
        if (FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, artist.getId(), artist.getStarred() != null)) {
            if (NetworkUtil.isOffline()) {
                removeFavoriteOffline();
            } else {
                removeFavoriteOnline();
            }
        } else {
            if (NetworkUtil.isOffline()) {
                setFavoriteOffline();
            } else {
                setFavoriteOnline(context);
            }
        }
    }

    private void removeFavoriteOffline() {
        favoriteRepository.starLater(null, null, artist.getId(), false);
        artist.setStarred(null);
    }

    private void removeFavoriteOnline() {
        favoriteRepository.unstar(null, null, artist.getId(), new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(null, null, artist.getId(), false);
            }
        });

        artist.setStarred(null);
    }

    private void setFavoriteOffline() {
        favoriteRepository.starLater(null, null, artist.getId(), true);
        artist.setStarred(new Date());
    }

    private void setFavoriteOnline(Context context) {
        favoriteRepository.star(null, null, artist.getId(), new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(null, null, artist.getId(), true);
            }
        });

        artist.setStarred(new Date());

        if (Preferences.isStarredArtistsSyncEnabled()) {
            starredSyncRepository.syncArtist(context, artist.getId());
        }
    }
}
