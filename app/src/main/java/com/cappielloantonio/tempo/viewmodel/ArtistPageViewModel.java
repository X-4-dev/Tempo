package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteToggle;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.KeyedRequest;

import java.util.List;

public class ArtistPageViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteToggle favoriteToggle;

    private ArtistID3 artist;
    private String refreshedId;
    private final MutableLiveData<ArtistID3> refreshedArtist = new MutableLiveData<>();

    // Each kept per artist, for redrawing the page and returning to it. The info is shared by the
    // bio and Similar artists, the albums by the list and Shuffle. One that couldn't load (null) is
    // asked for again on the next read.
    // The bio is optional: null ("none", or couldn't load) is kept too, as for an album's notes
    private final KeyedRequest<ArtistInfo2> artistInfo = new KeyedRequest<>(answer -> true);
    private final KeyedRequest<List<AlbumID3>> artistAlbums = new KeyedRequest<>();
    private final KeyedRequest<List<Child>> topSongs = new KeyedRequest<>();
    private final KeyedRequest<List<ArtistID3>> soundsLike = new KeyedRequest<>();

    public ArtistPageViewModel(@NonNull Application application) {
        this(application, AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().favoriteToggle());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    ArtistPageViewModel(@NonNull Application application, AlbumRepository albumRepository, ArtistRepository artistRepository, FavoriteToggle favoriteToggle) {
        super(application);

        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.favoriteToggle = favoriteToggle;
    }

    /**
     * The artist's albums, asked for once per artist. The page asked again on every redraw; only a
     * new artist, or an earlier request that never answered, sends getArtist now.
     */
    @NonNull
    public LiveData<List<AlbumID3>> getAlbumList() {
        String id = artist.getId();
        return artistAlbums.get(id, () -> albumRepository.getArtistAlbums(id));
    }

    /**
     * The artist's info: bio, image and similar artists. The page reads it twice, for the bio and
     * for Similar artists, and each read used to send its own getArtistInfo2.
     */
    @NonNull
    public LiveData<ArtistInfo2> getArtistInfo(String id) {
        return artistInfo.get(id, () -> artistRepository.getArtistFullInfo(id));
    }

    /** The current artist's top songs, asked for once per artist. */
    @NonNull
    public LiveData<List<Child>> getArtistTopSongList() {
        String id = artist.getId();
        return topSongs.get(id, () -> artistRepository.getTopSongs(id, 20));
    }

    /**
     * AudioMuse's "Sounds like" artists for the current artist, from the local copy (spec 2026-11-09
     * T7), read once per artist. Separate from the info's similar artists ("More like this", O5).
     */
    @NonNull
    public LiveData<List<ArtistID3>> getSoundsLikeArtists() {
        String id = artist.getId();
        return soundsLike.get(id, () -> artistRepository.getSoundsLikeArtists(id));
    }

    /** Shuffles from the albums the page has loaded, without asking for the artist again. */
    @NonNull
    public LiveData<List<Child>> getArtistShuffleList() {
        List<AlbumID3> albums = artistAlbums.answer(artist.getId());
        if (albums != null && !albums.isEmpty()) {
            return artistRepository.getRandomSong(albums, 50);
        }
        return artistRepository.getRandomSong(artist, 50);
    }

    /** All of the artist's songs, album by album (B9): for Play next, Add to queue and Add to playlist. */
    @NonNull
    public LiveData<List<Child>> getArtistAllSongs() {
        return artistRepository.getArtistAllSongs(artist.getId());
    }

    @Nullable
    public ArtistID3 getArtist() {
        return artist;
    }

    /** The artist with the server's star, once the background refresh has answered. */
    @NonNull
    public LiveData<ArtistID3> getRefreshedArtist() {
        return refreshedArtist;
    }

    /**
     * Shows {@code artist} (from the local copy) and asks the server for its star once per artist
     * (plan deviation 23); the page coming back to the same artist keeps the refreshed one.
     */
    public void setArtist(@Nullable ArtistID3 artist) {
        ArtistID3 refreshed = refreshedArtist.getValue();
        boolean same = artist != null && refreshedId != null && refreshedId.equals(artist.getId());
        this.artist = same && refreshed != null ? refreshed : artist;
        if (same || artist == null) return;

        String id = artist.getId();
        refreshedId = id;
        refreshedArtist.setValue(null);
        artistRepository.refreshArtistFields(artist, fields -> {
            if (!id.equals(refreshedId)) return;
            this.artist = fields;
            refreshedArtist.setValue(fields);
        });
    }

    public void setFavorite(@NonNull Context context) {
        favoriteToggle.artist(context, artist);
    }
}
