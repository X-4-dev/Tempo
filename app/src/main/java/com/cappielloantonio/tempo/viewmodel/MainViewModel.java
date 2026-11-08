package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.repository.SharePageLoader;
import com.cappielloantonio.tempo.repository.ShareSongs;
import com.cappielloantonio.tempo.repository.SystemRepository;
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.ServerAddressCheck;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public class MainViewModel extends AndroidViewModel {
    private static final String TAG = "MainViewModel";

    private final SystemRepository systemRepository;
    private final QueueRepository queueRepository;

    private final MutableLiveData<String> activeMusicFolderId =
            new MutableLiveData<>(Preferences.getActiveMusicFolderId());

    private final MutableLiveData<Integer> bottomCover = new MutableLiveData<>();

    private final MutableLiveData<ShareLinkAnswer> shareLinkAnswer = new MutableLiveData<>();

    // Tests answer in their own time, and keep their own clock
    ShareLoader shareLoader = SharePageLoader::load;
    LongSupplier clock = SystemClock::elapsedRealtime;

    // The Shares section's shares whose songs are on their way (openShare)
    private final Set<String> openingShares = new HashSet<>();

    public MainViewModel(@NonNull Application application) {
        this(application, AppContainer.get().system(), AppContainer.get().queues());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    MainViewModel(@NonNull Application application, SystemRepository systemRepository, QueueRepository queueRepository) {
        super(application);

        this.systemRepository = systemRepository;
        this.queueRepository = queueRepository;
    }

    /**
     * Signals that the active library changed. Preferences is a plain SharedPreferences read with
     * no observable, so without this a screen already on display has no way to learn it is showing
     * the wrong library.
     *
     * Observers should treat this as "look again" and read Preferences for the value. The emitted
     * id can be stale after a server switch, because the stored choice is keyed per server while
     * this lives as long as the activity.
     */
    @NonNull
    public LiveData<String> getActiveMusicFolderId() {
        return activeMusicFolderId;
    }

    public void setActiveMusicFolderId(String musicFolderId) {
        Preferences.setActiveMusicFolderId(musicFolderId);
        // Read back instead of posting the argument, so the sentinel that callers pass for every
        // library arrives here as the null that getActiveMusicFolderId reports for it.
        activeMusicFolderId.setValue(Preferences.getActiveMusicFolderId());
    }

    /**
     * How much of the screen's foot the bottom navigation and the mini-player cover now, in pixels,
     * so a page can end just above them (owner, 2026-10-22: a fixed allowance left a gap).
     */
    @NonNull
    public LiveData<Integer> getBottomCover() {
        return bottomCover;
    }

    public void setBottomCover(int pixels) {
        Integer current = bottomCover.getValue();
        if (current == null || current != pixels) bottomCover.setValue(pixels);
    }

    /**
     * A share link's load (SharePageLoader), or a Shares-section share's (openShare). It lives here,
     * not in the activity, so an answer that comes after a rotation reaches the new activity instead
     * of the destroyed one. Observers handle the answer and then call {@link #shareLinkHandled()}, so
     * it is handled once, and leave it alone when {@link #isStale} (the user went elsewhere while it
     * loaded).
     */
    @NonNull
    public LiveData<ShareLinkAnswer> getShareLinkAnswer() {
        return shareLinkAnswer;
    }

    public void openShareLink(@NonNull String shareId) {
        String login = currentLogin();
        shareLoader.load(shareId, share -> {
            // Logged out or onto another server meanwhile: the songs aren't this login's to play
            if (!login.equals(currentLogin())) return;
            shareLinkAnswer.setValue(new ShareLinkAnswer(share, clock.getAsLong()));
        });
    }

    /**
     * A share from the Shares section that lists albums (ShareSongs): their songs come with the
     * user's login, and reach the activity as a share link's answer does. A second tap on it while
     * it loads is ignored, so its queue isn't started twice.
     */
    public void openShare(@NonNull Share share) {
        String id = share.getId();
        if (id == null || share.getEntries() == null || !openingShares.add(id)) return;

        String login = currentLogin();
        ShareSongs.of(share.getEntries(), songs -> {
            openingShares.remove(id);
            // Logged out or onto another server meanwhile: the songs aren't this login's to play
            if (!login.equals(currentLogin())) return;
            Share opened = null;
            if (!songs.isEmpty()) {
                opened = new Share();
                opened.setId(id);
                opened.setDescription(share.getDescription());
                opened.setEntries(songs);
            }
            shareLinkAnswer.setValue(new ShareLinkAnswer(opened, clock.getAsLong()));
        });
    }

    public void shareLinkHandled() {
        shareLinkAnswer.setValue(null);
    }

    /**
     * An answer that waited longer than {@link #SHARE_LINK_ANSWER_KEPT_MS} for Tempo to be on display:
     * the user left before it loaded, and coming back later shouldn't replace what they now play. A
     * rotation re-creates the activity well within it.
     */
    public boolean isStale(@NonNull ShareLinkAnswer answer) {
        return clock.getAsLong() - answer.answeredAt > SHARE_LINK_ANSWER_KEPT_MS;
    }

    static final long SHARE_LINK_ANSWER_KEPT_MS = 15_000;

    private static String currentLogin() {
        return Preferences.getServerId() + "\n" + Preferences.getUser();
    }

    /** What a share link opened: the share, or null when it couldn't be opened. */
    public static final class ShareLinkAnswer {
        @Nullable
        public final Share share;
        // SystemClock.elapsedRealtime()
        final long answeredAt;

        ShareLinkAnswer(@Nullable Share share, long answeredAt) {
            this.share = share;
            this.answeredAt = answeredAt;
        }
    }

    interface ShareLoader {
        void load(String shareId, Consumer<Share> onDone);
    }

    /** Whether a queue is loaded, answered on the main thread (the read waits behind queued writes). */
    public void isQueueLoaded(java.util.function.Consumer<Boolean> onAnswer) {
        queueRepository.hasSongs(onAnswer);
    }

    // The login whose offline star changes were sent for this activity (a rotation re-creates it, not
    // this). Per login: changes wait for their own login (DATA-1), which may come back without a restart
    private String favoritesReplayedFor;

    /** Sends the login's star changes made offline, once per login while this activity lives: not again on a rotation. */
    public void replayQueuedFavoritesOnce() {
        String login = Preferences.getServerId() + "/" + Preferences.getUser();
        if (login.equals(favoritesReplayedFor)) return;
        favoritesReplayedFor = login;
        new com.cappielloantonio.tempo.repository.FavoriteRepository().replayQueued();
    }

    @NonNull
    public LiveData<SubsonicResponse> ping() {
        return systemRepository.ping();
    }

    /** Pings the local address through its own client, leaving the address in use alone. */
    public void probeLocalAddress(SystemRepository.PingAnswer answer) {
        systemRepository.probe(App.getSubsonicClientFor(Preferences.getLocalAddress()), ServerAddressCheck.PROBE_TIMEOUT_MS, answer);
    }

    @NonNull
    public LiveData<List<OpenSubsonicExtension>> getOpenSubsonicExtensions() {
        return systemRepository.getOpenSubsonicExtensions();
    }
}
