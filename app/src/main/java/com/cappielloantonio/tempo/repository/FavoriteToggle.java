package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;
import android.content.Context;

import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Preferences;

/**
 * Stars or unstars an item and, when it is now starred and that kind's "sync starred" setting is
 * on, downloads it for offline use (code health VM-7). One of these serves every screen with a
 * star button; it holds no state.
 */
public class FavoriteToggle {
    private final FavoriteRepository favorites;
    private final StarredSyncRepository starredSync;

    public FavoriteToggle(FavoriteRepository favorites, StarredSyncRepository starredSync) {
        this.favorites = favorites;
        this.starredSync = starredSync;
    }

    /** Toggles the song's star; true when it is now starred and the star was sent (online), false for one queued offline. */
    public boolean song(@NonNull Context context, Child song) {
        boolean starred = favorites.toggleSong(song);
        if (starred && Preferences.isStarredSyncEnabled()) starredSync.syncSong(context, song);
        return starred;
    }

    /** As {@link #song}, for an album. */
    public boolean album(@NonNull Context context, AlbumID3 album) {
        boolean starred = favorites.toggleAlbum(album);
        if (starred && Preferences.isStarredAlbumsSyncEnabled()) starredSync.syncAlbum(context, album);
        return starred;
    }

    /** As {@link #song}, for an artist. */
    public boolean artist(@NonNull Context context, @NonNull ArtistID3 artist) {
        boolean starred = favorites.toggleArtist(artist);
        if (starred && Preferences.isStarredArtistsSyncEnabled()) starredSync.syncArtist(context, artist.getId());
        return starred;
    }
}
