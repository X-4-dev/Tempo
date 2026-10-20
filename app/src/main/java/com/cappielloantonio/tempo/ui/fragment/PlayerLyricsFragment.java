package com.cappielloantonio.tempo.ui.fragment;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.os.Handler;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.Layout;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.player.CoverTint;
import com.cappielloantonio.tempo.ui.player.PlayerColors;
import com.cappielloantonio.tempo.ui.player.PlayerTintApplier;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.cappielloantonio.tempo.databinding.InnerFragmentPlayerLyricsBinding;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Line;
import com.cappielloantonio.tempo.subsonic.models.LyricsList;
import com.cappielloantonio.tempo.subsonic.models.StructuredLyrics;
import com.cappielloantonio.tempo.ui.view.TrackSwipeLayout;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.PlayerBottomSheetViewModel;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.List;


@OptIn(markerClass = UnstableApi.class)
public class PlayerLyricsFragment extends Fragment {
    private static final String TAG = "PlayerLyricsFragment";

    private InnerFragmentPlayerLyricsBinding bind;
    private PlayerBottomSheetViewModel playerBottomSheetViewModel;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;
    private MediaBrowser mediaBrowser;
    private Handler syncLyricsHandler;
    private Integer lastLineIdx;
    private PlayerColors tint;
    private String currentLyrics;
    private LyricsList currentLyricsList;
    private String currentDescription;
    private Runnable syncLyricsRunnable;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        bind = InnerFragmentPlayerLyricsBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        playerBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(PlayerBottomSheetViewModel.class);

