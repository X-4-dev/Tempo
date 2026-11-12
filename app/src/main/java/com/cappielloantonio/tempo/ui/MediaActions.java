package com.cappielloantonio.tempo.ui;

import com.cappielloantonio.tempo.AppContainer;
import com.cappielloantonio.tempo.sonic.BlendItem;
import com.cappielloantonio.tempo.sonic.BlendSide;
import com.cappielloantonio.tempo.sonic.BlendStore;
import com.cappielloantonio.tempo.sonic.SonicAnswer;
import com.cappielloantonio.tempo.sonic.SonicBlend;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil;
import com.cappielloantonio.tempo.sonic.SonicJourney;
import com.cappielloantonio.tempo.repository.RatingRepository;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.ui.dialog.RatingDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.google.common.util.concurrent.ListenableFuture;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What a sheet does with the songs it is about (code health UI-B3): queue them, play or shuffle them,
 * download or remove them, add them to a playlist, rate one, copy a link, start a mix. The five item
 * sheets each wrote these out themselves. Everything queued goes through the activity's one browser
 * ({@link PlayerConnection}), which outlives the sheet the tap came from, and the mini player then
 * shows (its peek), as each sheet did.
 */
@OptIn(markerClass = UnstableApi.class)
public final class MediaActions {
    private MediaActions() {
    }

