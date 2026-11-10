package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.model.LyricsCache;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteToggle;
import com.cappielloantonio.tempo.repository.LyricsRepository;
import com.cappielloantonio.tempo.repository.OpenRepository;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.LyricsList;
import com.cappielloantonio.tempo.subsonic.models.PlayQueue;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.OfflineLyrics;
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@OptIn(markerClass = UnstableApi.class)
public class PlayerBottomSheetViewModel extends AndroidViewModel {
    private final SongRepository songRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final QueueRepository queueRepository;
    private final FavoriteToggle favoriteToggle;
    private final OpenRepository openRepository;
    private final LyricsRepository lyricsRepository;
    private final MutableLiveData<String> lyricsLiveData = new MutableLiveData<>(null);
    private final MutableLiveData<LyricsList> lyricsListLiveData = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> lyricsCachedLiveData = new MutableLiveData<>(false);
    private final MutableLiveData<Child> liveMedia = new MutableLiveData<>(null);
    private final MutableLiveData<AlbumID3> liveAlbum = new MutableLiveData<>(null);
    private final MutableLiveData<ArtistID3> liveArtist = new MutableLiveData<>(null);
    private boolean lyricsSyncState = true;

    // B17: the song whose lyrics are shown, its saved copy, and whether the server has answered
    // with lyrics for it (which then win over the saved copy)
    private String lyricsSongId;
    // The song whose lyrics were last requested from the server. The controller asks again
    // whenever its view is rebuilt or the song's details arrive again; the song keeps its answer.
    private String lyricsFetchedFor;
    // Stops following the server's lyrics request on its way, if any
    private Runnable stopServerLyrics;
    // The player calls setLiveMedia/Album/Artist on every metadata change, which comes more than
    // once per track, and each call sent getSong, getAlbum and getArtist again. These hold what
    // was last asked for, so only a new track, album or artist asks the server.
    private String liveMediaKey;
    private String liveAlbumKey;
    private String liveArtistKey;
    private OfflineLyrics.Cached cachedLyrics;
    private boolean serverLyricsShown;
    private LiveData<LyricsCache> cachedLyricsSource;
    private final Observer<LyricsCache> cachedLyricsObserver = this::onCachedLyricsChanged;


