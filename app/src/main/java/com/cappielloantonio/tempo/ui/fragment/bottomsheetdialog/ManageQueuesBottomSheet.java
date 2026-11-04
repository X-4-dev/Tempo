package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.BottomSheetManageQueuesBinding;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.adapter.QueueListAdapter;
import com.cappielloantonio.tempo.ui.dialog.QueueActions;
import com.cappielloantonio.tempo.viewmodel.PlayerBottomSheetViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** Every queue: tap switches to it, the overflow has the chip's actions; the footer deletes them all, or keeps only the current one. */
@UnstableApi
public class ManageQueuesBottomSheet extends BottomSheetDialogFragment {
    public static final String TAG = "ManageQueuesBottomSheet";

    private BottomSheetManageQueuesBinding bind;
    @Nullable
    private String currentId;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        bind = BottomSheetManageQueuesBinding.inflate(inflater, container, false);
        androidx.fragment.app.FragmentActivity activity = requireActivity();
        PlayerHost host = PlayerHost.of(this);
        PlayerBottomSheetViewModel viewModel = new ViewModelProvider(activity).get(PlayerBottomSheetViewModel.class);

        QueueListAdapter adapter = new QueueListAdapter(
                id -> {
                    MediaManager.switchQueue(host.getMediaBrowserListenableFuture(), id);
                    dismiss();
                },
                (anchor, queue) -> QueueActions.show(anchor, activity, host.getMediaBrowserListenableFuture(), queue,
                        queue.info.getId().equals(currentId), () -> host.setBottomSheetInPeek(false)));
        bind.manageQueuesList.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.manageQueuesList.setAdapter(adapter);

        viewModel.getQueues().observe(getViewLifecycleOwner(), queues -> {
            adapter.submitList(queues);
            bind.manageQueuesDeleteAll.setEnabled(queues != null && !queues.isEmpty());
        });
        viewModel.getCurrentQueueId().observe(getViewLifecycleOwner(), id -> {
            currentId = id;
            adapter.setCurrentId(id);
            bind.manageQueuesDeleteOthers.setEnabled(id != null);
        });

        bind.manageQueuesDeleteAll.setOnClickListener(v -> new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.queue_delete_all)
                .setMessage(R.string.queue_delete_all_confirm)
                .setPositiveButton(R.string.queue_delete_queues, (dialog, which) -> {
                    MediaManager.deleteAllQueues(host.getMediaBrowserListenableFuture(), () -> host.setBottomSheetInPeek(false));
                    if (isAdded()) dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show());

        bind.manageQueuesDeleteOthers.setOnClickListener(v -> {
            String keep = currentId;
            if (keep == null) return;
            new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.queue_delete_others)
                    .setMessage(R.string.queue_delete_others_confirm)
                    .setPositiveButton(R.string.queue_delete_queues, (dialog, which) -> MediaManager.deleteOtherQueues(keep))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });

        return bind.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }
}
