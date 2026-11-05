package com.cappielloantonio.tempo.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemQueueRowBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.QueueSummary;

import java.util.Objects;

/** The Manage sheet's queues: cover, name, which song is playing, the pin, and an actions button. */
public class QueueListAdapter extends ListAdapter<QueueSummary, QueueListAdapter.ViewHolder> {
    public interface OnSwitch {
        void onSwitch(String queueId);
    }

    public interface OnActions {
        void onActions(View anchor, QueueSummary queue);
    }

    private final OnSwitch onSwitch;
    private final OnActions onActions;
    @Nullable
    private String currentId;

    public QueueListAdapter(OnSwitch onSwitch, OnActions onActions) {
        super(new DiffUtil.ItemCallback<QueueSummary>() {
            @Override
            public boolean areItemsTheSame(@NonNull QueueSummary a, @NonNull QueueSummary b) {
                return a.info.getId().equals(b.info.getId());
            }

            @Override
            public boolean areContentsTheSame(@NonNull QueueSummary a, @NonNull QueueSummary b) {
                return a.info.getName().equals(b.info.getName())
                        && a.info.getPinned() == b.info.getPinned()
                        && a.getSongCount() == b.getSongCount()
                        && Objects.equals(a.getCurrentTrackOrder(), b.getCurrentTrackOrder())
                        && Objects.equals(a.getCoverArtId(), b.getCoverArtId());
            }
        });
        this.onSwitch = onSwitch;
        this.onActions = onActions;
    }

    /** Marks the current queue's row. */
    public void setCurrentId(@Nullable String currentId) {
        String before = this.currentId;
        if (Objects.equals(before, currentId)) return;
        this.currentId = currentId;
        for (int i = 0; i < getItemCount(); i++) {
            String id = getItem(i).info.getId();
            if (id.equals(before) || id.equals(currentId)) notifyItemChanged(i);
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemQueueRowBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        QueueSummary queue = getItem(position);
        ItemQueueRowBinding bind = holder.bind;

        bind.queueRowName.setText(queue.info.getName());
        Integer current = queue.getCurrentTrackOrder();
        bind.queueRowPosition.setText(current != null
                ? holder.itemView.getContext().getString(R.string.queue_song_x_of_y, current + 1, queue.getSongCount())
                : holder.itemView.getResources().getQuantityString(R.plurals.queue_song_count, queue.getSongCount(), queue.getSongCount()));
        bind.queueRowPin.setVisibility(queue.info.getPinned() ? View.VISIBLE : View.GONE);
        holder.itemView.setActivated(queue.info.getId().equals(currentId));

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), queue.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(bind.queueRowCover);

        holder.itemView.setOnClickListener(v -> onSwitch.onSwitch(queue.info.getId()));
        bind.queueRowMore.setOnClickListener(v -> onActions.onActions(v, queue));
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemQueueRowBinding bind;

        ViewHolder(ItemQueueRowBinding bind) {
            super(bind.getRoot());
            this.bind = bind;
        }
    }
}
