package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.net.ConnectivityManager;
import android.text.format.Formatter;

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
import com.cappielloantonio.tempo.repository.ScanRepository;
import com.cappielloantonio.tempo.ui.dialog.LibrarySyncDialog;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.ZoneId;
import java.util.List;

/**
 * Settings › Local library (spec §11): the status line (running, waiting, last sync, why it failed),
 * Sync now (or "Sync now anyway" while a sync waits for its network), Sync on, the size, and
 * deleting the local copy.
 */
public final class LocalLibrarySettings {
    private static final String STATUS = "local_library_status";
    private static final String SYNC_NOW = "local_library_sync_now";
    private static final String SIZE = "local_library_size";
    private static final String DELETE = "local_library_delete";

    private final PreferenceFragmentCompat fragment;
    @Nullable private List<WorkInfo> infos;
    @Nullable private String lastScanNow;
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

    /** On every return to Settings: whether Navidrome has scanned since, and the line again. */
    public void onResume() {
        refresh();
        new ScanRepository().getLastScan(lastScan -> {
            lastScanNow = lastScan;
            refresh();
        }, () -> {
        });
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
        live = SyncStatusText.liveStatus(infos, state, Preferences.getLibrarySyncWaitingSetting());
        boolean scannedSince = lastScanNow != null && state != null && state.getFullScanDone() && !lastScanNow.equals(state.getLastSuccessLastScan());

        Preference status = fragment.findPreference(STATUS);
        if (status != null) {
            status.setSummary(SyncStatusText.describe(context, state, live, scannedSince,
                    snapshot != null ? snapshot.counts : null, ZoneId.systemDefault(), Preferences.getServerVersion()));
        }
        Preference syncNow = fragment.findPreference(SYNC_NOW);
        if (syncNow != null) syncNow.setSummary(isWaiting() ? context.getString(R.string.library_sync_anyway) : null);
        Preference size = fragment.findPreference(SIZE);
        if (size != null) size.setSummary(Formatter.formatShortFileSize(context, LocalLibrary.get().sizeBytes()));
    }
}
