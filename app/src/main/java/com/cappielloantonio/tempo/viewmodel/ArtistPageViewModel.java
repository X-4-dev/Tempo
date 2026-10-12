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

    public LiveData<List<AlbumID3>> getAlbumList() {
        return albumRepository.getArtistAlbums(artist.getId());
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

    public LiveData<List<Child>> getArtistShuffleList() {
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
