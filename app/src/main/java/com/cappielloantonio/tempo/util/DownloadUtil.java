package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.net.Uri;

import androidx.media3.common.util.UnstableApi;
import androidx.media3.database.DatabaseProvider;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.datasource.cache.Cache;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.NoOpCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.media3.exoplayer.offline.DownloadManager;
import androidx.media3.exoplayer.offline.DownloadNotificationHelper;
import androidx.media3.exoplayer.scheduler.Requirements;

import com.cappielloantonio.tempo.service.DownloadChanges;
import com.cappielloantonio.tempo.service.DownloaderManager;
import com.cappielloantonio.tempo.service.ServerItemGone;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;

import java.io.File;
import java.util.concurrent.Executors;

@UnstableApi
public final class DownloadUtil {

    public static final String DOWNLOAD_NOTIFICATION_CHANNEL_ID = "download_channel";

    private static final String STREAMING_CACHE_CONTENT_DIRECTORY = "streaming_cache";
    private static final String DOWNLOAD_CONTENT_DIRECTORY = "downloads";

    private static DataSource.Factory upstreamDataSourceFactory;
    private static DataSource.Factory cacheDataSourceFactory;
    private static DataSource.Factory httpDataSourceFactory;
    private static DatabaseProvider databaseProvider;
    private static File streamingCacheDirectory;
    private static File downloadDirectory;
    private static Cache downloadCache;
    private static SimpleCache streamingCache;
    private static DownloadManager downloadManager;
    private static volatile DownloaderManager downloaderManager;
    private static DownloadNotificationHelper downloadNotificationHelper;

    public static boolean useExtensionRenderers() {
        return true;
    }