        initOverlay();

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initPanelContent();
        initTint();
    }

    /** The lyrics take the cover's ink, over the controller's wash (UI refresh §4). */
    private void initTint() {
        new ViewModelProvider(requireActivity()).get(PlayerTintViewModel.class).getColors().observe(getViewLifecycleOwner(), colors -> {
            if (bind == null || colors == null) return;
            tint = colors;
            PlayerTintApplier.lyrics(bind.getRoot(), colors);
            // The synced lines are drawn with their colours: draw them again
            lastLineIdx = null;
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        initializeBrowser();

    }

    @Override
    public void onResume() {
        super.onResume();
        bindMediaController();
    }

    @Override
    public void onPause() {
        super.onPause();
        releaseHandler();
        if (mediaBrowser != null) mediaBrowser.removeListener(playingListener);
        if (bind != null) bind.lyricsTrackSwipeLayout.setCallback(null);
        updateKeepScreenOn();
    }

    // A sideways swipe on the lyrics changes the track as one on the cover does, staying on the
    // lyrics; only the player's lyrics button goes back to the cover
    private void initTrackSwipe(MediaBrowser mediaBrowser) {
        if (bind == null) return;

        bind.lyricsTrackSwipeLayout.setCallback(new TrackSwipeLayout.Callback() {
            @Override
            public boolean hasTrack(int direction) {
                return PlayerCoverFragment.trackIndex(mediaBrowser, direction) != C.INDEX_UNSET;
            }

            @Override
            public void onSwiped(int direction) {
                int index = PlayerCoverFragment.trackIndex(mediaBrowser, direction);
                if (index != C.INDEX_UNSET) mediaBrowser.seekToDefaultPosition(index);
            }
        });
    }

    // The screen stays on while the lyrics are on screen and playing. This page is only resumed
    // while it is the player's current page with the sheet expanded (collapsing the sheet returns
    // the player to its first page); a paused song no longer keeps the screen on.
    private final Player.Listener playingListener = new Player.Listener() {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            updateKeepScreenOn();
        }
    };

    private void updateKeepScreenOn() {
        if (getActivity() == null) return;

        boolean keepOn = isResumed() && mediaBrowser != null && mediaBrowser.isPlaying();
        if (keepOn) {
            getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else if (!Preferences.isDisplayAlwaysOn()) {
            getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    @Override
    public void onStop() {
        releaseBrowser();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void initOverlay() {
        bind.syncLyricsTapButton.setOnClickListener(view -> {
            playerBottomSheetViewModel.changeSyncLyricsState();
        });

        bind.downloadLyricsButton.setOnClickListener(view -> {
            boolean saved = playerBottomSheetViewModel.downloadCurrentLyrics();
            Toast.makeText(requireContext(), saved ? R.string.player_lyrics_download_success : R.string.player_lyrics_download_failure, Toast.LENGTH_SHORT).show();
        });
    }

    private void initializeBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseHandler() {
        if (syncLyricsHandler != null) {
            syncLyricsHandler.removeCallbacks(syncLyricsRunnable);
            syncLyricsHandler = null;
        }
    }

    private void releaseBrowser() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
    }

    private void bindMediaController() {
        mediaBrowserListenableFuture.addListener(() -> {
            try {
                mediaBrowser = mediaBrowserListenableFuture.get();
                defineProgressHandler();

                // Resolved after onPause: the listener would outlive the page
                if (isResumed()) {
                    mediaBrowser.addListener(playingListener);
                    updateKeepScreenOn();
                    initTrackSwipe(mediaBrowser);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, MoreExecutors.directExecutor());
    }

    private void initPanelContent() {
        // Observe every source once and render from the latest of each. Which of lyrics/lyricsList
        // the view model fills depends on the server's extensions, which may only become known after
        // this view exists (e.g. right after the first login), so the view must not pick one up front.
        playerBottomSheetViewModel.getLiveLyrics().observe(getViewLifecycleOwner(), lyrics -> {
            currentLyrics = lyrics;
            updatePanelContent();
        });

        playerBottomSheetViewModel.getLiveLyricsList().observe(getViewLifecycleOwner(), lyricsList -> {
            currentLyricsList = lyricsList;
            updatePanelContent();
        });

        playerBottomSheetViewModel.getLiveDescription().observe(getViewLifecycleOwner(), description -> {
            currentDescription = description;
            updatePanelContent();
        });

        // B17: the download button shows a tick once this song's lyrics are saved
        playerBottomSheetViewModel.getLyricsCachedState().observe(getViewLifecycleOwner(), cached -> {
            if (bind == null) return;
            boolean isCached = Boolean.TRUE.equals(cached);
            bind.downloadLyricsButton.setIconResource(isCached ? R.drawable.ic_done : R.drawable.ic_download);
            bind.downloadLyricsButton.setContentDescription(getString(isCached ? R.string.player_lyrics_downloaded_content_description : R.string.player_lyrics_download_content_description));
        });
    }

    private void updatePanelContent() {
        if (bind == null) return;

        bind.nowPlayingSongLyricsSrollView.smoothScrollTo(0, 0);

        if (currentLyrics != null && !currentLyrics.trim().equals("")) {
            bind.nowPlayingSongLyricsTextView.setText(MusicUtil.getReadableLyrics(currentLyrics));
            bind.nowPlayingSongLyricsTextView.setVisibility(View.VISIBLE);
            bind.emptyDescriptionImageView.setVisibility(View.GONE);
            bind.titleEmptyDescriptionLabel.setVisibility(View.GONE);
            bind.syncLyricsTapButton.setVisibility(View.GONE);
            bind.downloadLyricsButton.setVisibility(View.VISIBLE);
        } else if (currentLyricsList != null && currentLyricsList.getStructuredLyrics() != null) {
            setSyncLirics(currentLyricsList);
            bind.nowPlayingSongLyricsTextView.setVisibility(View.VISIBLE);
            bind.emptyDescriptionImageView.setVisibility(View.GONE);
            bind.titleEmptyDescriptionLabel.setVisibility(View.GONE);
            bind.syncLyricsTapButton.setVisibility(View.VISIBLE);
            bind.downloadLyricsButton.setVisibility(View.VISIBLE);
        } else if (currentDescription != null && !currentDescription.trim().equals("")) {
            bind.nowPlayingSongLyricsTextView.setText(MusicUtil.getReadableLyrics(currentDescription));
            bind.nowPlayingSongLyricsTextView.setVisibility(View.VISIBLE);
            bind.emptyDescriptionImageView.setVisibility(View.GONE);
            bind.titleEmptyDescriptionLabel.setVisibility(View.GONE);
            bind.syncLyricsTapButton.setVisibility(View.GONE);
            bind.downloadLyricsButton.setVisibility(View.GONE);
        } else {
            bind.nowPlayingSongLyricsTextView.setVisibility(View.GONE);
            bind.emptyDescriptionImageView.setVisibility(View.VISIBLE);
            bind.titleEmptyDescriptionLabel.setVisibility(View.VISIBLE);
            bind.syncLyricsTapButton.setVisibility(View.GONE);
            bind.downloadLyricsButton.setVisibility(View.GONE);
        }
    }

    @SuppressLint("DefaultLocale")
    private void setSyncLirics(LyricsList lyricsList) {
        // The text is replaced with plain lines below, so the next sync tick must redraw the highlight
        lastLineIdx = null;

        if (lyricsList.getStructuredLyrics() != null && !lyricsList.getStructuredLyrics().isEmpty() && lyricsList.getStructuredLyrics().get(0).getLine() != null) {
            StringBuilder lyricsBuilder = new StringBuilder();
            List<Line> lines = lyricsList.getStructuredLyrics().get(0).getLine();

            if (lines != null) {
                for (Line line : lines) {
                    lyricsBuilder.append(lineText(line)).append("\n\n");
                }
            }

            bind.nowPlayingSongLyricsTextView.setText(lyricsBuilder.toString());
        }
    }

    // A line's text, trimmed; empty for a line the server sent without one
    private static String lineText(Line line) {
        return line != null && line.getValue() != null ? line.getValue().trim() : "";
    }

    private void defineProgressHandler() {
        playerBottomSheetViewModel.getLiveLyricsList().observe(getViewLifecycleOwner(), lyricsList -> {
            lastLineIdx = null;

            if (lyricsList != null) {

                // Not synced, or no structured lyrics in the list at all: get(0) of an empty list threw
                List<StructuredLyrics> structured = lyricsList.getStructuredLyrics();
                if (structured != null && (structured.isEmpty() || structured.get(0) == null || !structured.get(0).getSynced())) {
                    releaseHandler();
                    return;
                }

                // The saved copy and then the server's answer can both arrive for one song: one
                // ticking handler, not one per update
                releaseHandler();
                syncLyricsHandler = new Handler();
                syncLyricsRunnable = () -> {
                    if (syncLyricsHandler != null) {
                        if (bind != null) {
                            displaySyncedLyrics();
                        }

                        syncLyricsHandler.postDelayed(syncLyricsRunnable, 250);
                    }
                };

                syncLyricsHandler.postDelayed(syncLyricsRunnable, 250);
            } else {
                releaseHandler();
            }
        });
    }

    private void displaySyncedLyrics() {
        // The lyrics can come before the player has connected; the next tick tries again
        if (mediaBrowser == null) return;

        LyricsList lyricsList = playerBottomSheetViewModel.getLiveLyricsList().getValue();
        int timestamp = (int) (mediaBrowser.getCurrentPosition());

        if (lyricsList != null && lyricsList.getStructuredLyrics() != null && !lyricsList.getStructuredLyrics().isEmpty() && lyricsList.getStructuredLyrics().get(0).getLine() != null) {
            List<Line> lines = lyricsList.getStructuredLyrics().get(0).getLine();

            if (lines == null || lines.isEmpty()) return;

            // Index of the line currently playing: the last line that has started (-1 before the first one)
            int curIdx = -1;
            for (int i = 0; i < lines.size(); i++) {
                Integer start = lines.get(i).getStart();
                if (start != null && start > timestamp) {
                    break;
                }
                curIdx = i;
            }

            // Only rebuild the text when the highlighted line changes, so the user can scroll in between
            if (lastLineIdx != null && curIdx == lastLineIdx) {
                return;
            }
            lastLineIdx = curIdx;

            StringBuilder lyricsBuilder = new StringBuilder();
            for (Line line : lines) {
                lyricsBuilder.append(lineText(line)).append("\n\n");
            }

            String lyrics = lyricsBuilder.toString();
            Spannable spannableString = new SpannableString(lyrics);

            // Make each line clickable to seek to it, and highlight the current one. The colours are
            // read now: the spans draw later, when requireContext() threw if the page had gone.
            int highlightColor = tint != null ? tint.getInk() : requireContext().getResources().getColor(R.color.lyricsTextColor, null);
            int shadowColor = tint != null ? CoverTint.lyricShadow(tint) : requireContext().getResources().getColor(R.color.shadowsLyricsTextColor, null);
            int offset = 0;
            int highlightStart = -1;
            for (int i = 0; i < lines.size(); i++) {
                boolean highlight = i == curIdx;
                if (highlight) highlightStart = offset;

                int len = lineText(lines.get(i)).length() + 2;
                final Integer lineStart = lines.get(i).getStart();
                spannableString.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(@NonNull View view) {
                        // Seeking to 1ms after the actual start prevents scrolling / highlighting artifacts
                        if (lineStart != null && mediaBrowser != null) {
                            mediaBrowser.seekTo(lineStart + 1);
                        }
                    }

                    @Override
                    public void updateDrawState(@NonNull TextPaint ds) {
                        super.updateDrawState(ds);
                        ds.setUnderlineText(false);
                        ds.setColor(highlight ? highlightColor : shadowColor);
                    }
                }, offset, offset + len, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                offset += len;
            }

            bind.nowPlayingSongLyricsTextView.setMovementMethod(LinkMovementMethod.getInstance());
            bind.nowPlayingSongLyricsTextView.setText(spannableString);

            // Scroll to the highlighted line, but only if there is one
            if (highlightStart >= 0 && playerBottomSheetViewModel.getSyncLyricsState()) {
                bind.nowPlayingSongLyricsSrollView.smoothScrollTo(0, getScroll(highlightStart));
            }
        }
    }

    private int getScroll(int startIndex) {
        Layout layout = bind.nowPlayingSongLyricsTextView.getLayout();
        if (layout == null) return 0;

        int line = layout.getLineForOffset(startIndex);
        int lineTop = layout.getLineTop(line);
        int lineBottom = layout.getLineBottom(line);
        int lineCenter = (lineTop + lineBottom) / 2;

        int scrollViewHeight = bind.nowPlayingSongLyricsSrollView.getHeight();
        int scroll = lineCenter - scrollViewHeight / 2;

        return Math.max(scroll, 0);
    }
}