    // An action can come after a wait (a sheet's songs read), when its activity has stopped: the
    // screen turned meanwhile. Asked of that activity, a browser would connect that nobody releases;
    // the started activity's is the one, or none with the app in the background (MediaManager then
    // connects one of its own for the command)
    @Nullable
    private static ListenableFuture<MediaBrowser> browser(FragmentActivity activity) {
        if (!activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return MediaManager.openActivityBrowser();
        return PlayerConnection.of(activity).browser();
    }

    // The mini player comes up once something is queued (the sheets' setBottomSheetInPeek)
    private static void peek(FragmentActivity activity) {
        PlayerHost.showMiniPlayerOf(activity);
    }

    // ---- After a wait --------------------------------------------------------------------------

    /** What an action needs after a wait, taken at the tap: see {@link Later}. */
    @NonNull
    public static Later later(@NonNull FragmentActivity activity) {
        return new Later(activity);
    }

    /**
     * An action that happens after a wait (songs read or fetched after the tap), maybe after the
     * screen turned. It holds the tapped activity only weakly, and not its browser either, which is
     * built on it: a wait mustn't keep a screen the user has rotated or left alive. The browser is
     * worked out when the songs come: the tapped activity's while it is started, else the started
     * one's (MediaManager.openActivityBrowser), else none with the app in the background, and then
     * MediaManager connects one of its own for the command: the action still happens.
     */
    public static final class Later {
        private final WeakReference<FragmentActivity> activity;
        private final Context app;

        private Later(@NonNull FragmentActivity activity) {
            this.activity = new WeakReference<>(activity);
            this.app = activity.getApplicationContext();
        }

        /** The application's context: for toasts and downloads, whatever became of the screen. */
        @NonNull
        public Context app() {
            return app;
        }

        /** The browser to send through now. */
        @Nullable
        public ListenableFuture<MediaBrowser> browser() {
            FragmentActivity tapped = activity.get();
            return tapped != null ? MediaActions.browser(tapped) : MediaManager.openActivityBrowser();
        }

        /** The tapped activity's mini player, unless it has gone (the new one shows its own once playing). */
        public void showMiniPlayer() {
            PlayerHost.showMiniPlayerOf(activity.get());
        }

        public void play(@NonNull List<Child> songs, @NonNull QueueSource source) {
            if (songs.isEmpty()) return;
            MediaManager.startQueue(browser(), songs, 0, source);
            showMiniPlayer();
        }

        public void shuffle(@NonNull List<Child> songs, @NonNull QueueSource source) {
            List<Child> shuffled = new ArrayList<>(songs);
            Collections.shuffle(shuffled);
            play(shuffled, source);
        }

        public void playNext(@NonNull List<Child> songs) {
            if (songs.isEmpty()) return;
            MediaManager.enqueue(browser(), songs, true);
            showMiniPlayer();
        }

        public void addToQueue(@NonNull List<Child> songs) {
            if (songs.isEmpty()) return;
            MediaManager.enqueue(browser(), songs, false);
            showMiniPlayer();
        }

        /** The playlist chooser, only on the tapped screen: after a rotation there is none to show it on. */
        public void addToPlaylist(@NonNull List<Child> songs) {
            FragmentActivity tapped = activity.get();
            if (tapped != null) MediaActions.addToPlaylist(tapped, songs);
        }
    }

    // ---- The queue -------------------------------------------------------------------------------

    public static void playNext(@NonNull FragmentActivity activity, @NonNull Child song) {
        MediaManager.enqueue(browser(activity), song, true);
        peek(activity);
    }

    public static void playNext(@NonNull FragmentActivity activity, @NonNull List<Child> songs) {
        later(activity).playNext(songs);
    }

    public static void addToQueue(@NonNull FragmentActivity activity, @NonNull Child song) {
        MediaManager.enqueue(browser(activity), song, false);
        peek(activity);
    }

    public static void addToQueue(@NonNull FragmentActivity activity, @NonNull List<Child> songs) {
        later(activity).addToQueue(songs);
    }

    /**
     * Plays {@code songs} from the first, as a new queue from {@code source}. No songs (an album not
     * synced yet) does nothing: it replaced the queue playing with an empty one.
     */
    public static void play(@NonNull FragmentActivity activity, @NonNull List<Child> songs, @NonNull QueueSource source) {
        later(activity).play(songs, source);
    }

    /** As {@link #play}, in a random order (a copy: the caller's list keeps its order). */
    public static void shuffle(@NonNull FragmentActivity activity, @NonNull List<Child> songs, @NonNull QueueSource source) {
        later(activity).shuffle(songs, source);
    }

    /**
     * The song's Instant Mix from AudioMuse: the seed and the songs like it, once AudioMuse answers;
     * nothing plays when it can't (spec 2026-11-09 T3). The toasts go through the application: the
     * sheet that asked is closed by then. The mini player comes up through the screen shown then.
     */
    public static void instantMix(@NonNull FragmentActivity activity, @NonNull Child seed) {
        Later later = later(activity);
        Context app = later.app();
        Toast.makeText(app, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
        MediaManager.startInstantMix(browser(activity), seed, INSTANT_MIX_SIZE, later::showMiniPlayer,
                () -> Toast.makeText(app, R.string.song_bottom_sheet_instant_mix_empty, Toast.LENGTH_SHORT).show(),
                () -> mixUnavailable(app));
    }

    /**
     * AudioMuse's journey from {@code from} to {@code to} (spec 2026-11-09 T9), played as a queue once
     * it answers; nothing plays when it can't. The toasts go through the application.
     */
    public static void journey(@NonNull FragmentActivity activity, @NonNull Child from, @NonNull Child to) {
        Later later = later(activity);
        Context app = later.app();
        String name = app.getString(R.string.queue_name_journey, from.getTitle(), to.getTitle());
        QueueSource source = new QueueSource(QueueSource.Type.SONIC_PATH, from.getId() + ">" + to.getId(), name);
        AppContainer.get().sonic().path(from, to, SonicJourney.SIZE, new SonicAnswer() {
            @Override
            public void onSongs(@NonNull List<Child> songs) {
                List<Child> path = RatingRepository.withMinimum(songs);
                if (path.isEmpty()) Toast.makeText(app, R.string.journey_empty, Toast.LENGTH_SHORT).show();
                else later.play(path, source);
            }

            @Override
            public void onUnavailable() {
                Toast.makeText(app, R.string.audiomuse_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ---- The blend (spec 2026-11-09 T5) -------------------------------------------------------

    /** Whether the blend's rows and its page's Make can show: AudioMuse's Song Alchemy, online (§5.4). */
    public static boolean blendAvailable() {
        return OpenSubsonicExtensionsUtil.isAudioMuseAlchemyAvailable() && !NetworkUtil.isOffline();
    }

    /** Whether Ask can show: either of AudioMuse's text engines, online (plan 5: never hidden for the LLM alone). */
    public static boolean askAvailable() {
        return OpenSubsonicExtensionsUtil.isAudioMuseTextAvailable() && !NetworkUtil.isOffline();
    }

    /**
     * When the Blend or Ask isn't offered for want of AudioMuse's Song Alchemy or text engines in the
     * list read at sign-in, reads the list again once (at most once a minute) and runs {@code onDone}
     * on the main thread.
     */
    public static void refreshSonicOffers(@NonNull Runnable onDone) {
        boolean missing = !OpenSubsonicExtensionsUtil.isAudioMuseAlchemyAvailable() || !OpenSubsonicExtensionsUtil.isAudioMuseTextAvailable();
        if (missing && !NetworkUtil.isOffline()) {
            AppContainer.get().system().refreshExtensions(onDone);
        }
    }

    /** A song as the blend keeps it. */
    @NonNull
    public static BlendItem blendItem(@NonNull Child song) {
        return new BlendItem(BlendItem.Kind.SONG, song.getId(), song.getTitle() != null ? song.getTitle() : song.getId(),
                song.getArtist(), song.getCoverArtId());
    }

    /** An artist as the blend keeps it. */
    @NonNull
    public static BlendItem blendItem(@NonNull ArtistID3 artist) {
        return new BlendItem(BlendItem.Kind.ARTIST, artist.getId(), artist.getName() != null ? artist.getName() : artist.getId(),
                null, artist.getCoverArtId());
    }

    /** Puts {@code item} on {@code side} of the blend and says what the blend holds, or that the side is full. */
    public static void addToBlend(@NonNull Context app, @NonNull BlendItem item, @NonNull BlendSide side) {
        if (!BlendStore.put(item, side)) {
            Toast.makeText(app, R.string.blend_side_full, Toast.LENGTH_SHORT).show();
            return;
        }
        SonicBlend blend = BlendStore.current();
        Toast.makeText(app, app.getString(R.string.blend_added, blend.getAdd().size(), blend.getSubtract().size()), Toast.LENGTH_SHORT).show();
    }

    /** Songs an Instant Mix asks AudioMuse for, from the song menu, Home, the player and the album menu. */
    public static final int INSTANT_MIX_SIZE = 20;

    /** Said when a mix's AudioMuse call couldn't be made or failed: nothing plays (O2). */
    public static void mixUnavailable(@NonNull Context app) {
        Toast.makeText(app, R.string.audiomuse_mix_unavailable, Toast.LENGTH_SHORT).show();
    }

    /**
     * The artist's mix: its first song at once, the rest as it comes. The songs arrive seconds later;
     * if the screen turned meanwhile they play through the new activity's browser
     * (MediaManager.withBrowser), which brings its own mini player up (MainActivity.peekWhilePlaying),
     * so the peek on this, the old activity, changes nothing seen.
     */
    public static void artistMix(@NonNull FragmentActivity activity, @NonNull ArtistID3 artist) {
        Later later = later(activity);
        Context app = later.app();
        Toast.makeText(app, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
        MediaManager.startArtistMix(browser(activity), artist, later::showMiniPlayer,
                () -> Toast.makeText(app, R.string.artist_error_retrieving_mix, Toast.LENGTH_SHORT).show(),
                () -> mixUnavailable(app));
    }

    // ---- Downloads -------------------------------------------------------------------------------

    public static void download(@NonNull Context context, @NonNull Child song) {
        DownloadUtil.getDownloadTracker(context).download(MappingUtil.mapDownload(song), new Download(song));
    }

    public static void download(@NonNull Context context, @NonNull List<Child> songs) {
        if (songs.isEmpty()) return;
        List<Download> downloads = songs.stream().map(Download::new).collect(Collectors.toList());
        DownloadUtil.getDownloadTracker(context).download(MappingUtil.mapDownloads(songs), downloads);
    }

    public static void removeDownloads(@NonNull Context context, @NonNull List<Child> songs) {
        DownloadUtil.getDownloadTracker(context).remove(songs.stream().map(Child::getId).collect(Collectors.toList()));
    }

    /** Whether any of {@code songs} is downloaded (a sheet offers Remove then). */
    public static boolean anyDownloaded(@NonNull Context context, @NonNull List<Child> songs) {
        return DownloadUtil.getDownloadTracker(context).isAnyDownloaded(songs.stream().map(Child::getId).collect(Collectors.toList()));
    }

    // ---- Dialogs and links -----------------------------------------------------------------------

    /** The playlist chooser for {@code songs} (passed as ids: a whole artist is too big for saved state). */
    public static void addToPlaylist(@NonNull FragmentActivity activity, @NonNull List<Child> songs) {
        // After a wait the activity may be gone (the screen turned): its chooser can't be shown then
        if (songs.isEmpty() || activity.isDestroyed() || activity.getSupportFragmentManager().isStateSaved()) return;
        PlaylistChooserDialog.open(activity.getSupportFragmentManager(), songs);
    }

    public static void rate(@NonNull FragmentActivity activity, @NonNull Child song) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.TRACK_OBJECT, song);
        RatingDialog dialog = new RatingDialog();
        dialog.setArguments(bundle);
        dialog.show(activity.getSupportFragmentManager(), null);
    }

    /** Puts {@code url} on the clipboard, labelled with the app's name. */
    public static void copyLink(@NonNull Context context, @NonNull String url) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), url));
    }
}
