package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.work.WorkInfo;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.SyncNowChoice;
import com.cappielloantonio.tempo.library.SyncNowOptions;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SyncStateRow;
import com.cappielloantonio.tempo.library.sync.SyncScheduler;
import com.cappielloantonio.tempo.repository.ScanRepository;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * "Sync now" (spec §6.3): Resume when a stopped Full Scan can carry on, Full Scan, and Quick Scan
 * once a Full Scan has finished. Navidrome not having scanned since the last sync makes Quick Scan
 * say so and Full Scan ask first.
 */
public class LibrarySyncDialog extends DialogFragment {
    private static final String RESUME = "resume";
    private static final String QUICK_ENABLED = "quick_enabled";
    private static final String QUICK_UP_TO_DATE = "quick_up_to_date";
    private static final String FULL_NEEDS_CONFIRM = "full_needs_confirm";

    /** One line of the choice: its name and what it does. */
    public static final class Item {
        public final String title;
        public final String summary;
        final Runnable action;
        final boolean enabled;

        Item(String title, String summary, boolean enabled, Runnable action) {
            this.title = title;
            this.summary = summary;
            this.enabled = enabled;
            this.action = action;
        }

        @NonNull
        @Override
        public String toString() {
            return title;
        }
    }

    public static LibrarySyncDialog newInstance(boolean resume, boolean quickEnabled, boolean quickUpToDate, boolean fullNeedsConfirm) {
        Bundle args = new Bundle();
        args.putBoolean(RESUME, resume);
        args.putBoolean(QUICK_ENABLED, quickEnabled);
        args.putBoolean(QUICK_UP_TO_DATE, quickUpToDate);
        args.putBoolean(FULL_NEEDS_CONFIRM, fullNeedsConfirm);
        LibrarySyncDialog dialog = new LibrarySyncDialog();
        dialog.setArguments(args);
        return dialog;
    }

    /**
     * Sync now: while a sync runs or waits, {@code onAlreadyRunning} (the status shows that one);
     * otherwise reads the sync state and Navidrome's last scan, then offers the choice.
     */
    public static void start(FragmentActivity activity, Runnable onAlreadyRunning) {
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId == null || user == null) return;

        LiveData<List<WorkInfo>> infos = SyncScheduler.observe(activity, serverId, user);
        infos.observe(activity, new Observer<List<WorkInfo>>() {
            @Override
            public void onChanged(List<WorkInfo> workInfos) {
                infos.removeObserver(this);
                if (isRunningOrWaiting(workInfos)) {
                    onAlreadyRunning.run();
                } else {
                    offer(activity, serverId, user);
                }
            }
        });
    }

    private static boolean isRunningOrWaiting(@Nullable List<WorkInfo> infos) {
        if (infos == null) return false;
        for (WorkInfo info : infos) {
            if (info.getState() == WorkInfo.State.RUNNING || info.getState() == WorkInfo.State.ENQUEUED) return true;
        }
        return false;
    }

    private static void offer(FragmentActivity activity, String serverId, String user) {
        LibraryDatabase db = LocalLibrary.get().databaseFor(serverId, user);
        if (db == null) return;
        LocalLibrary.get().read(() -> db.syncDao().state(), state ->
                new ScanRepository().getLastScan(
                        lastScan -> show(activity, state, lastScan),
                        () -> show(activity, state, null)),
                () -> show(activity, null, null));
    }

    private static void show(FragmentActivity activity, @Nullable SyncStateRow state, @Nullable String lastScan) {
        if (activity.isFinishing() || activity.getSupportFragmentManager().isStateSaved()) return;
        SyncNowOptions options = SyncNowChoice.options(state, lastScan);
        newInstance(options.getResume(), options.getQuickEnabled(), options.getQuickUpToDate(), options.getFullNeedsConfirm())
                .show(activity.getSupportFragmentManager(), "library_sync");
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Bundle args = requireArguments();
        Context context = requireContext();
        List<Item> items = new ArrayList<>();
        if (args.getBoolean(RESUME)) {
            items.add(new Item(getString(R.string.library_resume), getString(R.string.library_full_scan), true,
                    () -> enqueue("full", true)));
        }
        items.add(new Item(getString(R.string.library_full_scan), getString(R.string.library_full_scan_summary), true,
                () -> chooseFull(args.getBoolean(FULL_NEEDS_CONFIRM))));
        boolean quickEnabled = args.getBoolean(QUICK_ENABLED);
        items.add(new Item(getString(R.string.library_quick_scan),
                getString(quickEnabled ? R.string.library_quick_scan_summary : R.string.library_quick_needs_full), quickEnabled,
                () -> chooseQuick(args.getBoolean(QUICK_UP_TO_DATE))));

        ArrayAdapter<Item> adapter = new ArrayAdapter<Item>(context, android.R.layout.simple_list_item_2, android.R.id.text1, items) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                Item item = getItem(position);
                ((TextView) view.findViewById(android.R.id.text1)).setText(item.title);
                ((TextView) view.findViewById(android.R.id.text2)).setText(item.summary);
                view.setEnabled(item.enabled);
                return view;
            }

            @Override
            public boolean areAllItemsEnabled() {
                return false;
            }

            @Override
            public boolean isEnabled(int position) {
                return getItem(position).enabled;
            }
        };

        return new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.library_sync_now)
                .setAdapter(adapter, (dialog, which) -> items.get(which).action.run())
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }

    private void chooseFull(boolean confirm) {
        if (!confirm) {
            enqueue("full", false);
            return;
        }
        Context context = requireContext();
        new MaterialAlertDialogBuilder(context)
                .setMessage(R.string.library_full_scan_anyway)
                .setPositiveButton(R.string.library_full_scan, (dialog, which) -> SyncScheduler.enqueue(context, "full", false, false))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseQuick(boolean upToDate) {
        if (upToDate) {
            Toast.makeText(requireContext().getApplicationContext(), R.string.library_up_to_date, Toast.LENGTH_LONG).show();
            return;
        }
        enqueue("quick", false);
    }

    private void enqueue(String kind, boolean resume) {
        SyncScheduler.enqueue(requireContext(), kind, resume, false);
    }
}
