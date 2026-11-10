package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.work.WorkInfo;
import androidx.lifecycle.ViewModelProvider;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.SyncNowChoice;
import com.cappielloantonio.tempo.navidrome.ScanState;
import com.cappielloantonio.tempo.library.SyncNowOptions;
import com.cappielloantonio.tempo.library.SyncStatusText;
import com.cappielloantonio.tempo.library.db.SyncStateRow;
import com.cappielloantonio.tempo.library.sync.SyncScheduler;
import com.cappielloantonio.tempo.repository.LastScan;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.LibrarySyncStatusViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * "Sync now" (spec §6.3): when the last sync was, then one choice, started by Sync: Resume when a
 * stopped full sync can carry on, quick sync once a full sync has finished, and full sync. The
 * first that can run is chosen to begin with, so a stray tap never starts a full sync (owner,
 * 2026-10-30). Navidrome not having scanned since the last sync makes quick sync say so and full
 * sync ask first.
 */
public class LibrarySyncDialog extends DialogFragment {
    private static final String LAST_SYNC = "last_sync";
    private static final String RESUME = "resume";
    private static final String QUICK_ENABLED = "quick_enabled";
    private static final String QUICK_UP_TO_DATE = "quick_up_to_date";
    private static final String FULL_NEEDS_CONFIRM = "full_needs_confirm";
    private static final String CHOSEN = "chosen";

    /** One choice: its name, what it does, and what Sync then starts. */
    private static final class Item {
        final String title;
        final String summary;
        final boolean enabled;
        final Runnable action;

        Item(String title, String summary, boolean enabled, Runnable action) {
            this.title = title;
            this.summary = summary;
            this.enabled = enabled;
            this.action = action;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private final List<RadioButton> radios = new ArrayList<>();
    private int chosen;

    public static LibrarySyncDialog newInstance(@Nullable String lastSync, boolean resume, boolean quickEnabled, boolean quickUpToDate, boolean fullNeedsConfirm) {
        Bundle args = new Bundle();
        args.putString(LAST_SYNC, lastSync);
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
        new ViewModelProvider(activity).get(LibrarySyncStatusViewModel.class).readState(serverId, user, state ->
                LastScan.get().ask(
                        scan -> show(activity, state, scan),
                        () -> show(activity, state, null)),
                () -> show(activity, null, null));
    }

    private static void show(FragmentActivity activity, @Nullable SyncStateRow state, @Nullable ScanState scanNow) {
        if (activity.isFinishing() || activity.getSupportFragmentManager().isStateSaved()) return;
        // Unchanged needs no scan or import since the last sync (spec 2026-11-09 §5.1)
        SyncNowOptions options = SyncNowChoice.options(state, scanNow);
        newInstance(SyncStatusText.lastSyncLine(activity, state, ZoneId.systemDefault()), options.getResume(), options.getQuickEnabled(), options.getQuickUpToDate(), options.getFullNeedsConfirm())
                .show(activity.getSupportFragmentManager(), "library_sync");
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Bundle args = requireArguments();
        Context context = requireContext();
        items.clear();
        radios.clear();
        if (args.getBoolean(RESUME)) {
            items.add(new Item(getString(R.string.library_resume), getString(R.string.library_resume_summary), true,
                    () -> enqueue("full", true)));
        }
        boolean quickEnabled = args.getBoolean(QUICK_ENABLED);
        items.add(new Item(getString(R.string.library_quick_scan),
                getString(quickEnabled ? R.string.library_quick_scan_summary : R.string.library_quick_needs_full), quickEnabled,
                () -> chooseQuick(args.getBoolean(QUICK_UP_TO_DATE))));
        items.add(new Item(getString(R.string.library_full_scan), getString(R.string.library_full_scan_summary), true,
                () -> chooseFull(args.getBoolean(FULL_NEEDS_CONFIRM))));

        View view = LayoutInflater.from(context).inflate(R.layout.dialog_library_sync, null);
        TextView lastSync = view.findViewById(R.id.library_sync_last);
        String lastSyncLine = args.getString(LAST_SYNC);
        lastSync.setText(lastSyncLine);
        lastSync.setVisibility(lastSyncLine != null ? View.VISIBLE : View.GONE);

        ViewGroup choices = view.findViewById(R.id.library_sync_choices);
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            View row = LayoutInflater.from(context).inflate(R.layout.item_library_sync_choice, choices, false);
            ((TextView) row.findViewById(R.id.library_sync_choice_title)).setText(item.title);
            ((TextView) row.findViewById(R.id.library_sync_choice_summary)).setText(item.summary);
            RadioButton radio = row.findViewById(R.id.library_sync_choice_radio);
            radios.add(radio);
            setEnabled(row, item.enabled);
            int position = i;
            // A disabled row takes no touches, but a direct click (accessibility) still lands here
            row.setOnClickListener(v -> {
                if (item.enabled) choose(position);
            });
            choices.addView(row);
        }
        choose(savedInstanceState != null ? savedInstanceState.getInt(CHOSEN) : firstEnabled());

        return new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.library_sync_title)
                .setView(view)
                .setPositiveButton(R.string.library_sync_button, (dialog, which) -> items.get(chosen).action.run())
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(CHOSEN, chosen);
    }

    private int firstEnabled() {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).enabled) return i;
        }
        return 0;
    }

    private void choose(int position) {
        chosen = position;
        for (int i = 0; i < radios.size(); i++) radios.get(i).setChecked(i == position);
    }

    /** A choice that can't run yet is greyed out, its reason still readable, and can't be chosen. */
    private static void setEnabled(View row, boolean enabled) {
        row.setEnabled(enabled);
        row.findViewById(R.id.library_sync_choice_radio).setEnabled(enabled);
        row.findViewById(R.id.library_sync_choice_title).setAlpha(enabled ? 1f : 0.38f);
        row.findViewById(R.id.library_sync_choice_summary).setAlpha(enabled ? 1f : 0.6f);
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
        if (upToDate) Toast.makeText(requireContext().getApplicationContext(), R.string.library_up_to_date, Toast.LENGTH_LONG).show();
        // Run even so: artists without a photo are asked for again on every Quick sync (QuickScan)
        enqueue("quick", false);
    }

    private void enqueue(String kind, boolean resume) {
        SyncScheduler.enqueue(requireContext(), kind, resume, false);
    }
}
