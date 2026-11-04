package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.dialog.GenreMixMenu;
import com.cappielloantonio.tempo.ui.dialog.PlaylistActions;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;

/**
 * Where a tapped album, artist, song, genre, decade or playlist goes, the same from every page (code
 * health UI-B5: the routing was copied into a dozen pages). A page lists them, implements this and
 * says where it navigates from; it overrides only what it does differently (playing, remembering).
 * Each opening hides the keyboard first, as the catalogue pages did after their search field.
 */
public interface Navigates extends ClickCallback {
    /** The page the navigation starts from. */
    @NonNull
    Fragment navigatingFrom();

    /** Opens {@code destination} with {@code bundle}, the keyboard hidden. */
    default void open(int destination, Bundle bundle) {
        View view = navigatingFrom().getView();
        if (view != null) UIUtil.hideKeyboard(view);
        NavigationUtil.navigate(navigatingFrom(), destination, bundle);
    }

    @Override
    default void onMediaLongClick(Bundle bundle) {
        open(R.id.songBottomSheetDialog, bundle);
    }

    @Override
    default void onAlbumClick(Bundle bundle) {
        open(R.id.albumPageFragment, bundle);
    }

    @Override
    default void onAlbumLongClick(Bundle bundle) {
        open(R.id.albumBottomSheetDialog, bundle);
    }

    @Override
    default void onArtistClick(Bundle bundle) {
        open(R.id.artistPageFragment, bundle);
    }

    @Override
    default void onArtistLongClick(Bundle bundle) {
        open(R.id.artistBottomSheetDialog, bundle);
    }

    @Override
    default void onGenreClick(Bundle bundle) {
        open(R.id.songListPageFragment, bundle);
    }

    @Override
    default void onGenreLongClick(Bundle bundle) {
        GenreMixMenu.show(navigatingFrom(), bundle);
    }

    @Override
    default void onYearClick(Bundle bundle) {
        open(R.id.songListPageFragment, bundle);
    }

    @Override
    default void onPlaylistClick(Bundle bundle) {
        open(R.id.playlistPageFragment, bundle);
    }

    @Override
    default void onPlaylistLongClick(Bundle bundle) {
        Fragment page = navigatingFrom();
        View view = page.getView();
        if (view != null) UIUtil.hideKeyboard(view);
        // A smart playlist opens its rules instead (smart playlists spec §2); the lists follow
        // PlaylistRepository's change signal, so there is nothing to refresh by hand
        SmartPlaylistActions.onLongPress(page, bundle, () -> {
            Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
            if (playlist != null) PlaylistActions.showMenu(page, playlist);
        });
    }
}
