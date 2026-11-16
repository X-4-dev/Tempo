package com.cappielloantonio.tempo.service;

import com.cappielloantonio.tempo.AppContainer;

import static androidx.media3.common.util.Assertions.checkNotNull;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.Log;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.offline.Download;
import androidx.media3.exoplayer.offline.DownloadCursor;
import androidx.media3.exoplayer.offline.DownloadHelper;
import androidx.media3.exoplayer.offline.DownloadIndex;
import androidx.media3.exoplayer.offline.DownloadManager;
import androidx.media3.exoplayer.offline.DownloadRequest;
import androidx.media3.exoplayer.offline.DownloadService;

import com.cappielloantonio.tempo.repository.DownloadLyrics;
import com.cappielloantonio.tempo.repository.DownloadRepository;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.StreamPolicy;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@UnstableApi
public class DownloaderManager {
    private static final String TAG = "DownloaderManager";

    private final Context context;
    private final DataSource.Factory dataSourceFactory;
    private final DownloadIndex downloadIndex;

    // The downloads Media3 knows of, by song id. Read from the main thread, the queue thread
    // (mapping songs) and the download service's callbacks, so a concurrent map, made once: it was a
    // HashMap replaced by every new manager (code health PB-10)
    private static final Map<String, Download> downloads = new ConcurrentHashMap<>();

    public DownloaderManager(Context context, DataSource.Factory dataSourceFactory, DownloadManager downloadManager) {
        this.context = context.getApplicationContext();
        this.dataSourceFactory = dataSourceFactory;

        downloads.clear();
        downloadIndex = downloadManager.getDownloadIndex();

        loadDownloads();
    }

    private DownloadRequest buildDownloadRequest(MediaItem mediaItem) {
        return DownloadHelper
                .forMediaItem(
                        context,
                        mediaItem,
                        DownloadUtil.buildRenderersFactory(context, false),
                        dataSourceFactory)
                .getDownloadRequest(Util.getUtf8Bytes(checkNotNull(mediaItem.mediaId)))
                .copyWithId(mediaItem.mediaId);
    }

    /**
     * Whether the song's download has finished. Only a completed one: after a restart Media3's index
     * also lists the queued, running and stopped ones, which counted too, so offline a half-downloaded
     * song stayed on the player and its stream was retried (v1 review PB-3).
     */
    public boolean isDownloaded(String mediaId) {
        if (mediaId == null) return false;
        @Nullable Download download = downloads.get(mediaId);
        return download != null && download.state == Download.STATE_COMPLETED;
    }

    /**
     * Whether the song is downloaded or its download is still on its way (queued, running, stopped
     * by a requirement): for the starred sync, which shouldn't ask again for what Media3 already has.
     */
    public boolean isDownloadedOrPending(String mediaId) {
        if (mediaId == null) return false;
        @Nullable Download download = downloads.get(mediaId);
        if (download == null) return false;
        switch (download.state) {
            case Download.STATE_COMPLETED:
            case Download.STATE_QUEUED:
            case Download.STATE_DOWNLOADING:
            case Download.STATE_STOPPED:
            case Download.STATE_RESTARTING:
                return true;
            default:
                return false;
        }
    }

    public boolean isDownloaded(MediaItem mediaItem) {
        return isDownloaded(mediaItem.mediaId);
    }

    /** Whether any of the songs is downloaded; by id, so nothing is mapped (code health DATA-8, UI-3). */
    public boolean isAnyDownloaded(Collection<String> ids) {
        for (String id : ids) if (isDownloaded(id)) return true;
        return false;
    }

    public void download(MediaItem mediaItem, com.cappielloantonio.tempo.model.Download download) {
        StreamPolicy.applyTranscodedDownloadMetadata(download);

        download.setDownloadUri(mediaItem.requestMetadata.mediaUri.toString());

        DownloadRequest request = buildDownloadRequest(mediaItem);
        DownloadService.sendAddDownload(context, DownloaderService.class, request, false);
        // On its way from now, not only after a restart: the map was filled from Media3's index once
        // and then heard of finished downloads alone, so a song queued in this session was asked for
        // again by the next starred sync, which queues a running download afresh
        long now = System.currentTimeMillis();
        downloads.put(request.id, new Download(request, Download.STATE_QUEUED, now, now, C.LENGTH_UNSET,
                Download.STOP_REASON_NONE, Download.FAILURE_REASON_NONE));
        insertDatabase(download);
    }

    /**
     * A download changed state without finishing (running, stopped by a requirement, failed): kept,
     * so {@link #isDownloadedOrPending} is right about it, a failed one no longer counting as on its way.
     */
    public static void noteState(Download download) {
        if (download.state == Download.STATE_REMOVING) return;
        downloads.put(download.request.id, download);
    }

    public void download(List<MediaItem> mediaItems, List<com.cappielloantonio.tempo.model.Download> downloads) {
        for (int counter = 0; counter < mediaItems.size(); counter++) {
            download(mediaItems.get(counter), downloads.get(counter));
        }
    }

    /**
     * Removes the songs' downloads: the file, its row and the tracker's entry. By id: a download
     * request's id is its song's id (buildDownloadRequest), so the songs needn't be mapped to media
     * items first, as every Remove did (code health DATA-8, UI-3).
     */
    public void remove(Collection<String> ids) {
        for (String id : ids) {
            if (id == null) continue;
            DownloadService.sendRemoveDownload(context, DownloaderService.class, id, false);
            deleteDatabase(id);
            downloads.remove(id);
        }
        DownloadChanges.changed();
    }

    public void removeAll() {
        DownloadService.sendRemoveAllDownloads(context, DownloaderService.class, false);
        deleteAllDatabase();
        // Media3 removes each download's content from the download cache. The folder sweep that
        // followed walked the whole volume and also wiped the streaming cache, on the main thread
        // (v1 review UTIL-1)

        // Forgotten at once: removed songs stayed "downloaded" until each onDownloadRemoved arrived (PB-3)
        downloads.clear();
        DownloadChanges.changed();
    }

    private void loadDownloads() {
        try (DownloadCursor loadedDownloads = downloadIndex.getDownloads()) {
            while (loadedDownloads.moveToNext()) {
                Download download = loadedDownloads.getDownload();
                downloads.put(download.request.id, download);
            }
        } catch (IOException e) {
            Log.w(TAG, "Failed to query downloads", e);
        }
    }

    public static String getDownloadNotificationMessage(String id) {
        com.cappielloantonio.tempo.model.Download download = getDownloadRepository().getDownload(id);
        return download != null ? download.getTitle() : null;
    }

    public static void updateRequestDownload(Download download) {
        updateDatabase(download.request.id);
        downloads.put(download.request.id, download);
        DownloadChanges.changed();

        com.cappielloantonio.tempo.model.Download row = getDownloadRepository().getDownload(download.request.id);
        if (row != null) DownloadLyrics.save(row.getId(), row.getArtist(), row.getTitle());
    }

    public static void removeRequestDownload(Download download) {
        deleteDatabase(download.request.id);
        downloads.remove(download.request.id);
        DownloadChanges.changed();
    }

    private static DownloadRepository getDownloadRepository() {
        return AppContainer.get().downloads();
    }

    private static void insertDatabase(com.cappielloantonio.tempo.model.Download download) {
        getDownloadRepository().insert(download);
    }

    private static void deleteDatabase(String id) {
        getDownloadRepository().delete(id);
    }

    private static void deleteAllDatabase() {
        getDownloadRepository().deleteAll();
    }

    private static void updateDatabase(String id) {
        getDownloadRepository().update(id);
    }
}