    public PlayerBottomSheetViewModel(@NonNull Application application) {
        this(application, AppContainer.get().songs(), AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().queues(), AppContainer.get().favoriteToggle(), AppContainer.get().open(), AppContainer.get().lyrics());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    PlayerBottomSheetViewModel(@NonNull Application application, SongRepository songRepository, AlbumRepository albumRepository, ArtistRepository artistRepository, QueueRepository queueRepository, FavoriteToggle favoriteToggle, OpenRepository openRepository, LyricsRepository lyricsRepository) {
        super(application);

        this.songRepository = songRepository;
        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.queueRepository = queueRepository;
        this.favoriteToggle = favoriteToggle;
        this.openRepository = openRepository;
        this.lyricsRepository = lyricsRepository;
    }

    @NonNull
    public LiveData<List<Queue>> getQueueSong() {
        return queueRepository.getLiveQueue();
    }

    /** Every queue, pinned first, then the most recently used: the chip row and the Manage sheet. */
    @NonNull
    public LiveData<List<QueueSummary>> getQueues() {
        return queueRepository.getQueuesLive();
    }

    /** The current queue's id, following switches. */
    @NonNull
    public LiveData<String> getCurrentQueueId() {
        return QueueRepository.currentQueueIdLive();
    }

    public void setFavorite(@NonNull Context context, @Nullable Child media) {
        if (media == null) return;

        favoriteToggle.song(context, media);
    }

    @NonNull
    public LiveData<String> getLiveLyrics() {
        return lyricsLiveData;
    }

    @NonNull
    public LiveData<LyricsList> getLiveLyricsList() {
        return lyricsListLiveData;
    }

    /** Fetches the song's lyrics from the server; called once the song's details have loaded. */
    public void refreshMediaInfo(@Nullable Child media) {
        // Details that arrive after the song changed: the newer song's lyrics stay
        if (media == null || !Objects.equals(media.getId(), lyricsSongId)) return;
        // Once per track (Tempus f8cbdc6e). This view model follows the request, not a view, so a
        // rotation doesn't lose an answer on its way (Tempus 6d2cdd16).
        if (Objects.equals(media.getId(), lyricsFetchedFor)) return;
        lyricsFetchedFor = media.getId();

        if (OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable()) {
            followServerLyrics(openRepository.getLyricsBySongId(media.getId()), lyricsList -> onServerLyrics(media, null, lyricsList));
        } else {
            followServerLyrics(songRepository.getSongLyrics(media), lyrics -> onServerLyrics(media, lyrics, null));
        }
    }

    private <T> void followServerLyrics(LiveData<T> request, Observer<T> onAnswer) {
        stopFollowingServerLyrics();
        request.observeForever(onAnswer);
        stopServerLyrics = () -> request.removeObserver(onAnswer);
    }

    private void stopFollowingServerLyrics() {
        if (stopServerLyrics != null) stopServerLyrics.run();
        stopServerLyrics = null;
    }

    private void stopFollowingCachedLyrics() {
        if (cachedLyricsSource != null) cachedLyricsSource.removeObserver(cachedLyricsObserver);
        cachedLyricsSource = null;
    }

    @Override
    protected void onCleared() {
        stopFollowingServerLyrics();
        stopFollowingCachedLyrics();
        super.onCleared();
    }

    // Lyrics from the server replace the saved copy; an answer without lyrics (or a failed
    // request, which answers nothing) leaves the saved copy, if any, on screen. They are saved when
    // "Auto download lyrics" is on, and refresh a copy saved earlier, so it doesn't go stale.
    private void onServerLyrics(Child media, String lyrics, LyricsList lyricsList) {
        if (!Objects.equals(media.getId(), lyricsSongId)) return;

        boolean structured = OfflineLyrics.hasStructuredLyrics(lyricsList);
        if (!structured && !OfflineLyrics.hasText(lyrics)) return;

        serverLyricsShown = true;
        showLyrics(structured ? null : lyrics, structured ? lyricsList : null);

        if (Preferences.isAutoDownloadLyricsEnabled() || cachedLyrics != null) {
            saveLyrics(media.getId(), media.getArtist(), media.getTitle(), lyrics, lyricsList);
        }
    }

    // A new song: clear the previous song's lyrics and show this one's saved copy, if any,
    // straight away (also offline, where the song's details never load)
    private void startLyrics(String mediaId, boolean isMusic) {
        lyricsSongId = mediaId;
        lyricsFetchedFor = null;
        cachedLyrics = null;
        serverLyricsShown = false;
        showLyrics(null, null);
        lyricsCachedLiveData.postValue(false);

        stopFollowingServerLyrics();
        stopFollowingCachedLyrics();

        // Followed by this view model, which outlives the player's views (a rotation)
        if (isMusic && mediaId != null) {
            cachedLyricsSource = lyricsRepository.observeLyrics(mediaId);
            cachedLyricsSource.observeForever(cachedLyricsObserver);
        }
    }

    private void onCachedLyricsChanged(LyricsCache lyricsCache) {
        cachedLyrics = OfflineLyrics.fromCache(lyricsCache);
        lyricsCachedLiveData.postValue(cachedLyrics != null);

        if (cachedLyrics != null && !serverLyricsShown) {
            showLyrics(cachedLyrics.lyrics, cachedLyrics.lyricsList);
        }
    }

    private void showLyrics(String lyrics, LyricsList lyricsList) {
        lyricsListLiveData.postValue(lyricsList);
        lyricsLiveData.postValue(lyrics);
    }

    private boolean saveLyrics(String songId, String artist, String title, String lyrics, LyricsList lyricsList) {
        LyricsCache lyricsCache = songId != null ? OfflineLyrics.toCache(songId, artist, title, lyrics, lyricsList) : null;
        if (lyricsCache == null) return false;

        lyricsRepository.insert(lyricsCache);
        return true;
    }

    /**
     * Saves the lyrics on screen for offline use (the lyrics page's download button). False when
     * there are none to save.
     */
    public boolean downloadCurrentLyrics() {
        if (cachedLyrics != null && !serverLyricsShown) return true;

        Child media = liveMedia.getValue();
        boolean mediaIsCurrent = media != null && Objects.equals(media.getId(), lyricsSongId);
        return saveLyrics(lyricsSongId,
                mediaIsCurrent ? media.getArtist() : null,
                mediaIsCurrent ? media.getTitle() : null,
                lyricsLiveData.getValue(),
                lyricsListLiveData.getValue());
    }

    /** Whether the current song's lyrics are saved for offline use. */
    @NonNull
    public LiveData<Boolean> getLyricsCachedState() {
        return lyricsCachedLiveData;
    }

    @NonNull
    public LiveData<Child> getLiveMedia() {
        return liveMedia;
    }

    public void setLiveMedia(@Nullable String mediaType, @Nullable String mediaId) {
        if (!Objects.equals(mediaId, lyricsSongId)) {
            startLyrics(mediaId, Constants.MEDIA_TYPE_MUSIC.equals(mediaType));
        }

        String key = mediaType + ":" + mediaId;
        if (key.equals(liveMediaKey)) return;
        liveMediaKey = key;

        if (Constants.MEDIA_TYPE_MUSIC.equals(mediaType)) {
            LiveDataUtils.observeAnswer(songRepository.getSong(mediaId), song -> {
                if (key.equals(liveMediaKey)) liveMedia.postValue(song);
            });
        } else {
            // Not a song from the server: the last song's details must not stay on show
            liveMedia.postValue(null);
        }
    }

    @NonNull
    public LiveData<AlbumID3> getLiveAlbum() {
        return liveAlbum;
    }

    public void setLiveAlbum(@Nullable String mediaType, @Nullable String AlbumId) {
        String key = mediaType + ":" + AlbumId;
        if (key.equals(liveAlbumKey)) return;
        liveAlbumKey = key;

        if (Constants.MEDIA_TYPE_MUSIC.equals(mediaType)) {
            LiveDataUtils.observeAnswer(albumRepository.getAlbum(AlbumId), album -> {
                if (key.equals(liveAlbumKey)) liveAlbum.postValue(album);
            });
        } else {
            liveAlbum.postValue(null);
        }
    }

    @NonNull
    public LiveData<ArtistID3> getLiveArtist() {
        return liveArtist;
    }

    public void setLiveArtist(@Nullable String mediaType, @Nullable String ArtistId) {
        String key = mediaType + ":" + ArtistId;
        if (key.equals(liveArtistKey)) return;
        liveArtistKey = key;

        if (Constants.MEDIA_TYPE_MUSIC.equals(mediaType)) {
            LiveDataUtils.observeAnswer(artistRepository.getArtist(ArtistId), artist -> {
                if (key.equals(liveArtistKey)) liveArtist.postValue(artist);
            });
        } else {
            liveArtist.postValue(null);
        }
    }

    /**
     * Songs similar to {@code media}, from a new request on every call. One LiveData used to be
     * shared and emptied by each call, so every earlier tap's observer queued the next answer too.
     */
    @NonNull
    /** The song's Instant Mix from AudioMuse, to add after it (spec 2026-11-09 T3). */
    public void instantMix(@NonNull Child media, @NonNull com.cappielloantonio.tempo.sonic.SonicAnswer answer) {
        com.cappielloantonio.tempo.AppContainer.get().sonic().similarTracks(media.getId(), com.cappielloantonio.tempo.ui.MediaActions.INSTANT_MIX_SIZE, answer);
    }

    @NonNull
    public LiveData<PlayQueue> getPlayQueue() {
        return queueRepository.getPlayQueue();
    }

    /**
     * Saves the queue on the server, playing song first; false (nothing sent) without one.
     * {@code onSaved} hears whether the server stored it (v1 review NET-4).
     */
    public boolean savePlayQueue(@NonNull Consumer<Boolean> onSaved) {
        Child media = getLiveMedia().getValue();
        if (media == null) return false;

        // The queue is read off the main thread (code health DATA-2), then sent
        queueRepository.getMedia(queue -> {
            List<String> ids = queue.stream().map(Child::getId).collect(Collectors.toList());
            queueRepository.savePlayQueue(ids, media.getId(), 0, onSaved);
        });
        return true;
    }

    public void changeSyncLyricsState() {
        lyricsSyncState = !lyricsSyncState;
    }

    public boolean getSyncLyricsState() {
        return lyricsSyncState;
    }
}
