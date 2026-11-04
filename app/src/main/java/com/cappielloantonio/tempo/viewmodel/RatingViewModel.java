package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;

public class RatingViewModel extends AndroidViewModel {
    private final SongRepository songRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final RatingRepository ratingRepository;

    private Child song;
    private AlbumID3 album;
    private ArtistID3 artist;

    public RatingViewModel(@NonNull Application application) {
        this(application, AppContainer.get().songs(), AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().ratings());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    RatingViewModel(@NonNull Application application, SongRepository songRepository, AlbumRepository albumRepository, ArtistRepository artistRepository, RatingRepository ratingRepository) {
        super(application);

        this.songRepository = songRepository;
        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.ratingRepository = ratingRepository;
    }

    @Nullable
    public Child getSong() {
        return song;
    }

    @NonNull
    public LiveData<Child> getLiveSong() {
        return songRepository.getSong(song.getId());
    }

    public void setSong(Child song) {
        this.song = song;
        this.album = null;
        this.artist = null;
    }

    @Nullable
    public AlbumID3 getAlbum() {
        return album;
    }

    @NonNull
    public LiveData<AlbumID3> getLiveAlbum() {
        return albumRepository.getAlbum(album.getId());
    }

    public void setAlbum(AlbumID3 album) {
        this.song = null;
        this.album = album;
        this.artist = null;
    }

    @Nullable
    public ArtistID3 getArtist() {
        return artist;
    }

    @NonNull
    public LiveData<ArtistID3> getLiveArtist() {
        return artistRepository.getArtist(artist.getId());
    }

    public void setArtist(ArtistID3 artist) {
        this.song = null;
        this.album = null;
        this.artist = artist;
    }

    public void rate(int star) {
        if (song != null) {
            ratingRepository.rate(RatingRepository.Kind.SONG, song.getId(), star);
        } else if (album != null) {
            ratingRepository.rate(RatingRepository.Kind.ALBUM, album.getId(), star);
        } else if (artist != null) {
            ratingRepository.rate(RatingRepository.Kind.ARTIST, artist.getId(), star);
        }
    }
}
