package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.net.ConnectivityManager;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.work.WorkInfo;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.LiveStatus;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.SyncStatusText;
import com.cappielloantonio.tempo.library.db.LibraryCounts;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SyncStateRow;
import com.cappielloantonio.tempo.library.sync.SyncConstraints;
import com.cappielloantonio.tempo.library.sync.SyncScheduler;
import com.cappielloantonio.tempo.ui.dialog.LibrarySyncDialog;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.NumberFormat;
import java.time.ZoneId;
import java.util.List;

/**
 * Settings › Local library (spec §11): the status line (running, waiting, last sync, why it failed),
 * Sync now (or "Sync now anyway" while a sync waits for its network), Sync on, the size (a tap
 * shows the library's counts), and deleting the local copy.
 */
public final class LocalLibrarySettings {
    private static final String STATUS = "local_library_status";
    private static final String SYNC_NOW = "local_library_sync_now";
    private static final String SIZE = "local_library_size";
    private static final String DELETE = "local_library_delete";

    private final PreferenceFragmentCompat fragment;
    @Nullable private List<WorkInfo> infos;
    @Nullable private Snapshot shown;
    private LiveStatus live = new LiveStatus(false, null, null);

    private static final class Snapshot {
        final SyncStateRow state;
        final LibraryCounts counts;

        Snapshot(SyncStateRow state, LibraryCounts counts) {
            this.state = state;
            this.counts = counts;
        }
    }

    public LocalLibrarySettings(PreferenceFragmentCompat fragment) {
        this.fragment = fragment;
    }

    /** Once per view: watches the sync job and wires the actions. */
    public void bind() {
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId == null || user == null) return;

        SyncScheduler.observe(fragment.requireContext(), serverId, user).observe(fragment.getViewLifecycleOwner(), workInfos -> {
            infos = workInfos;
            refresh();
        });

        Preference syncNow = fragment.findPreference(SYNC_NOW);
        if (syncNow != null) syncNow.setOnPreferenceClickListener(preference -> {
            if (isWaiting()) {
                syncNowAnyway();
            } else {
                LibrarySyncDialog.start(fragment.requireActivity(), () -> fragment.scrollToPreference(STATUS));
            }
            return true;
        });

        Preference size = fragment.findPreference(SIZE);
        if (size != null) {
            // The size needs no read of the library, so it shows at once rather than after one
            showSize(size);
            size.setOnPreferenceClickListener(preference -> {
                showDetails();
                return true;
            });
        }

        Preference delete = fragment.findPreference(DELETE);
        if (delete != null) delete.setOnPreferenceClickListener(preference -> {
            new MaterialAlertDialogBuilder(fragment.requireContext())
                    .setMessage(R.string.library_delete_confirm)
                    .setPositiveButton(R.string.library_delete, (dialog, which) -> {
                        LocalLibrary.get().delete(serverId, user);
                        // An empty library for the same login: the first sync starts again from the setup page
                        LocalLibrary.get().activate(serverId, user);
                        refresh();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return true;
        });
    }

    /** On every return to Settings: the line again. */
    public void onResume() {
        refresh();
    }

    /** Library details: artists, albums and songs once a full sync has finished, and the size. */
    private void showDetails() {
        Context context = fragment.requireContext();
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_library_details, null);
        ViewGroup rows = view.findViewById(R.id.library_details_rows);
        if (shown != null && shown.counts != null && shown.state != null && shown.state.getFullScanDone()) {
            NumberFormat numbers = NumberFormat.getIntegerInstance();
            addDetail(rows, R.string.library_details_artists, numbers.format(shown.counts.getArtists()));
            addDetail(rows, R.string.library_details_albums, numbers.format(shown.counts.getAlbums()));
            addDetail(rows, R.string.library_details_songs, numbers.format(shown.counts.getSongs()));
        }
        addDetail(rows, R.string.library_size, Formatter.formatShortFileSize(context, LocalLibrary.get().sizeBytes()));

        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.library_statistics)
                .setView(view)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void addDetail(ViewGroup rows, int label, String value) {
        View row = LayoutInflater.from(rows.getContext()).inflate(R.layout.item_library_detail, rows, false);
        ((TextView) row.findViewById(R.id.library_detail_label)).setText(label);
        ((TextView) row.findViewById(R.id.library_detail_value)).setText(value);
        rows.addView(row);
    }

    private boolean isWaiting() {
        return live.getWaitingSetting() != null && SyncConstraints.waitingFor(live.getWaitingSetting()) != null;
    }

    /** "Sync now anyway": on a metered network, says first what a full sync costs. */
    private void syncNowAnyway() {
        Context context = fragment.requireContext();
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        if (connectivity != null && connectivity.isActiveNetworkMetered()) {
            new MaterialAlertDialogBuilder(context)
                    .setMessage(R.string.library_metered_warning)
                    .setPositiveButton(R.string.library_sync_anyway, (dialog, which) -> SyncScheduler.enqueueAnyway(context))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else {
            SyncScheduler.enqueueAnyway(context);
        }
    }

    private void refresh() {
        LibraryDatabase db = LocalLibrary.get().database();
        if (db == null) {
            show(null);
            return;
        }
        LocalLibrary.get().read(() -> new Snapshot(db.syncDao().state(), db.browseDao().counts()), this::show, () -> show(null));
    }

    private void show(@Nullable Snapshot snapshot) {
        if (!fragment.isAdded()) return;
        Context context = fragment.requireContext();
        SyncStateRow state = snapshot != null ? snapshot.state : null;
        shown = snapshot;
        live = SyncStatusText.liveStatus(infos, state, Preferences.getLibrarySyncWaitingSetting());

        Preference status = fragment.findPreference(STATUS);
        if (status != null) {
            status.setSummary(SyncStatusText.describe(context, state, live, ZoneId.systemDefault(), Preferences.getServerVersion()));
        }
        Preference syncNow = fragment.findPreference(SYNC_NOW);
        if (syncNow != null) syncNow.setSummary(isWaiting() ? context.getString(R.string.library_sync_anyway) : null);
        Preference size = fragment.findPreference(SIZE);
        if (size != null) showSize(size);
    }

    private void showSize(Preference size) {
        Context context = fragment.requireContext();
        size.setSummary(context.getString(R.string.library_statistics_summary,
                Formatter.formatShortFileSize(context, LocalLibrary.get().sizeBytes())));
    }
}