    public static RenderersFactory buildRenderersFactory(Context context, boolean preferExtensionRenderer) {
        @DefaultRenderersFactory.ExtensionRendererMode int extensionRendererMode =
                useExtensionRenderers()
                        ? (preferExtensionRenderer ? DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER : DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                        : DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF;

        return new DefaultRenderersFactory(context.getApplicationContext()).setExtensionRendererMode(extensionRendererMode);
    }

    public static synchronized DataSource.Factory getHttpDataSourceFactory() {
        if (httpDataSourceFactory == null) {
            // On the API's connection pool (SubsonicHttpClient.mediaClient), which follows redirects
            // from http to https as DefaultHttpDataSource was set to. The user agent is the one
            // HttpURLConnection sent: Navidrome tells players apart by it. A song the server no
            // longer has fails as gone (ServerItemGone), not as audio it can't parse.
            // Every server address opened on the address and credentials in use (MediaUrls.inUse,
            // NET-3): a download's, stored when it was queued, too. Under every cache, whose keys
            // are computed from the address as stored before this sees it
            httpDataSourceFactory = new ResolvingDataSource.Factory(new ServerItemGone.Factory(new OkHttpDataSource
                    .Factory(SubsonicHttpClient.getMediaClient())
                    .setUserAgent(System.getProperty("http.agent"))),
                    dataSpec -> {
                        Uri moved = MediaUrls.inUse(dataSpec.uri);
                        return moved == dataSpec.uri ? dataSpec : dataSpec.withUri(moved);
                    });
        }

        return httpDataSourceFactory;
    }

    // Downloads first, then the network. Built once: the media source factory asks for one per item.
    public static synchronized DataSource.Factory getUpstreamDataSourceFactory(Context context) {
        if (upstreamDataSourceFactory == null) {
            context = context.getApplicationContext();
            upstreamDataSourceFactory = SongUri.resolving(context,
                    buildReadOnlyCacheDataSource(getNetworkDataSourceFactory(context), getDownloadCache(context)));
        }

        return upstreamDataSourceFactory;
    }

    // Downloads first, then the streaming cache, then the network. Built once, like the one above.
    public static synchronized DataSource.Factory getCacheDataSourceFactory(Context context) {
        if (cacheDataSourceFactory == null) {
            context = context.getApplicationContext();

            CacheDataSource.Factory streamCacheFactory = new CacheDataSource.Factory()
                    .setCache(getStreamingCache(context))
                    .setCacheKeyFactory(new StreamingCacheKeyFactory())
                    .setUpstreamDataSourceFactory(getNetworkDataSourceFactory(context));

            ResolvingDataSource.Factory resolvingFactory = new ResolvingDataSource.Factory(
                    new StreamingCacheDataSource.Factory(streamCacheFactory),
                    dataSpec -> {
                        DataSpec.Builder builder = dataSpec.buildUpon();
                        builder.setFlags(dataSpec.flags & ~DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN);
                        return builder.build();
                    }
            );
            // The queue's tempo://song/ addresses become the download or the stream first (PB-4)
            cacheDataSourceFactory = SongUri.resolving(context, buildReadOnlyCacheDataSource(resolvingFactory, getDownloadCache(context)));
        }

        return cacheDataSourceFactory;
    }

    private static DataSource.Factory getNetworkDataSourceFactory(Context context) {
        return new DefaultDataSource.Factory(context, getHttpDataSourceFactory());
    }

    /**
     * Writes into the streaming cache the player reads, with the same keys, for the queue
     * pre-cache (QueuePreloader). A plain CacheDataSource, as CacheWriter needs, without the
     * download-cache and resolving layers of {@link #getCacheDataSourceFactory(Context)}.
     */
    public static synchronized CacheDataSource.Factory getStreamingCacheWriterFactory(Context context) {
        context = context.getApplicationContext();
        return new CacheDataSource.Factory()
                .setCache(getStreamingCache(context))
                .setCacheKeyFactory(new StreamingCacheKeyFactory())
                .setUpstreamDataSourceFactory(getNetworkDataSourceFactory(context));
    }

    public static synchronized DownloadNotificationHelper getDownloadNotificationHelper(Context context) {
        if (downloadNotificationHelper == null) {
            downloadNotificationHelper = new DownloadNotificationHelper(context, DOWNLOAD_NOTIFICATION_CHANNEL_ID);
        }

        return downloadNotificationHelper;
    }

    public static synchronized DownloadManager getDownloadManager(Context context) {
        ensureDownloadManagerInitialized(context);
        return downloadManager;
    }

    /** What a download waits for: any network, or an unmetered one with "Download only on Wi-Fi" (B18). */
    public static Requirements downloadRequirements() {
        return Preferences.isDownloadWifiOnly()
                ? new Requirements(Requirements.NETWORK_UNMETERED)
                : DownloadManager.DEFAULT_REQUIREMENTS;
    }

    /**
     * After the first frame (code health ST-2): on the io lane, the download cache (the storage
     * volumes, the cache's own files and its database: the slow part); then on the main thread the
     * manager itself, whose handlers run there and whose requirements (Wi-Fi only) must be set there
     * before its first downloads are weighed; then, once it has read its downloads, {@code startService}
     * only if one is still to do (queued, downloading, waiting for Wi-Fi or stopped). Last, on io, the
     * tracker's cursor over the downloads, and the streaming cache's folder when the cache is on, or
     * the first play would read it on the main thread (W5). Adding or removing a download starts the
     * service itself.
     * All of it was done on the main thread on every launch.
     */
    public static void startServiceIfPending(Context context, Runnable startService) {
        Context app = context.getApplicationContext();
        AppExecutors.io().execute(() -> {
            getDownloadCache(app);
            AppExecutors.main().execute(() -> {
                startIfPending(getDownloadManager(app), startService);
                AppExecutors.io().execute(() -> {
                    getDownloadTracker(app);
                    if (isStreamingCacheOn()) getStreamingCache(app);
                });
            });
        });
    }

    /** Runs {@code startService} once {@code manager} has read its downloads, if one is still to do. On the main thread. */
    @VisibleForTesting
    static void startIfPending(DownloadManager manager, Runnable startService) {
        // Its current downloads are those not completed and not failed
        whenInitialized(manager, () -> {
            if (!manager.getCurrentDownloads().isEmpty()) startService.run();
        });
    }

    // The manager reads its index on its own thread; its listeners are called on the main thread
    private static void whenInitialized(DownloadManager manager, Runnable then) {
        if (manager.isInitialized()) {
            then.run();
            return;
        }
        manager.addListener(new DownloadManager.Listener() {
            @Override
            public void onInitialized(@NonNull DownloadManager downloadManager) {
                downloadManager.removeListener(this);
                then.run();
            }
        });
    }

    /**
     * Whether the song is downloaded, for a row being drawn: from memory, never building the tracker,
     * which reads every download with a cursor (W5). Not marked until the tracker has been read on
     * the io lane at start-up, and {@link DownloadChanges} then redraws the marks on show.
     */
    public static boolean isDownloadedIfTracked(String songId) {
        DownloaderManager tracker = downloaderManager;
        return tracker != null && tracker.isDownloaded(songId);
    }

    /**
     * The tracker, built on first use. Once built it is handed out without the class lock, which the
     * io lane holds at start-up while it opens the caches (v1 review PB-8): the main thread's callers
     * (the pre-cache, a song's address, the song sheet) no longer wait for that.
     */
    public static DownloaderManager getDownloadTracker(Context context) {
        DownloaderManager tracker = downloaderManager;
        if (tracker != null) return tracker;
        synchronized (DownloadUtil.class) {
            ensureDownloadManagerInitialized(context);
            if (downloaderManager == null) {
                downloaderManager = new DownloaderManager(context, getHttpDataSourceFactory(), downloadManager);
                DownloadChanges.changed();
            }
            return downloaderManager;
        }
    }

    /**
     * The tracker if it has been built, else null, never building it: building it reads every
     * download and waits for the caches (PB-8). Built on the io lane at start-up, which then tells
     * {@link DownloadChanges}.
     */
    @Nullable
    public static DownloaderManager trackerIfBuilt() {
        return downloaderManager;
    }

    @VisibleForTesting
    static void setTrackerForTesting(@Nullable DownloaderManager tracker) {
        downloaderManager = tracker;
    }

    @VisibleForTesting
    static void resetForTesting() {
        downloaderManager = null;
        streamingCacheOn = null;
    }

    private static synchronized Cache getDownloadCache(Context context) {
        if (downloadCache == null) {
            File downloadContentDirectory = new File(getDownloadDirectory(context), DOWNLOAD_CONTENT_DIRECTORY);
            downloadCache = new SimpleCache(downloadContentDirectory, new NoOpCacheEvictor(), getDatabaseProvider(context));
        }

        return downloadCache;
    }

    // Whether the player reads through the streaming cache: read once per process, as the cache's
    // size is, so the player and the pre-cache agree until the next start (code health PB-5).
    // Without the class lock, which the io lane holds while it opens the caches (v1 review PB-8);
    // two first reads at once read the same setting
    private static volatile Boolean streamingCacheOn;

    public static boolean isStreamingCacheOn() {
        Boolean on = streamingCacheOn;
        if (on == null) {
            on = Preferences.getStreamingCacheSize() > 0;
            streamingCacheOn = on;
        }
        return on;
    }

    public static synchronized SimpleCache getStreamingCache(Context context) {
        if (streamingCache == null) {
            File streamingCacheDirectory = new File(getStreamingCacheDirectory(context), STREAMING_CACHE_CONTENT_DIRECTORY);

            streamingCache = new SimpleCache(
                    streamingCacheDirectory,
                    new LeastRecentlyUsedCacheEvictor(Preferences.getStreamingCacheSize() * 1024 * 1024),
                    getDatabaseProvider(context)
            );
        }

        return streamingCache;
    }

    // The manager alone: its tracker reads every download with a cursor, so it is made when first asked
    // for (getDownloadTracker), on the io lane at start-up (startServiceIfPending)
    private static synchronized void ensureDownloadManagerInitialized(Context context) {
        if (downloadManager == null) {
            downloadManager = new DownloadManager(
                    context,
                    getDatabaseProvider(context),
                    getDownloadCache(context),
                    getHttpDataSourceFactory(),
                    // A thread per parallel download (3), where 6 sat idle half the time
                    AppExecutors.downloads()
            );

            // B18: with "Download only on Wi-Fi", downloads wait for an unmetered network
            downloadManager.setRequirements(downloadRequirements());
        }
    }

    private static synchronized DatabaseProvider getDatabaseProvider(Context context) {
        if (databaseProvider == null) {
            databaseProvider = new StandaloneDatabaseProvider(context);
        }

        return databaseProvider;
    }

    private static synchronized File getStreamingCacheDirectory(Context context) {
        if (streamingCacheDirectory == null) {
            if (Preferences.getStreamingCacheStoragePreference() != 0 && context.getExternalFilesDirs(null).length < 2) {
                // No removable storage at all: back to the device's own, as before
                Preferences.setStreamingCacheStoragePreference(0);
            }
            streamingCacheDirectory = storageDirectory(context, Preferences.getStreamingCacheStoragePreference());
        }

        return streamingCacheDirectory;
    }

    /**
     * Switches downloads to {@code preference} (0: the phone, 1: the SD card). The songs downloaded so
     * far are removed. The download cache and its manager stay on the location they were opened on
     * until the app restarts, so new downloads wrote to the old place and were lost on the next start
     * (v1 review UTIL-2): downloads are held until then, and go to the new place. Switching back
     * before a restart lets them run again. Answers whether anything changed. On the main thread.
     */
    public static boolean switchDownloadStorage(Context context, int preference) {
        if (Preferences.getDownloadStoragePreference() == preference) return false;
        getDownloadTracker(context).removeAll();
        Preferences.setDownloadStoragePreference(preference);
        boolean sameFolder;
        synchronized (DownloadUtil.class) {
            // The folder the download cache was opened on (by the tracker above) is kept for the
            // process; a missing card falls back to the phone's, so folders are compared, not settings
            sameFolder = storageDirectory(context, preference).equals(getDownloadDirectory(context));
        }
        holdUntilRestart(getDownloadManager(context), sameFolder);
        return true;
    }

    /** Holds the downloads while the chosen folder isn't the one in use; lets them run when it is again. */
    @VisibleForTesting
    static void holdUntilRestart(DownloadManager manager, boolean sameFolder) {
        heldForSwitch = !sameFolder;
        if (sameFolder && !heldForTimeout) manager.resumeDownloads();
        else manager.pauseDownloads();
    }

    // Why the downloads are held, if they are: a location switch (until the restart) or Android 15's
    // daily limit for data-sync services (until the app is opened again). On the main thread.
    private static boolean heldForSwitch;
    private static boolean heldForTimeout;

    /**
     * Android 15 gives data-sync foreground services 6 hours a day, shared with the library sync.
     * When they are used up the download service must stop within seconds, or the app is killed
     * (v1 review PB-7, BUILD-1; Media3 1.5.1's DownloadService doesn't handle it): the downloads are
     * held until the app is opened again ({@link #resumeAfterTimeout}).
     */
    public static void holdForTimeout(DownloadManager manager) {
        heldForTimeout = true;
        manager.pauseDownloads();
    }

    /**
     * When the app is opened again after {@link #holdForTimeout}: the downloads run again (unless a
     * location switch still holds them) and {@code startService} is called. Answers whether they did.
     */
    public static boolean resumeAfterTimeout(DownloadManager manager, Runnable startService) {
        if (!heldForTimeout) return false;
        heldForTimeout = false;
        if (heldForSwitch) return false;
        manager.resumeDownloads();
        startService.run();
        return true;
    }

    /** As {@link #resumeAfterTimeout(DownloadManager, Runnable)}, only if the manager exists already. */
    public static void resumeAfterTimeout(Runnable startService) {
        DownloadManager manager;
        synchronized (DownloadUtil.class) {
            manager = downloadManager;
        }
        if (manager != null) resumeAfterTimeout(manager, startService);
    }

    /**
     * Puts a hold back after Media3's {@code DownloadService.onCreate}, which resumes the manager the
     * first time the service is made in a process. Without it a download started after a location
     * switch ran into the old folder and was lost on the next start (emulator, 2026-11-08), and one
     * after the daily limit ran on. On the main thread.
     */
    public static void keepHolds(DownloadManager manager) {
        if (heldForSwitch || heldForTimeout) manager.pauseDownloads();
    }

    @VisibleForTesting
    static void resetHoldsForTesting() {
        heldForSwitch = false;
        heldForTimeout = false;
    }

    private static synchronized File getDownloadDirectory(Context context) {
        if (downloadDirectory == null) {
            if (Preferences.getDownloadStoragePreference() != 0 && context.getExternalFilesDirs(null).length < 2) {
                // No removable storage at all: back to the device's own, as before
                Preferences.setDownloadStoragePreference(0);
            }
            downloadDirectory = storageDirectory(context, Preferences.getDownloadStoragePreference());
        }

        return downloadDirectory;
    }

    /**
     * The external files directory of {@code volume} (0: the device's own, 1: a removable card),
     * else the device's own, else internal storage. A card that is removed or not mounted is a null
     * entry, which was used as it was (the cache and downloads then went to a relative path), and
     * some ROMs (e.g. crDroid on Android 16) can't write to the default external files directory.
     * The setting is kept, so the card is used again once it is back.
     */
    private static File storageDirectory(Context context, int volume) {
        File[] dirs = context.getExternalFilesDirs(null);
        File dir = volume < dirs.length ? dirs[volume] : null;
        if ((dir == null || !dir.canWrite()) && dirs.length > 0) dir = dirs[0];
        if (dir == null || !dir.canWrite()) dir = context.getFilesDir();
        return dir;
    }

    private static CacheDataSource.Factory buildReadOnlyCacheDataSource(DataSource.Factory upstreamFactory, Cache cache) {
        return new CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setCacheWriteDataSinkFactory(null)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
    }

    public static synchronized long getStreamingCacheSize(Context context) {
        return getStreamingCache(context).getCacheSpace();
    }
}
