package com.cappielloantonio.tempo.ui.fragment;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.Format;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.RepeatModeUtil;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.viewpager2.widget.ViewPager2;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.InnerFragmentPlayerControllerBinding;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.dialog.PlaybackSpeedDialog;
import com.cappielloantonio.tempo.ui.dialog.RatingDialog;
import com.cappielloantonio.tempo.ui.dialog.SleepTimerDialog;
import com.cappielloantonio.tempo.ui.dialog.TrackInfoDialog;
import com.cappielloantonio.tempo.ui.fragment.pager.PlayerControllerHorizontalPager;
import com.cappielloantonio.tempo.ui.player.PlayerColors;
import com.cappielloantonio.tempo.ui.player.PlayerTintApplier;
import com.cappielloantonio.tempo.util.AlbumYearGenresLine;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.MediaInfoLine;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.PlaybackSpeed;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.SleepTimerManager;
import com.cappielloantonio.tempo.viewmodel.PlayerBottomSheetViewModel;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.elevation.SurfaceColors;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.Objects;

@UnstableApi
public class PlayerControllerFragment extends Fragment {
    private static final String TAG = "PlayerCoverFragment";

    private InnerFragmentPlayerControllerBinding bind;
    private ViewPager2 playerMediaCoverViewPager;
    private ToggleButton buttonFavorite;
    private TextView playerMediaTitleLabel;
    private TextView playerArtistNameLabel;
    private TextView playerAlbumNameLabel;
    private TextView playerAlbumYearGenresLabel;
    private ToggleButton skipSilenceToggleButton;
    private TextView playerMediaInfoLine;
    private ConstraintLayout playerQuickActionView;
    private ImageButton playerOpenQueueButton;
    private ImageButton playerOpenLyricsButton;
    private ImageButton playerSleepTimerButton;
    private TextView playerSleepTimerLabel;

    // What the meta line shows (MediaInfoLine): kept so a speed change can redraw it
    private String infoFormat;
    private String infoTranscodedLabel;
    private int infoBitrateKbps;
    private int infoBitDepth;
    private int infoSampleRateHz;
    // Radio plays at normal speed and offers no speed choice
    private boolean speedAvailable = true;
    private MediaMetadata infoMetadata;
    private PlayerColors tint;
    // The year and genres line shows the loaded album only while it is the playing track's album,
    // so the last album's line doesn't linger while the next one loads
    private String currentAlbumId;
    private AlbumID3 loadedAlbum;

    private MainActivity activity;
    private PlayerBottomSheetViewModel playerBottomSheetViewModel;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = InnerFragmentPlayerControllerBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        playerBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(PlayerBottomSheetViewModel.class);

