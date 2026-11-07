package com.cappielloantonio.tempo.util;

import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.repository.DownloadRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

@OptIn(markerClass = UnstableApi.class)
public class MappingUtil {
    private static final String TAG = "MappingUtil";

    /**
     * Where a stored queue row ended up in a mapped list, or -1 when it is not there.
     * mapMediaItems drops songs it cannot map, so a row's stored track order is not a
     * position in the list it returns.
     */
    public static int indexOfMediaId(List<MediaItem> items, String mediaId) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).mediaId.equals(mediaId)) return i;
        }

        return -1;
    }

    /** The songs of a stored queue the player can play now: offline, only the downloaded ones. */
    public static List<Child> playable(List<Child> songs) {
        return playable(songs, NetworkUtil.isOffline(), DownloadUtil.getDownloadTracker(App.getContext())::isDownloaded);
    }

    static List<Child> playable(List<Child> songs, boolean offline, Predicate<String> downloaded) {
        if (!offline) return songs;
        ArrayList<Child> kept = new ArrayList<>();
        for (Child song : songs) {
            if (downloaded.test(song.getId())) kept.add(song);
        }
        return kept;
    }

    public static List<MediaItem> mapMediaItems(List<Child> items) {
        ArrayList<MediaItem> mediaItems = new ArrayList<>();
        // Once per batch, not per song (code health PB-3b)
        int artworkSize = sessionArtworkSize();

        for (int i = 0; i < items.size(); i++) {
            Child item = items.get(i);
            try {
                mediaItems.add(mapMediaItem(item, artworkSize));
            } catch (Exception e) {
                // A single un-mappable saved song (e.g. a cached queue entry whose
                // Subsonic data lost fields after a server/library change) must not
                // abort the whole batch. This runs during play-queue restore in
                // MediaService.onCreate, so a thrown exception crashed the app on
                // launch. Skip the bad item and keep the rest. See issue #705.
                Log.e(TAG, "Skipping un-mappable song in queue restore: "
                        + (item != null ? item.getId() : "null"), e);
            }
        }

        return mediaItems;
    }

    /**
     * The largest cover the session asks for (notification, lock screen, Bluetooth): none shows it
     * bigger, and the "High" artwork setting meant the original, often several megabytes per song.
     */
    public static final int SESSION_ARTWORK_MAX = 600;

    /** The artwork setting's size, but no more than {@link #SESSION_ARTWORK_MAX}. */
    static int sessionArtworkSize() {
        int size = Preferences.getImageSize();
        return size <= 0 ? SESSION_ARTWORK_MAX : Math.min(size, SESSION_ARTWORK_MAX);
    }

    public static MediaItem mapMediaItem(Child media) {
        return mapMediaItem(media, sessionArtworkSize());
    }

    private static MediaItem mapMediaItem(Child media, int artworkSize) {
        Uri uri = getUri(media);
        // No credentials: any app connected to the session can read it (v1 review NET-1)
        Uri artworkUri = CoverUri.of(media.getCoverArtId(), artworkSize, true);

        Bundle bundle = new Bundle();
        bundle.putString("id", media.getId());
        bundle.putString("parentId", media.getParentId());
        bundle.putBoolean("isDir", media.isDir());
        bundle.putString("title", media.getTitle());
        bundle.putString("album", media.getAlbum());
        bundle.putString("artist", media.getArtist());
        bundle.putInt("track", media.getTrack() != null ? media.getTrack() : 0);
        bundle.putInt("year", media.getYear() != null ? media.getYear() : 0);
        bundle.putString("genre", media.getGenre());
        bundle.putString("coverArtId", media.getCoverArtId());
        bundle.putLong("size", media.getSize() != null ? media.getSize() : 0);
        bundle.putString("contentType", media.getContentType());
        bundle.putString("suffix", media.getSuffix());
        bundle.putString("transcodedContentType", media.getTranscodedContentType());
        bundle.putString("transcodedSuffix", media.getTranscodedSuffix());
        bundle.putInt("duration", media.getDuration() != null ? media.getDuration() : 0);
        bundle.putInt("bitrate", media.getBitrate() != null ? media.getBitrate() : 0);
        bundle.putInt("samplingRate", media.getSamplingRate() != null ? media.getSamplingRate() : 0);
        bundle.putInt("bitDepth", media.getBitDepth() != null ? media.getBitDepth() : 0);
        bundle.putString("path", media.getPath());
        bundle.putBoolean("isVideo", media.isVideo());
        bundle.putInt("userRating", media.getUserRating() != null ? media.getUserRating() : 0);
        bundle.putDouble("averageRating", media.getAverageRating() != null ? media.getAverageRating() : 0);
        bundle.putLong("playCount", media.getPlayCount() != null ? media.getPlayCount() : 0);
        bundle.putInt("discNumber", media.getDiscNumber() != null ? media.getDiscNumber() : 0);
        bundle.putLong("created", media.getCreated() != null ? media.getCreated().getTime() : 0);
        bundle.putLong("starred", media.getStarred() != null ? media.getStarred().getTime() : 0);
        bundle.putString("albumId", media.getAlbumId());
        bundle.putString("artistId", media.getArtistId());
        bundle.putString("type", Constants.MEDIA_TYPE_MUSIC);
        bundle.putLong("bookmarkPosition", media.getBookmarkPosition() != null ? media.getBookmarkPosition() : 0);
        bundle.putInt("originalWidth", media.getOriginalWidth() != null ? media.getOriginalWidth() : 0);
        bundle.putInt("originalHeight", media.getOriginalHeight() != null ? media.getOriginalHeight() : 0);
        bundle.putString("uri", uri.toString());

        return new MediaItem.Builder()
                .setMediaId(media.getId())
                .setMediaMetadata(
                        new MediaMetadata.Builder()
                                .setTitle(media.getTitle())
                                .setTrackNumber(media.getTrack() != null ? media.getTrack() : 0)
                                .setDiscNumber(media.getDiscNumber() != null ? media.getDiscNumber() : 0)
                                .setReleaseYear(media.getYear() != null ? media.getYear() : 0)
                                .setAlbumTitle(media.getAlbum())
                                .setArtist(media.getArtist())
                                .setArtworkUri(artworkUri)
                                .setExtras(bundle)
                                .setIsBrowsable(false)
                                .setIsPlayable(true)
                                .build()
                )
                .setRequestMetadata(
                        // The extras go once, with the metadata: nothing reads a second copy here,
                        // and each copy crossed the Binder for every song (PB-3b)
                        new MediaItem.RequestMetadata.Builder()
                                .setMediaUri(uri)
                                .build()
                )
                .setMimeType(MimeTypes.BASE_TYPE_AUDIO)
                .setUri(uri)
                .build();
    }

    public static List<MediaItem> mapDownloads(List<Child> items) {
        ArrayList<MediaItem> downloads = new ArrayList<>();

        for (int i = 0; i < items.size(); i++) {
            downloads.add(mapDownload(items.get(i)));
        }

        return downloads;
    }

    public static MediaItem mapDownload(Child media) {
        // Once: a download uri reads the song's download row, blocking
        Uri uri = Preferences.preferTranscodedDownload() ? MediaUrls.transcodedDownload(media.getId()) : MediaUrls.download(media.getId());

        return new MediaItem.Builder()
                .setMediaId(media.getId())
                .setMediaMetadata(
                        new MediaMetadata.Builder()
                                .setTitle(media.getTitle())
                                .setTrackNumber(media.getTrack() != null ? media.getTrack() : 0)
                                .setDiscNumber(media.getDiscNumber() != null ? media.getDiscNumber() : 0)
                                .setReleaseYear(media.getYear() != null ? media.getYear() : 0)
                                .setAlbumTitle(media.getAlbum())
                                .setArtist(media.getArtist())
                                .setIsBrowsable(false)
                                .setIsPlayable(true)
                                .build()
                )
                .setRequestMetadata(
                        new MediaItem.RequestMetadata.Builder()
                                .setMediaUri(uri)
                                .build()
                )
                .setMimeType(MimeTypes.BASE_TYPE_AUDIO)
                .setUri(uri)
                .build();
    }

    // Resolved to the download or the stream when the player opens it (SongUri, code health PB-4)
    private static Uri getUri(Child media) {
        return SongUri.of(media.getId());
    }
}
