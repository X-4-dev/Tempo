package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.viewmodel.HomeViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;
import java.util.function.Supplier;

/**
 * Where each of Home's taps goes (code health UI-D, out of HomeTabMusicFragment): a song plays its
 * list from it, a song or artist mix starts, Best of plays, an album, artist, decade or playlist
 * opens its page, a long press opens its sheet (Navigates). Every section's adapter is given this one.
 */
@UnstableApi
final class HomeClickRouter implements Navigates {
    private final Fragment home;
    private final HomeViewModel viewModel;
    // The browser Home took on start (null before)
    private final Supplier<ListenableFuture<MediaBrowser>> browser;

    HomeClickRouter(@NonNull Fragment home, @NonNull HomeViewModel viewModel, @NonNull Supplier<ListenableFuture<MediaBrowser>> browser) {
        this.home = home;
        this.viewModel = viewModel;
        this.browser = browser;
    }

    @NonNull
    @Override
    public Fragment navigatingFrom() {
        return home;
    }

    private PlayerHost activity() {
        return PlayerHost.of(home);
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        PlayerHost activity = activity();
        if (bundle.containsKey(Constants.MEDIA_MIX)) {
            Child track = bundle.getParcelable(Constants.TRACK_OBJECT);

            // The similar songs can arrive after the user has left Home, so the mix goes
            // through the activity's browser rather than this fragment's.
            if (track != null) {
                Context appContext = home.requireContext().getApplicationContext();
                Toast.makeText(appContext, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
                // The mini player once the mix plays: nothing plays when AudioMuse can't answer
                MediaManager.startInstantMix(activity.getMediaBrowserListenableFuture(), track, MediaActions.INSTANT_MIX_SIZE, MediaActions.later(home.requireActivity())::showMiniPlayer,
                        () -> Toast.makeText(appContext, R.string.song_bottom_sheet_instant_mix_empty, Toast.LENGTH_SHORT).show(),
                        () -> MediaActions.mixUnavailable(appContext));
            }
        } else if (bundle.containsKey(Constants.MEDIA_CHRONOLOGY)) {
            List<Child> media = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
            MediaManager.startQueue(browser.get(), media, bundle.getInt(Constants.ITEM_POSITION),
                    new QueueSource(QueueSource.Type.SONG_LIST, "top_songs", home.getString(R.string.home_title_top_songs)));
            activity.showMiniPlayer();
        } else {
            List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
            int position = bundle.getInt(Constants.ITEM_POSITION);
            MediaManager.startQueue(browser.get(), tracks, position, QueueSource.tappedSong(tracks.get(position)));
            activity.showMiniPlayer();
        }
    }

    @Override
    public void onArtistClick(Bundle bundle) {
        if (bundle.containsKey(Constants.MEDIA_MIX) && bundle.getBoolean(Constants.MEDIA_MIX)) {
            startArtistMix(bundle.getParcelable(Constants.ARTIST_OBJECT));
        } else if (bundle.containsKey(Constants.MEDIA_BEST_OF) && bundle.getBoolean(Constants.MEDIA_BEST_OF)) {
            playArtistTopSongs(bundle.getParcelable(Constants.ARTIST_OBJECT));
        } else {
            open(R.id.artistPageFragment, bundle);
        }
    }

    /**
     * Artist mixes: the artist page's Mix, songs like the artist's from the whole library. The mix
     * can arrive after the user has left Home, so MediaActions sends it through the activity's
     * browser and its toasts through the application context (the artist sheet's Mix does the same).
     */
    private void startArtistMix(@Nullable ArtistID3 artist) {
        if (artist == null) return;

        MediaActions.artistMix(home.requireActivity(), artist);
    }

    /**
     * Plays {@code songs} from the first once they're read, those the rating filter lets through.
     * The read can answer after the screen turned, so it isn't tied to Home's view; MediaActions.Later
     * sends them through the browser of the screen shown then. Shuffle all and Best of.
     */
    void playWhenRead(@NonNull LiveData<List<Child>> songs, @NonNull QueueSource source) {
        if (browser.get() == null) return;

        MediaActions.Later later = MediaActions.later(home.requireActivity());
        LiveDataUtils.observeAnswer(songs, read -> {
            if (read == null) return;
            RatingRepository.filterByMinimum(read);
            later.play(read, source);
        });
    }

    // Best of plays the artist's top songs, one request and one start per tap
    private void playArtistTopSongs(@Nullable ArtistID3 artist) {
        if (artist == null) return;
        playWhenRead(viewModel.getArtistTopSongs(artist),
                new QueueSource(QueueSource.Type.ARTIST_TOP, artist.getId(), home.getString(R.string.queue_name_artist_top, artist.getName())));
    }

}
