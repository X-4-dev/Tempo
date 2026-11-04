package com.cappielloantonio.tempo.ui.activity;

import android.content.Intent;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.ShareLinks;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.function.Supplier;

/**
 * Share links (code health UI-D, out of MainActivity): a link opened in Tempo or sent to it from the
 * Share menu plays the share's songs, as does a share tapped in the Shares section.
 */
@UnstableApi
final class ShareLinkHandler {
    private final AppCompatActivity activity;
    private final Supplier<MainViewModel> mainViewModel;
    // The answers followed (observe), so a second observe follows the new view model's only
    @Nullable
    private androidx.lifecycle.LiveData<?> followed;
    private final Supplier<ListenableFuture<MediaBrowser>> browser;
    // The mini player comes up once a share plays
    private final Runnable showPlayer;

    ShareLinkHandler(@NonNull AppCompatActivity activity, @NonNull Supplier<MainViewModel> mainViewModel,
                     @NonNull Supplier<ListenableFuture<MediaBrowser>> browser, @NonNull Runnable showPlayer) {
        this.activity = activity;
        this.mainViewModel = mainViewModel;
        this.browser = browser;
        this.showPlayer = showPlayer;
    }

    /**
     * Follows the share link's answer, in the activity on display when it comes (a rotation while it
     * loads re-creates the activity), and only once started: the media browser is released while
     * stopped. Not when it waited long for that (MainViewModel.isStale).
     */
    void observe() {
        if (followed != null) followed.removeObservers(activity);
        MainViewModel model = mainViewModel.get();
        followed = model.getShareLinkAnswer();
        model.getShareLinkAnswer().observe(activity, answer -> {
            if (answer == null) return;
            model.shareLinkHandled();
            if (model.isStale(answer)) return;
            if (answer.share == null) {
                Toast.makeText(activity, R.string.share_link_not_found, Toast.LENGTH_SHORT).show();
                return;
            }
            // The answer's songs as they are: never sent back to a loader
            startQueue(answer.share);
        });
    }

    /** A share link (ShareLinks) the intent opens or sends; anything else is left alone. */
    void open(@Nullable Intent intent) {
        if (intent == null) return;
        String id;
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            id = ShareLinks.shareId(intent.getData().getPath());
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            id = ShareLinks.shareIdInText(intent.getStringExtra(Intent.EXTRA_TEXT));
            if (id == null) {
                Toast.makeText(activity, R.string.share_link_not_a_share, Toast.LENGTH_SHORT).show();
                return;
            }
        } else {
            return;
        }
        if (id == null) return;

        if (!SessionController.hasCredentials()) {
            Toast.makeText(activity, R.string.share_link_login, Toast.LENGTH_SHORT).show();
            return;
        }

        mainViewModel.get().openShareLink(id);
    }

    /** Plays a share from the Shares section (getShares) from its first song, as its own queue. */
    void play(@NonNull Share share) {
        if (share.getEntries() == null) return;
        // getShares lists an album share's albums, not their songs, and an album's id can't be
        // streamed: their songs come from the server, then play as a share link's answer does
        if (share.getEntries().stream().anyMatch(Child::isDir)) {
            mainViewModel.get().openShare(share);
            return;
        }
        startQueue(share);
    }

    private void startQueue(@NonNull Share share) {
        if (share.getEntries() == null || share.getEntries().isEmpty()) return;
        String name = share.getDescription() != null && !share.getDescription().trim().isEmpty()
                ? share.getDescription()
                : activity.getString(R.string.home_title_shares);
        MediaManager.startQueue(browser.get(), share.getEntries(), 0,
                new QueueSource(QueueSource.Type.SHARE, share.getId(), name));
        showPlayer.run();
    }
}
