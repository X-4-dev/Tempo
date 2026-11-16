package com.cappielloantonio.tempo.ui.dialog;

import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import java.util.List;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.AppContainer;

import android.content.Context;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.model.GeneratorRow;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner;
import com.cappielloantonio.tempo.smartplaylist.GeneratorStore;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.cappielloantonio.tempo.smartplaylist.SmartListItem;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.adapter.SmartPlaylistAdapter;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;


/**
 * What a smart playlist row offers, on Library and on the full list (spec §10.3). A generator plays
 * (its queue, or a first generation), regenerates, saves its queue as a playlist, and is edited,
 * renamed or deleted; a Navidrome smart playlist only plays, shuffles and shows its rules.
 */
@OptIn(markerClass = UnstableApi.class)
public final class SmartPlaylistActions {
    private SmartPlaylistActions() {
    }

    /**
     * A playlist held down anywhere: a smart one opens its rules, view-only (§10.3), any other runs
     * {@code ordinary} (today's editor). Waits for the smart ids: Home's pinned playlists come from the
     * database without the read-only flag, so before they are known nothing would tell.
     */
    public static void onLongPress(Fragment host, Bundle bundle, Runnable ordinary) {
        Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
        SmartPlaylistRepository smart = SmartPlaylistRepository.get();
        smart.whenIdsKnown(() -> {
            if (!host.isAdded()) return;
            if (playlist != null && smart.isSmart(playlist)) openRules(host, playlist.getId());
            else ordinary.run();
        });
    }

    /** A tap: a generator plays, a Navidrome smart playlist opens its page. */
    public static void tap(Fragment host, SmartListItem item) {
        if (item instanceof SmartListItem.Gen) play(host, ((SmartListItem.Gen) item).getRow(), false);
        else open(host, ((SmartListItem.Server) item).getRow());
    }

    /** A long-press: a generator's builder, or a Navidrome smart playlist's rules, view-only. */
    public static void longPress(Fragment host, SmartListItem item) {
        if (item instanceof SmartListItem.Gen) editRules(host, ((SmartListItem.Gen) item).getRow().getId());
        else openRules(host, ((SmartListItem.Server) item).getRow().getId());
    }

