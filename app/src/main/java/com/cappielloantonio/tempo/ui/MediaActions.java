package com.cappielloantonio.tempo.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.ui.dialog.RatingDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.google.common.util.concurrent.ListenableFuture;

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

    private static ListenableFuture<MediaBrowser> browser(FragmentActivity activity) {
        return PlayerConnection.of(activity).browser();
    }

    // The mini player comes up once something is queued (the sheets' setBottomSheetInPeek)
    private static void peek(FragmentActivity activity) {
        if (activity instanceof MainActivity) ((MainActivity) activity).setBottomSheetInPeek(true);
    }

    // ---- The queue -------------------------------------------------------------------------------

    public static void playNext(@NonNull FragmentActivity activity, @NonNull Child song) {
        MediaManager.enqueue(browser(activity), song, true);
        peek(activity);
    }

    public static void playNext(@NonNull FragmentActivity activity, @NonNull List<Child> songs) {
        if (songs.isEmpty()) return;
        MediaManager.enqueue(browser(activity), songs, true);
        peek(activity);
    }

    public static void addToQueue(@NonNull FragmentActivity activity, @NonNull Child song) {
        MediaManager.enqueue(browser(activity), song, false);
        peek(activity);
    }

    public static void addToQueue(@NonNull FragmentActivity activity, @NonNull List<Child> songs) {
        if (songs.isEmpty()) return;
        MediaManager.enqueue(browser(activity), songs, false);
        peek(activity);
    }

    /**
     * Plays {@code songs} from the first, as a new queue from {@code source}. No songs (an album not
     * synced yet) does nothing: it replaced the queue playing with an empty one.
     */
    public static void play(@NonNull FragmentActivity activity, @NonNull List<Child> songs, @NonNull QueueSource source) {
        if (songs.isEmpty()) return;
        MediaManager.startQueue(browser(activity), songs, 0, source);
        peek(activity);
    }

    /** As {@link #play}, in a random order (a copy: the caller's list keeps its order). */
    public static void shuffle(@NonNull FragmentActivity activity, @NonNull List<Child> songs, @NonNull QueueSource source) {
        List<Child> shuffled = new ArrayList<>(songs);
        Collections.shuffle(shuffled);
        play(activity, shuffled, source);
    }

    /**
     * Plays {@code seed} at once and adds similar songs when they arrive. The toasts go through the
     * application: the sheet that asked is closed by then.
     */
    public static void instantMix(@NonNull FragmentActivity activity, @NonNull Child seed) {
        Context app = activity.getApplicationContext();
        Toast.makeText(app, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
        MediaManager.startInstantMix(browser(activity), seed, 20, () ->
                Toast.makeText(app, R.string.song_bottom_sheet_instant_mix_empty, Toast.LENGTH_SHORT).show());
        peek(activity);
    }

    /** The artist's mix: its first song at once, the rest as it comes. */
    public static void artistMix(@NonNull FragmentActivity activity, @NonNull ArtistID3 artist) {
        Context app = activity.getApplicationContext();
        Toast.makeText(app, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
        MediaManager.startArtistMix(browser(activity), artist, () -> peek(activity),
                () -> Toast.makeText(app, R.string.artist_error_retrieving_mix, Toast.LENGTH_SHORT).show());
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
        if (songs.isEmpty()) return;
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