        init();
        initQuickActionView();
        initCoverLyricsSlideView();
        initMediaListenable();
        initMediaLabelButton();
        initArtistLabelButton();
        initTint();

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // The speed dialog saves each change; it is applied here with the current controller, which
        // also works for a dialog recreated after a rotation or reopened after the screen stopped
        requireActivity().getSupportFragmentManager().setFragmentResultListener(
                PlaybackSpeedDialog.RESULT_KEY, getViewLifecycleOwner(), (requestKey, result) -> applySavedPlaybackSpeed());
    }

    @Override
    public void onStart() {
        super.onStart();
        initializeBrowser();
        bindMediaController();
        SleepTimerManager.getInstance().setTickListener(this::updateSleepTimerUI);
    }

    @Override
    public void onStop() {
        SleepTimerManager.getInstance().setTickListener(null);
        releaseBrowser();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void init() {
        playerMediaCoverViewPager = bind.getRoot().findViewById(R.id.player_media_cover_view_pager);
        buttonFavorite = bind.getRoot().findViewById(R.id.button_favorite);
        playerMediaTitleLabel = bind.getRoot().findViewById(R.id.player_media_title_label);
        playerArtistNameLabel = bind.getRoot().findViewById(R.id.player_artist_name_label);
        playerAlbumNameLabel = bind.getRoot().findViewById(R.id.player_album_name_label);
        playerAlbumYearGenresLabel = bind.getRoot().findViewById(R.id.player_album_year_genres_label);
        skipSilenceToggleButton = bind.getRoot().findViewById(R.id.player_skip_silence_toggle_button);
        playerMediaInfoLine = bind.getRoot().findViewById(R.id.player_media_info_line);
        playerQuickActionView = bind.getRoot().findViewById(R.id.player_quick_action_view);
        playerOpenQueueButton = bind.getRoot().findViewById(R.id.player_open_queue_button);
        playerOpenLyricsButton = bind.getRoot().findViewById(R.id.player_open_lyrics_button);
        playerSleepTimerButton = bind.getRoot().findViewById(R.id.player_sleep_timer_button);
        playerSleepTimerLabel = bind.getRoot().findViewById(R.id.player_sleep_timer_label);
    }

    private void initQuickActionView() {
        playerQuickActionView.setBackgroundColor(SurfaceColors.getColorForElevation(requireContext(), 8));

        // Each labelled column is the tap target, icon and label together
        bind.getRoot().findViewById(R.id.player_queue_container).setOnClickListener(view -> {
            PlayerBottomSheetFragment playerBottomSheetFragment = (PlayerBottomSheetFragment) requireActivity().getSupportFragmentManager().findFragmentByTag("PlayerBottomSheet");
            if (playerBottomSheetFragment != null) {
                playerBottomSheetFragment.goToQueuePage();
            }
        });

        bind.getRoot().findViewById(R.id.player_sleep_timer_container).setOnClickListener(view ->
                new SleepTimerDialog().show(requireActivity().getSupportFragmentManager(), null));

        // The cover's sideways swipe changes the track, so lyrics open from here (Tempus #1026)
        bind.getRoot().findViewById(R.id.player_lyrics_container).setOnClickListener(view ->
                playerMediaCoverViewPager.setCurrentItem(playerMediaCoverViewPager.getCurrentItem() == 0 ? 1 : 0, true));
        updateLyricsButtonTint(false);
    }

    /** The lyrics button is highlighted while the lyrics show. */
    private void updateLyricsButtonTint(boolean lyricsShowing) {
        ImageViewCompat.setImageTintList(playerOpenLyricsButton, ColorStateList.valueOf(quickActionColor(playerOpenLyricsButton, lyricsShowing)));
    }

    /** A bottom-row icon's colour: the accent when on, else the ink; the cover's colours once the player is tinted. */
    private int quickActionColor(View view, boolean highlighted) {
        if (tint != null) return highlighted ? tint.getButton() : tint.getInk();
        return MaterialColors.getColor(view, highlighted
                ? com.google.android.material.R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOnSurface);
    }

    /** The whole page takes the cover's colours, crossfading from the last song's (UI refresh §4). */
    private void initTint() {
        new ViewModelProvider(requireActivity()).get(PlayerTintViewModel.class).getColors().observe(getViewLifecycleOwner(), colors -> {
            if (bind == null || colors == null) return;
            PlayerColors from = tint != null ? tint : colors;
            tint = colors;
            PlayerTintApplier.animate(from, colors, step -> {
                if (bind == null) return;
                PlayerTintApplier.controller(bind.getRoot(), step);
                updateLyricsButtonTint(playerMediaCoverViewPager.getCurrentItem() == 1);
                updateSleepTimerUI();
            });
        });
    }

    /** The sleep timer button is highlighted while a timer runs, with the time left (or "End of track") below it, else "Timer". */
    private void updateSleepTimerUI() {
        if (bind == null) return;

        SleepTimerManager timer = SleepTimerManager.getInstance();
        boolean active = timer.isActive();

        playerSleepTimerLabel.setText(active
                ? (timer.isEndOfTrack() ? getString(R.string.sleep_timer_end_of_track_label) : timer.getRemainingFormatted())
                : getString(R.string.player_label_timer));

        ImageViewCompat.setImageTintList(playerSleepTimerButton, ColorStateList.valueOf(quickActionColor(playerSleepTimerButton, active)));
    }

    private void initializeBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseBrowser() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
    }

    private void bindMediaController() {
        mediaBrowserListenableFuture.addListener(() -> {
            try {
                MediaBrowser mediaBrowser = mediaBrowserListenableFuture.get();

                bind.nowPlayingMediaControllerView.setPlayer(mediaBrowser);

                setMediaControllerListener(mediaBrowser);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, MoreExecutors.directExecutor());
    }

    private void setMediaControllerListener(MediaBrowser mediaBrowser) {
        setMediaControllerUI(mediaBrowser);
        setMetadata(mediaBrowser.getMediaMetadata());
        setMediaInfo(mediaBrowser.getMediaMetadata());

        mediaBrowser.addListener(new Player.Listener() {
            @Override
            public void onMediaMetadataChanged(@NonNull MediaMetadata mediaMetadata) {
                setMediaControllerUI(mediaBrowser);
                setMetadata(mediaMetadata);
                setMediaInfo(mediaMetadata);
            }

            @Override
            public void onTracksChanged(@NonNull Tracks tracks) {
                setMediaFormatFromFileReturnedByServer();
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_READY) {
                    setMediaFormatFromFileReturnedByServer();
                }
            }
        });
    }

    private void setMetadata(MediaMetadata mediaMetadata) {
        playerMediaTitleLabel.setText(String.valueOf(mediaMetadata.title));
        playerArtistNameLabel.setText(MusicUtil.getArtistLine(requireContext(), mediaMetadata));

        // Podcasts and radio have no album title, and the line goes
        playerAlbumNameLabel.setText(mediaMetadata.albumTitle != null ? mediaMetadata.albumTitle : "");

        playerMediaTitleLabel.setSelected(true);
        playerArtistNameLabel.setSelected(true);
        playerAlbumNameLabel.setSelected(true);
        playerAlbumNameLabel.setVisibility(mediaMetadata.albumTitle != null && !Objects.equals(mediaMetadata.albumTitle, "") ? View.VISIBLE : View.GONE);

        playerMediaTitleLabel.setVisibility(mediaMetadata.title != null && !Objects.equals(mediaMetadata.title, "") ? View.VISIBLE : View.GONE);
        playerArtistNameLabel.setVisibility(
                (mediaMetadata.artist != null && !Objects.equals(mediaMetadata.artist, ""))
                        || MusicUtil.isRadioWithAddress(mediaMetadata)
                        ? View.VISIBLE
                        : View.GONE);

        currentAlbumId = mediaMetadata.extras != null ? mediaMetadata.extras.getString("albumId") : null;
        renderAlbumYearGenres();
    }

    /** The album's year and genres under its name ("1959 • Jazz, Blues"); gone for podcasts, radio, or nothing known. */
    private void renderAlbumYearGenres() {
        if (bind == null) return;
        String text = loadedAlbum != null && currentAlbumId != null && currentAlbumId.equals(loadedAlbum.getId())
                ? AlbumYearGenresLine.text(loadedAlbum)
                : "";
        playerAlbumYearGenresLabel.setText(text);
        playerAlbumYearGenresLabel.setSelected(true);
        playerAlbumYearGenresLabel.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // B21 (Tempus 181af686, 98a45b60, 29c9d79b, dec72868): the format and quality from the item's
    // metadata (bitrate • bit depth • sample rate), then, for a stream, what the decoder actually
    // plays. It used to show "Transcoding requested" whenever a transcode was set, whether or not
    // the server transcoded.
    private void setMediaInfo(MediaMetadata mediaMetadata) {
        boolean isLocal = MusicUtil.isCurrentTrackLocal(getBrowser());

        infoFormat = null;
        infoTranscodedLabel = null;
        infoBitrateKbps = 0;
        infoBitDepth = 0;
        infoSampleRateHz = 0;

        if (mediaMetadata.extras != null) {
            int bitrate = mediaMetadata.extras.getInt("bitrate", 0);

            infoFormat = mediaMetadata.extras.getString("suffix", null);
            // A stream without a known bitrate shows no quality at all, as before
            if (bitrate != 0 || isLocal) {
                infoBitrateKbps = bitrate;
                infoBitDepth = mediaMetadata.extras.getInt("bitDepth", 0);
                infoSampleRateHz = mediaMetadata.extras.getInt("samplingRate", 0);
            }
        }

        if (!isLocal) {
            setMediaFormatFromFileReturnedByServer();
        }

        infoMetadata = mediaMetadata;
        renderMediaInfoLine();
    }

    private void renderMediaInfoLine() {
        if (bind == null) return;
        float speed = speedAvailable ? Preferences.getPlaybackSpeed() : 1f;
        playerMediaInfoLine.setText(MediaInfoLine.text(infoFormat, infoTranscodedLabel, infoBitrateKbps, infoBitDepth, infoSampleRateHz, speed));
    }

    /** The meta line's menu: today's ⓘ details, and the speed choice where speed applies. */
    private void showMediaInfoMenu(View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.getMenu().add(0, R.id.player_menu_track_info, 0, R.string.player_menu_track_info);
        if (speedAvailable) menu.getMenu().add(0, R.id.player_menu_playback_speed, 1, R.string.player_menu_playback_speed);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.player_menu_track_info) {
                if (infoMetadata != null) TrackInfoDialog.newInstance(infoMetadata).show(activity.getSupportFragmentManager(), null);
                return true;
            }
            if (item.getItemId() == R.id.player_menu_playback_speed) {
                // Each change comes back through applySavedPlaybackSpeed (a fragment result)
                new PlaybackSpeedDialog().show(requireActivity().getSupportFragmentManager(), null);
                return true;
            }
            return false;
        });
        menu.show();
    }

    private MediaBrowser getBrowser() {
        if (mediaBrowserListenableFuture == null || !mediaBrowserListenableFuture.isDone()) return null;
        try {
            return mediaBrowserListenableFuture.get();
        } catch (Exception e) {
            Log.e(TAG, "Unable to resolve media browser", e);
            return null;
        }
    }

    // What the server actually sent, read from the decoder: tagged "(Transcoding)" only when it
    // differs from the source format. A file played from the device keeps its metadata.
    private void setMediaFormatFromFileReturnedByServer() {
        if (bind == null || playerMediaInfoLine == null) return;

        MediaBrowser browser = getBrowser();
        if (browser == null || MusicUtil.isCurrentTrackLocal(browser)) return;

        Format format = MusicUtil.getCurrentAudioFormat(browser);
        if (format == null) return;

        Bundle extras = browser.getMediaMetadata().extras;
        String actual = MusicUtil.audioFormatLabel(format.sampleMimeType);
        String original = extras != null ? extras.getString("suffix", null) : null;
        boolean transcoded = MusicUtil.isTranscodedFormat(actual, original);

        if (actual != null && !actual.isEmpty()) {
            infoFormat = actual;
            infoTranscodedLabel = transcoded ? getString(R.string.player_transcoding) : null;
        }

        boolean isRadio = MusicUtil.isRadio(browser.getMediaMetadata());
        boolean decoderKnowsBitrate = format.bitrate != Format.NO_VALUE && format.bitrate > 0;
        if (isRadio || transcoded) {
            // The source's bitrate, sample rate and bit depth no longer apply
            infoBitDepth = 0;
            infoSampleRateHz = 0;
            if (decoderKnowsBitrate) {
                infoBitrateKbps = format.bitrate / 1000;
            } else if (transcoded && !MusicUtil.getBitratePreference().equals("0")) {
                infoBitrateKbps = parseKbps(MusicUtil.getBitratePreference());
            } else {
                infoBitrateKbps = 0;
            }
        }
        renderMediaInfoLine();
    }

    private static int parseKbps(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void setMediaControllerUI(MediaBrowser mediaBrowser) {
        initPlaybackSpeedButton();

        if (mediaBrowser.getMediaMetadata().extras != null) {
            switch (mediaBrowser.getMediaMetadata().extras.getString("type", Constants.MEDIA_TYPE_MUSIC)) {
                case Constants.MEDIA_TYPE_PODCAST:
                    bind.getRoot().setShowShuffleButton(false);
                    bind.getRoot().setShowRewindButton(true);
                    bind.getRoot().setShowPreviousButton(false);
                    bind.getRoot().setShowNextButton(false);
                    bind.getRoot().setShowFastForwardButton(true);
                    bind.getRoot().setRepeatToggleModes(RepeatModeUtil.REPEAT_TOGGLE_MODE_NONE);
                    speedAvailable = true;
                    bind.getRoot().findViewById(R.id.player_skip_silence_toggle_button).setVisibility(View.VISIBLE);
                    bind.getRoot().findViewById(R.id.button_favorite).setVisibility(View.GONE);
                    setPlaybackParameters(mediaBrowser);
                    break;
                case Constants.MEDIA_TYPE_RADIO:
                    bind.getRoot().setShowShuffleButton(false);
                    bind.getRoot().setShowRewindButton(false);
                    bind.getRoot().setShowPreviousButton(false);
                    bind.getRoot().setShowNextButton(false);
                    bind.getRoot().setShowFastForwardButton(false);
                    bind.getRoot().setRepeatToggleModes(RepeatModeUtil.REPEAT_TOGGLE_MODE_NONE);
                    speedAvailable = false;
                    bind.getRoot().findViewById(R.id.player_skip_silence_toggle_button).setVisibility(View.GONE);
                    bind.getRoot().findViewById(R.id.button_favorite).setVisibility(View.GONE);
                    resetPlaybackParameters(mediaBrowser);
                    break;
                case Constants.MEDIA_TYPE_MUSIC:
                default:
                    bind.getRoot().setShowShuffleButton(true);
                    bind.getRoot().setShowRewindButton(false);
                    bind.getRoot().setShowPreviousButton(true);
                    bind.getRoot().setShowNextButton(true);
                    bind.getRoot().setShowFastForwardButton(false);
                    bind.getRoot().setRepeatToggleModes(RepeatModeUtil.REPEAT_TOGGLE_MODE_ALL | RepeatModeUtil.REPEAT_TOGGLE_MODE_ONE);
                    speedAvailable = true;
                    bind.getRoot().findViewById(R.id.player_skip_silence_toggle_button).setVisibility(View.GONE);
                    bind.getRoot().findViewById(R.id.button_favorite).setVisibility(View.VISIBLE);
                    setPlaybackParameters(mediaBrowser);
                    break;
            }
        }
    }

    private void initCoverLyricsSlideView() {
        playerMediaCoverViewPager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);
        playerMediaCoverViewPager.setAdapter(new PlayerControllerHorizontalPager(this));
        // A sideways swipe changes the track on the cover and the lyrics alike, so only the
        // lyrics button turns between them
        playerMediaCoverViewPager.setUserInputEnabled(false);

        playerMediaCoverViewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                super.onPageSelected(position);

                PlayerBottomSheetFragment playerBottomSheetFragment = (PlayerBottomSheetFragment) requireActivity().getSupportFragmentManager().findFragmentByTag("PlayerBottomSheet");

                if (position == 0) {
                    activity.setBottomSheetDraggableState(true);

                    if (playerBottomSheetFragment != null) {
                        playerBottomSheetFragment.setPlayerControllerVerticalPagerDraggableState(true);
                    }
                } else if (position == 1) {
                    activity.setBottomSheetDraggableState(false);

                    if (playerBottomSheetFragment != null) {
                        playerBottomSheetFragment.setPlayerControllerVerticalPagerDraggableState(false);
                    }
                }
                updateLyricsButtonTint(position == 1);
            }
        });
    }

    private void initMediaListenable() {
        playerBottomSheetViewModel.getLiveMedia().observe(getViewLifecycleOwner(), media -> {
            if (media != null) {
                buttonFavorite.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, media.getId(), media.getStarred() != null));
                buttonFavorite.setOnClickListener(v -> playerBottomSheetViewModel.setFavorite(requireContext(), media));
                buttonFavorite.setOnLongClickListener(v -> {
                    Bundle bundle = new Bundle();
                    bundle.putParcelable(Constants.TRACK_OBJECT, media);

                    RatingDialog dialog = new RatingDialog();
                    dialog.setArguments(bundle);
                    dialog.show(requireActivity().getSupportFragmentManager(), null);

                    return true;
                });

                if (getActivity() != null) {
                    playerBottomSheetViewModel.refreshMediaInfo(requireActivity(), media);
                }
            }
        });
    }

    private void initMediaLabelButton() {
        playerBottomSheetViewModel.getLiveAlbum().observe(getViewLifecycleOwner(), album -> {
            loadedAlbum = album;
            renderAlbumYearGenres();
            if (album != null) {
                // The title and the album line both open the album
                View.OnClickListener openAlbum = view -> {
                    Bundle bundle = new Bundle();
                    bundle.putParcelable(Constants.ALBUM_OBJECT, album);
                    NavigationUtil.navigate(this, R.id.albumPageFragment, bundle);
                    activity.collapseBottomSheetDelayed();
                };
                playerMediaTitleLabel.setOnClickListener(openAlbum);
                playerAlbumNameLabel.setOnClickListener(openAlbum);
            }
        });
    }

    private void initArtistLabelButton() {
        playerBottomSheetViewModel.getLiveArtist().observe(getViewLifecycleOwner(), artist -> {
            if (artist != null) {
                playerArtistNameLabel.setOnClickListener(view -> {
                    Bundle bundle = new Bundle();
                    bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
                    NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
                    activity.collapseBottomSheetDelayed();
                });
            }
        });
    }

    private void initPlaybackSpeedButton() {
        // Speed and the track details moved from the top into the meta line's menu (UI refresh §4)
        playerMediaInfoLine.setOnClickListener(this::showMediaInfoMenu);

        skipSilenceToggleButton.setOnClickListener(view -> {
            Preferences.setSkipSilenceMode(!skipSilenceToggleButton.isChecked());
        });
    }

    public void goToControllerPage() {
        playerMediaCoverViewPager.setCurrentItem(0, false);
    }

    public void goToLyricsPage() {
        playerMediaCoverViewPager.setCurrentItem(1, true);
    }

    private void setPlaybackParameters(MediaBrowser mediaBrowser) {
        float currentSpeed = Preferences.getPlaybackSpeed();
        boolean skipSilence = Preferences.isSkipSilenceMode();

        mediaBrowser.setPlaybackParameters(PlaybackSpeed.parameters(currentSpeed));
        renderMediaInfoLine();

        // TODO Skippare il silenzio
        skipSilenceToggleButton.setChecked(skipSilence);
    }

    /** Applies the saved speed and pitch (just changed in the speed dialog) to the connected player. */
    private void applySavedPlaybackSpeed() {
        if (bind == null || mediaBrowserListenableFuture == null || !mediaBrowserListenableFuture.isDone()) return;
        try {
            MediaBrowser mediaBrowser = mediaBrowserListenableFuture.get();
            // Radio stays at normal speed (as the service keeps it), even if the dialog outlived the song
            if (MusicUtil.isRadio(mediaBrowser.getMediaMetadata())) return;
            setPlaybackParameters(mediaBrowser);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void resetPlaybackParameters(MediaBrowser mediaBrowser) {
        mediaBrowser.setPlaybackParameters(PlaybackParameters.DEFAULT);
        // TODO Resettare lo skip del silenzio
    }
}