    /** Its songs, on the playlist page. */
    public static void open(Fragment host, SmartPlaylistRow row) {
        Playlist playlist = new Playlist(row.getId());
        playlist.setName(row.getName());
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.PLAYLIST_OBJECT, playlist);
        NavigationUtil.navigate(host, R.id.playlistPageFragment, bundle);
    }

    /** A Navidrome smart playlist's rules in the builder, view-only. */
    public static void openRules(Fragment host, String id) {
        Bundle bundle = new Bundle();
        bundle.putString(Constants.SMART_PLAYLIST_ID, id);
        NavigationUtil.navigate(host, R.id.smartPlaylistBuilderFragment, bundle);
    }

    /** A generator's builder. */
    public static void editRules(Fragment host, long generatorId) {
        Bundle bundle = new Bundle();
        bundle.putLong(Constants.GENERATOR_ID, generatorId);
        NavigationUtil.navigate(host, R.id.smartPlaylistBuilderFragment, bundle);
    }

    /** A row's ⋮: its actions on an ActionSheet, headed by its name and summary (UI polish, 2026-10-28). */
    public static void showMenu(Fragment host, View anchor, SmartListItem item) {
        Context context = host.requireContext();
        Menu menu = ActionSheet.menu(context, R.menu.smart_playlist_row_menu);
        MenuItem.OnMenuItemClickListener onItem;
        String name;
        String summary;
        boolean generator = item instanceof SmartListItem.Gen;
        menu.findItem(R.id.smart_regenerate).setVisible(generator);
        menu.findItem(R.id.smart_save).setVisible(generator);
        menu.findItem(R.id.smart_edit_rules).setVisible(generator);
        menu.findItem(R.id.smart_view_rules).setVisible(!generator);
        menu.findItem(R.id.smart_rename).setVisible(generator);
        menu.findItem(R.id.smart_delete).setVisible(generator);

        if (generator) {
            SmartListItem.Gen gen = (SmartListItem.Gen) item;
            menu.findItem(R.id.smart_save).setEnabled(gen.getQueue() != null);
            name = gen.getRow().getName();
            summary = SmartPlaylistAdapter.summary(context, gen);
            onItem = menuItem -> {
                int id = menuItem.getItemId();
                if (id == R.id.smart_play) play(host, gen.getRow(), false);
                else if (id == R.id.smart_shuffle) play(host, gen.getRow(), true);
                else if (id == R.id.smart_regenerate) regenerate(host, gen);
                else if (id == R.id.smart_save) save(host, gen);
                else if (id == R.id.smart_edit_rules) editRules(host, gen.getRow().getId());
                else if (id == R.id.smart_rename) rename(host, gen.getRow());
                else if (id == R.id.smart_delete) delete(host, gen);
                return true;
            };
        } else {
            SmartPlaylistRow row = ((SmartListItem.Server) item).getRow();
            name = row.getName();
            summary = SmartPlaylistAdapter.summary(context, row);
            onItem = menuItem -> {
                int id = menuItem.getItemId();
                if (id == R.id.smart_play) playServer(host, row, false);
                else if (id == R.id.smart_shuffle) playServer(host, row, true);
                else if (id == R.id.smart_view_rules) openRules(host, row.getId());
                return true;
            };
        }
        ActionSheet.show(context, name, summary, ActionSheet.tile(R.drawable.ic_tune), menu, onItem);
    }

    // ---- Generators ----------------------------------------------------------------------------

    /** Its queue if it has one (a switch, no library read), else a first generation, then started. */
    private static void play(Fragment host, GeneratorRow row, boolean shuffle) {
        long id = row.getId();
        GeneratorRunner.get().later(runner -> runner.playOrGenerate(id, shuffle));
        PlayerHost.of(host).showMiniPlayer();
    }

    /** On the playing queue it asks first (§11.4); on any other it regenerates at once, never starting playback. */
    private static void regenerate(Fragment host, SmartListItem.Gen gen) {
        long id = gen.getRow().getId();
        QueueSummary queue = gen.getQueue();
        boolean playing = queue != null && queue.info.getId().equals(Preferences.getCurrentQueueId());
        if (!playing) {
            GeneratorRunner.get().later(runner -> runner.run(id, GeneratorRunner.Trigger.REGENERATE, false));
            return;
        }
        confirmReplace(host.requireContext(), () -> GeneratorRunner.get().later(runner -> runner.run(id, GeneratorRunner.Trigger.REGENERATE, true)));
    }

    /** "Replace the playing queue? Playback restarts at the first new song." */
    public static void confirmReplace(Context context, Runnable onReplace) {
        new MaterialAlertDialogBuilder(context)
                .setMessage(R.string.generator_replace_playing)
                .setPositiveButton(R.string.generator_replace, (dialog, which) -> onReplace.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Its queue as a playlist, suggesting "<name> <today>" (spec §8). */
    private static void save(Fragment host, SmartListItem.Gen gen) {
        QueueSummary queue = gen.getQueue();
        if (queue == null) return;
        androidx.fragment.app.FragmentActivity activity = host.requireActivity();
        boolean current = queue.info.getId().equals(Preferences.getCurrentQueueId());
        SaveQueueAsPlaylistDialog.show(activity, queue, current, PlayerHost.of(host).getMediaBrowserListenableFuture(),
                SmartLabels.savedPlaylistName(gen.getRow().getName(), System.currentTimeMillis()));
    }

    /** A new name for the generator, and for its queue unless that was renamed by hand. */
    private static void rename(Fragment host, GeneratorRow row) {
        View content = host.getLayoutInflater().inflate(R.layout.dialog_smart_value, null);
        EditText input = content.findViewById(R.id.chip_input);
        input.setText(row.getName());
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.smart_rename_title)
                .setView(content)
                .setPositiveButton(R.string.smart_menu_rename, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty() || name.equals(row.getName())) return;
                    GeneratorStore store = GeneratorStore.get();
                    long id = row.getId();
                    DatabaseWorker.write(() -> store.rename(id, name));
                    QueueSource source = new QueueSource(QueueSource.Type.GENERATOR, String.valueOf(row.getId()), name);
                    MediaManager.runInBackground(() -> MediaManager.getQueueManager().renameFromSource(source));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** "Delete “Tango”? Playlists you saved from it stay." Its queue goes with it (§10.1). */
    private static void delete(Fragment host, SmartListItem.Gen gen) {
        GeneratorRow row = gen.getRow();
        PlayerHost player = PlayerHost.of(host);
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(host.getString(R.string.generator_delete_title, row.getName()))
                .setPositiveButton(R.string.smart_menu_delete, (dialog, which) -> {
                    long id = row.getId();
                    // After any generation of it already in line, so none can make its queue afterwards
                    GeneratorRunner.get().later(runner -> {
                        QueueInfo queue = runner.delete(id);
                        if (queue != null) {
                            MediaManager.deleteQueue(player.getMediaBrowserListenableFuture(), queue.getId(),
                                    () -> player.setBottomSheetInPeek(false));
                        }
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- Navidrome smart playlists (view-only) -------------------------------------------------

    // The server's answer can come after the screen turned: not tied to the page, and what it needs
    // is taken at the tap (MediaManager hands a released browser's songs to the open activity's)
    private static void playServer(Fragment host, SmartPlaylistRow row, boolean shuffle) {
        MediaActions.Later later = MediaActions.later(host.requireActivity());
        QueueSource source = new QueueSource(QueueSource.Type.PLAYLIST, row.getId(), row.getName());
        LiveDataUtils.observeAnswer(AppContainer.get().playlists().getPlaylistSongs(row.getId()), read -> {
            // As any playlist played: through the minimum rating
            List<Child> songs = RatingRepository.withMinimum(read);
            if (songs.isEmpty()) return;
            if (shuffle) later.shuffle(songs, source);
            else later.play(songs, source);
        });
    }
}
