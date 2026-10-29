package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.repository.SharePageLoader;
import com.cappielloantonio.tempo.repository.SystemRepository;
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.ServerAddressCheck;

import java.util.List;
import java.util.function.Consumer;

public class MainViewModel extends AndroidViewModel {
    private static final String TAG = "SearchViewModel";

    private final SystemRepository systemRepository;

    private final MutableLiveData<String> activeMusicFolderId =
            new MutableLiveData<>(Preferences.getActiveMusicFolderId());

    private final MutableLiveData<Integer> bottomCover = new MutableLiveData<>();

    private final MutableLiveData<ShareLinkAnswer> shareLinkAnswer = new MutableLiveData<>();

    // Tests answer in their own time
    ShareLoader shareLoader = SharePageLoader::load;

    public MainViewModel(@NonNull Application application) {
        super(application);

        systemRepository = new SystemRepository();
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
    public LiveData<Integer> getBottomCover() {
        return bottomCover;
    }

    public void setBottomCover(int pixels) {
        Integer current = bottomCover.getValue();
        if (current == null || current != pixels) bottomCover.setValue(pixels);
    }

    /**
     * A share link's load (SharePageLoader). It lives here, not in the activity, so an answer that
     * comes after a rotation reaches the new activity instead of the destroyed one. Observers handle
     * the answer and then call {@link #shareLinkHandled()}, so it is handled once.
     */
    public LiveData<ShareLinkAnswer> getShareLinkAnswer() {
        return shareLinkAnswer;
    }

    public void openShareLink(@NonNull String shareId) {
        shareLoader.load(shareId, share -> shareLinkAnswer.setValue(new ShareLinkAnswer(share)));
    }

    public void shareLinkHandled() {
        shareLinkAnswer.setValue(null);
    }

    /** What a share link opened: the share, or null when it couldn't be opened. */
    public static final class ShareLinkAnswer {
        @Nullable
        public final Share share;

        ShareLinkAnswer(@Nullable Share share) {
            this.share = share;
        }
    }

    interface ShareLoader {
        void load(String shareId, Consumer<Share> onDone);
    }

    public boolean isQueueLoaded() {
        QueueRepository queueRepository = new QueueRepository();
        return queueRepository.count() != 0;
    }

    public LiveData<SubsonicResponse> ping() {
        return systemRepository.ping();
    }

    /** Pings the local address through its own client, leaving the address in use alone. */
    public void probeLocalAddress(SystemRepository.PingAnswer answer) {
        systemRepository.probe(App.getSubsonicClientFor(Preferences.getLocalAddress()), ServerAddressCheck.PROBE_TIMEOUT_MS, answer);
    }

    public LiveData<List<OpenSubsonicExtension>> getOpenSubsonicExtensions() {
        return systemRepository.getOpenSubsonicExtensions();
    }
}
