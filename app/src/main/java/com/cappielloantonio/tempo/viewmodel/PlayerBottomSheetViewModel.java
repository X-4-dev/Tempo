package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.interfaces.StarCallback;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.model.LyricsCache;
import com.cappielloantonio.tempo.model.Queue;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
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
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.OfflineLyrics;
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@OptIn(markerClass = UnstableApi.class)
public class PlayerBottomSheetViewModel extends AndroidViewModel {
    private static final String TAG = "PlayerBottomSheetViewModel";

    private final SongRepository songRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final QueueRepository queueRepository;
    private final FavoriteRepository favoriteRepository;
    private final OpenRepository openRepository;
    private final LyricsRepository lyricsRepository;
    private final MutableLiveData<String> lyricsLiveData = new MutableLiveData<>(null);
    private final MutableLiveData<LyricsList> lyricsListLiveData = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> lyricsCachedLiveData = new MutableLiveData<>(false);
    private final MutableLiveData<String> descriptionLiveData = new MutableLiveData<>(null);
    private final MutableLiveData<Child> liveMedia = new MutableLiveData<>(null);
    private final MutableLiveData<AlbumID3> liveAlbum = new MutableLiveData<>(null);
    private final MutableLiveData<ArtistID3> liveArtist = new MutableLiveData<>(null);
    private final MutableLiveData<List<Child>> instantMix = new MutableLiveData<>(null);
    private boolean lyricsSyncState = true;

    // B17: the song whose lyrics are shown, its saved copy, and whether the server has answered
    // with lyrics for it (which then win over the saved copy)
    private String lyricsSongId;
    // The song whose lyrics were last requested from the server. The controller asks again
    // whenever its view is rebuilt or the song's details arrive again; the song keeps its answer.
    private String lyricsFetchedFor;
    // That request. The controller passes the activity as its owner, and this view model outlives
    // it on rotation, so the request's observer can go with the old activity before it answers.
    private LiveData<?> serverLyricsRequest;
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
        super(application);

