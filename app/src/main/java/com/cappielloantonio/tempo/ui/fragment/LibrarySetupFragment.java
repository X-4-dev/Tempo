package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.library.LibraryHealth;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.media3.common.util.UnstableApi;
import androidx.work.WorkInfo;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentLibrarySetupBinding;
import com.cappielloantonio.tempo.library.LiveStatus;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.SetupState;
import com.cappielloantonio.tempo.library.SetupStates;
import com.cappielloantonio.tempo.library.SyncNowChoice;
import com.cappielloantonio.tempo.library.SyncStatusText;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SyncStateRow;
import com.cappielloantonio.tempo.library.sync.SyncConstraints;
import com.cappielloantonio.tempo.library.sync.SyncNotification;
import com.cappielloantonio.tempo.library.sync.SyncProgress;
import com.cappielloantonio.tempo.library.sync.SyncScheduler;
import com.cappielloantonio.tempo.repository.LastScan;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.ZoneId;
import java.util.List;

/**
 * First start (plan deviation 21): until the first Full Scan has finished, this page stands in for
 * Home and Library. It invites the user to sync, shows the network setting, a waiting sync's
 * reason, the progress, and Resume after a stop. MainActivity opens Home once the library is set up.
 */
@OptIn(markerClass = UnstableApi.class)
public class LibrarySetupFragment extends Fragment {
    private FragmentLibrarySetupBinding bind;
    private PlayerHost host;

    @Nullable private List<WorkInfo> infos;
    @Nullable private SyncStateRow state;
    @Nullable private String lastScanNow;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        host = PlayerHost.of(this);
        bind = FragmentLibrarySetupBinding.inflate(inflater, container, false);
        bind.librarySetupChangeTextView.setOnClickListener(v -> NavHostFragment.findNavController(LibrarySetupFragment.this).navigate(R.id.settingsFragment, SettingsFragment.argsFor(SettingsFragment.SCREEN_LIBRARY)));
        return bind.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId != null && user != null) {
            SyncScheduler.observe(requireContext(), serverId, user).observe(getViewLifecycleOwner(), workInfos -> {
                infos = workInfos;
                refresh();
            });
        }
        // Whether a stopped first sync can resume depends on Navidrome not having scanned since
        LastScan.get().ask(lastScan -> {
            lastScanNow = lastScan;
            render();
        }, this::render);
        refresh();
    }

    @Override
    public void onStart() {
        super.onStart();
        // Downloads and the player stay reachable while the library isn't synced
        host.setBottomNavigationBarVisibility(true);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void refresh() {
        LibraryDatabase db = LocalLibrary.get().database();
        if (db == null) {
            render();
            return;
        }
        LocalLibrary.get().read(() -> db.syncDao().state(), loaded -> {
            state = loaded;
            render();
        }, this::render);
    }

    private void render() {
        if (bind == null) return;
        Context context = requireContext();
        bind.librarySetupSyncOnTextView.setText(getString(R.string.library_setup_sync_on, settingName(Preferences.getLibrarySyncNetwork())));

        WorkInfo info = active(infos);
        String waitingSetting = Preferences.getLibrarySyncWaitingSetting();
        LiveStatus live = SyncStatusText.liveStatus(infos, state, waitingSetting);
        SetupState setup = SetupStates.of(state, info != null ? info.getState() : null, info != null ? info.getRunAttemptCount() : 0, live.getProgress(), waitingSetting);

        bind.librarySetupProgress.setVisibility(View.GONE);
        bind.librarySetupStatusTextView.setVisibility(View.GONE);
        bind.librarySetupButton.setVisibility(View.VISIBLE);

        if (setup instanceof SetupState.Running) {
            SyncProgress progress = ((SetupState.Running) setup).getProgress();
            status(SyncNotification.text(context, progress));
            bind.librarySetupProgress.setVisibility(View.VISIBLE);
            if (progress != null && progress.getTotal() > 0) {
                bind.librarySetupProgress.setIndeterminate(false);
                bind.librarySetupProgress.setMax(progress.getTotal());
                bind.librarySetupProgress.setProgress(Math.min(progress.getDone(), progress.getTotal()));
            } else {
                bind.librarySetupProgress.setIndeterminate(true);
            }
            bind.librarySetupButton.setVisibility(View.GONE);
        } else if (setup instanceof SetupState.Waiting) {
            Integer reason = SyncConstraints.waitingFor(((SetupState.Waiting) setup).getWaitingSetting());
            if (reason != null) status(getString(reason));
            button(R.string.library_sync_anyway, this::syncNowAnyway);
        } else if (setup instanceof SetupState.Interrupted) {
            SyncStateRow interrupted = ((SetupState.Interrupted) setup).getState();
            status(SyncStatusText.describe(context, interrupted, new LiveStatus(false, null, null), ZoneId.systemDefault(), Preferences.getServerVersion()));
            if (SyncNowChoice.options(interrupted, lastScanNow).getResume()) {
                button(R.string.library_resume, () -> SyncScheduler.enqueue(context, "full", true, false));
            } else {
                button(R.string.library_sync_now, () -> SyncScheduler.enqueue(context, "full", false, false));
            }
        } else if (setup == SetupState.Invite.INSTANCE) {
            // A library that couldn't be read, or was damaged and removed, says so (LIB-R2)
            LibraryHealth.Problem problem = LibraryHealth.problem();
            if (problem != null) status(getString(problem.getText()));
            // Quick Scan isn't offered before a Full Scan
            button(R.string.library_sync_now, () -> SyncScheduler.enqueue(context, "full", false, false));
        } else {
            // Done: MainActivity opens Home
            bind.librarySetupButton.setVisibility(View.GONE);
        }
    }

    private void status(String text) {
        bind.librarySetupStatusTextView.setText(text);
        bind.librarySetupStatusTextView.setVisibility(View.VISIBLE);
    }

    private void button(int text, Runnable action) {
        bind.librarySetupButton.setText(text);
        bind.librarySetupButton.setOnClickListener(v -> action.run());
    }

    @Nullable
    private static WorkInfo active(@Nullable List<WorkInfo> infos) {
        if (infos == null) return null;
        for (WorkInfo info : infos) {
            if (info.getState() == WorkInfo.State.RUNNING || info.getState() == WorkInfo.State.ENQUEUED) return info;
        }
        return null;
    }

    private String settingName(String setting) {
        if (SyncConstraints.WIFI.equals(setting)) return getString(R.string.library_sync_on_wifi);
        if (SyncConstraints.ANY.equals(setting)) return getString(R.string.library_sync_on_any);
        return getString(R.string.library_sync_on_wifi_charging);
    }

    /** "Sync now anyway": on a metered network, says first what a full sync costs. */
    private void syncNowAnyway() {
        Context context = requireContext();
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
}
