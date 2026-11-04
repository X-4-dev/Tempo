package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.dialog.PlaylistActions;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.viewmodel.HomeViewModel;
import com.google.android.material.snackbar.Snackbar;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;
import java.util.function.Supplier;

/**
 * Where each of Home's taps goes (code health UI-D, out of HomeTabMusicFragment): a song plays its
 * list from it, a mix or an artist's radio and Best of play, an album, artist, decade or playlist
 * opens its page, a long press opens its sheet. Every section's adapter is given this one.
 */
@UnstableApi
final class HomeClickRouter implements ClickCallback {
    private final Fragment home;
    private final HomeViewModel viewModel;
    // The browser Home took on start (null before)
    private final Supplier<ListenableFuture<MediaBrowser>> browser;

    HomeClickRouter(@NonNull Fragment home, @NonNull HomeViewModel viewModel, @NonNull Supplier<ListenableFuture<MediaBrowser>> browser) {
        this.home = home;
        this.viewModel = viewModel;
        this.browser = browser;
    }

    private MainActivity activity() {
        return (MainActivity) home.requireActivity();
    }

    /** Plays the songs from the first, those the rating filter lets through; Shuffle all's answer too. */
    void playFromStart(@Nullable List<Child> songs, QueueSource source) {
        if (songs == null) return;

        MusicUtil.ratingFilter(songs);
        if (!songs.isEmpty()) {
            MediaManager.startQueue(browser.get(), songs, 0, source);
            activity().setBottomSheetInPeek(true);
        }
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        MainActivity activity = activity();
        if (bundle.containsKey(Constants.MEDIA_MIX)) {
            Child track = bundle.getParcelable(Constants.TRACK_OBJECT);
            activity.setBottomSheetInPeek(true);

            // The similar songs can arrive after the user has left Home, so the mix goes
            // through the activity's browser rather than this fragment's.
            if (track != null) {
                Context appContext = home.requireContext().getApplicationContext();
                Toast.makeText(appContext, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
                MediaManager.startInstantMix(activity.getMediaBrowserListenableFuture(), track, 20, () ->
                        Toast.makeText(appContext, R.string.song_bottom_sheet_instant_mix_empty, Toast.LENGTH_SHORT).show());
            }
        } else if (bundle.containsKey(Constants.MEDIA_CHRONOLOGY)) {
            List<Child> media = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
            MediaManager.startQueue(browser.get(), media, bundle.getInt(Constants.ITEM_POSITION),
                    new QueueSource(QueueSource.Type.SONG_LIST, "top_songs", home.getString(R.string.home_title_top_songs)));
            activity.setBottomSheetInPeek(true);
        } else {
            List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
            int position = bundle.getInt(Constants.ITEM_POSITION);
            MediaManager.startQueue(browser.get(), tracks, position, QueueSource.tappedSong(tracks.get(position)));
            activity.setBottomSheetInPeek(true);
        }
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(home, R.id.songBottomSheetDialog, bundle);
    }

    @Override
    public void onAlbumClick(Bundle bundle) {
        NavigationUtil.navigate(home, R.id.albumPageFragment, bundle);
    }

    @Override
    public void onAlbumLongClick(Bundle bundle) {
        NavigationUtil.navigate(home, R.id.albumBottomSheetDialog, bundle);
    }

    @Override
    public void onArtistClick(Bundle bundle) {
        if (bundle.containsKey(Constants.MEDIA_MIX) && bundle.getBoolean(Constants.MEDIA_MIX)) {
            Snackbar.make(home.requireView(), R.string.artist_adapter_radio_station_starting, Snackbar.LENGTH_LONG)
                    .setAnchorView(activity().bind.playerBottomSheet)
                    .show();

            playArtistTopSongs(bundle.getParcelable(Constants.ARTIST_OBJECT));
        } else if (bundle.containsKey(Constants.MEDIA_BEST_OF) && bundle.getBoolean(Constants.MEDIA_BEST_OF)) {
            playArtistTopSongs(bundle.getParcelable(Constants.ARTIST_OBJECT));
        } else {
            NavigationUtil.navigate(home, R.id.artistPageFragment, bundle);
        }
    }

    // Artist radio and Best of both play the artist's top songs, one request and one start per tap
    private void playArtistTopSongs(ArtistID3 artist) {
        if (artist == null || browser.get() == null) return;

        LiveDataUtils.observeAnswer(viewModel.getArtistTopSongs(artist), home.getViewLifecycleOwner(), songs -> playFromStart(songs,
                new QueueSource(QueueSource.Type.ARTIST_TOP, artist.getId(), home.getString(R.string.queue_name_artist_top, artist.getName()))));
    }

    @Override
    public void onArtistLongClick(Bundle bundle) {
        NavigationUtil.navigate(home, R.id.artistBottomSheetDialog, bundle);
    }

    @Override
    public void onYearClick(Bundle bundle) {
        NavigationUtil.navigate(home, R.id.songListPageFragment, bundle);
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        NavigationUtil.navigate(home, R.id.playlistPageFragment, bundle);
    }

    @Override
    public void onPlaylistLongClick(Bundle bundle) {
        // A smart playlist opens its rules instead (smart playlists spec §2)
        SmartPlaylistActions.onLongPress(home, bundle, () -> {
            Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
            if (playlist != null) PlaylistActions.showMenu(home, playlist);
        });
    }
}