        songRepository = new SongRepository();
        albumRepository = new AlbumRepository();
        artistRepository = new ArtistRepository();
        queueRepository = new QueueRepository();
        favoriteRepository = new FavoriteRepository();
        openRepository = new OpenRepository();
        lyricsRepository = new LyricsRepository();
    }

    public LiveData<List<Queue>> getQueueSong() {
        return queueRepository.getLiveQueue();
    }

    public void setFavorite(Context context, Child media) {
        if (media != null) {
            if (FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, media.getId(), media.getStarred() != null)) {
                if (NetworkUtil.isOffline()) {
                    removeFavoriteOffline(media);
                } else {
                    removeFavoriteOnline(media);
                }
            } else {
                if (NetworkUtil.isOffline()) {
                    setFavoriteOffline(media);
                } else {
                    setFavoriteOnline(context, media);
                }
            }
        }
    }

    private void removeFavoriteOffline(Child media) {
        favoriteRepository.starLater(media.getId(), null, null, false);
        media.setStarred(null);
    }

    private void removeFavoriteOnline(Child media) {
        favoriteRepository.unstar(media.getId(), null, null, new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(media.getId(), null, null, false);
            }
        });

        media.setStarred(null);
    }

    private void setFavoriteOffline(Child media) {
        favoriteRepository.starLater(media.getId(), null, null, true);
        media.setStarred(new Date());
    }

    private void setFavoriteOnline(Context context, Child media) {
        favoriteRepository.star(media.getId(), null, null, new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(media.getId(), null, null, true);
            }
        });

        media.setStarred(new Date());

        if (Preferences.isStarredSyncEnabled()) {
            DownloadUtil.getDownloadTracker(context).download(
                    MappingUtil.mapDownload(media),
                    new Download(media)
            );
        }
    }

    public LiveData<String> getLiveLyrics() {
        return lyricsLiveData;
    }

    public LiveData<LyricsList> getLiveLyricsList() {
        return lyricsListLiveData;
    }

    /** Fetches the song's lyrics from the server; called once the song's details have loaded. */
    public void refreshMediaInfo(LifecycleOwner owner, Child media) {
        // Details that arrive after the song changed: the newer song's lyrics stay
        if (media == null || !Objects.equals(media.getId(), lyricsSongId)) return;
        // Once per track (Tempus f8cbdc6e), but only while the owner that asked is alive, which is
        // while its observer is still on the request (Tempus 6d2cdd16): after a rotation that
        // observer went with the old activity, and an answer still on its way would be lost.
        if (Objects.equals(media.getId(), lyricsFetchedFor)
                && serverLyricsRequest != null && serverLyricsRequest.hasObservers()) return;
        lyricsFetchedFor = media.getId();

        if (OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable()) {
            LiveData<LyricsList> request = openRepository.getLyricsBySongId(media.getId());
            serverLyricsRequest = request;
            request.observe(owner, lyricsList -> onServerLyrics(media, null, lyricsList));
        } else {
            LiveData<String> request = songRepository.getSongLyrics(media);
            serverLyricsRequest = request;
            request.observe(owner, lyrics -> onServerLyrics(media, lyrics, null));
        }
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
    private void startLyrics(LifecycleOwner owner, String mediaId, boolean isMusic) {
        lyricsSongId = mediaId;
        lyricsFetchedFor = null;
        cachedLyrics = null;
        serverLyricsShown = false;
        showLyrics(null, null);
        lyricsCachedLiveData.postValue(false);

        if (cachedLyricsSource != null) {
            cachedLyricsSource.removeObserver(cachedLyricsObserver);
            cachedLyricsSource = null;
        }

        if (isMusic && mediaId != null && owner != null) {
            cachedLyricsSource = lyricsRepository.observeLyrics(mediaId);
            cachedLyricsSource.observe(owner, cachedLyricsObserver);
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
    public LiveData<Boolean> getLyricsCachedState() {
        return lyricsCachedLiveData;
    }

    public LiveData<Child> getLiveMedia() {
        return liveMedia;
    }

    public void setLiveMedia(LifecycleOwner owner, String mediaType, String mediaId) {
        if (!Objects.equals(mediaId, lyricsSongId)) {
            startLyrics(owner, mediaId, Constants.MEDIA_TYPE_MUSIC.equals(mediaType));
        } else if (cachedLyricsSource != null && !cachedLyricsSource.hasObservers() && owner != null) {
            // Same song, new player view (e.g. after a rotation): keep following its saved copy
            cachedLyricsSource.observe(owner, cachedLyricsObserver);
        }

        String key = mediaType + ":" + mediaId;
        if (key.equals(liveMediaKey)) return;
        liveMediaKey = key;

        if (mediaType != null) {
            switch (mediaType) {
                case Constants.MEDIA_TYPE_MUSIC:
                    LiveDataUtils.observeAnswer(songRepository.getSong(mediaId), song -> {
                        if (key.equals(liveMediaKey)) liveMedia.postValue(song);
                    });
                    descriptionLiveData.postValue(null);
                    break;
                case Constants.MEDIA_TYPE_PODCAST:
                    liveMedia.postValue(null);
                    break;
            }
        }
    }

    public LiveData<AlbumID3> getLiveAlbum() {
        return liveAlbum;
    }

    public void setLiveAlbum(LifecycleOwner owner, String mediaType, String AlbumId) {
        String key = mediaType + ":" + AlbumId;
        if (key.equals(liveAlbumKey)) return;
        liveAlbumKey = key;

        if (mediaType != null) {
            switch (mediaType) {
                case Constants.MEDIA_TYPE_MUSIC:
                    LiveDataUtils.observeAnswer(albumRepository.getAlbum(AlbumId), album -> {
                        if (key.equals(liveAlbumKey)) liveAlbum.postValue(album);
                    });
                    break;
                case Constants.MEDIA_TYPE_PODCAST:
                    liveAlbum.postValue(null);
                    break;
            }
        }
    }

    public LiveData<ArtistID3> getLiveArtist() {
        return liveArtist;
    }

    public void setLiveArtist(LifecycleOwner owner, String mediaType, String ArtistId) {
        String key = mediaType + ":" + ArtistId;
        if (key.equals(liveArtistKey)) return;
        liveArtistKey = key;

        if (mediaType != null) {
            switch (mediaType) {
                case Constants.MEDIA_TYPE_MUSIC:
                    LiveDataUtils.observeAnswer(artistRepository.getArtist(ArtistId), artist -> {
                        if (key.equals(liveArtistKey)) liveArtist.postValue(artist);
                    });
                    break;
                case Constants.MEDIA_TYPE_PODCAST:
                    liveArtist.postValue(null);
                    break;
            }
        }
    }

    public void setLiveDescription(String description) {
        descriptionLiveData.postValue(description);
    }

    public LiveData<String> getLiveDescription() {
        return descriptionLiveData;
    }

    public LiveData<List<Child>> getMediaInstantMix(LifecycleOwner owner, Child media) {
        instantMix.setValue(Collections.emptyList());

        songRepository.getInstantMix(media.getId(), 20).observe(owner, instantMix::postValue);

        return instantMix;
    }

    public LiveData<PlayQueue> getPlayQueue() {
        return queueRepository.getPlayQueue();
    }

    public boolean savePlayQueue() {
        Child media = getLiveMedia().getValue();
        List<Child> queue = queueRepository.getMedia();
        List<String> ids = queue.stream().map(Child::getId).collect(Collectors.toList());

        if (media != null) {
            queueRepository.savePlayQueue(ids, media.getId(), 0);
            return true;
        }

        return false;
    }

    public void changeSyncLyricsState() {
        lyricsSyncState = !lyricsSyncState;
    }

    public boolean getSyncLyricsState() {
        return lyricsSyncState;
    }
}
