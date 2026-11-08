package com.cappielloantonio.tempo.ui.adapter;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.view.ViewGroup;

import androidx.media3.common.util.UnstableApi;
import androidx.annotation.OptIn;
import androidx.annotation.NonNull;
import androidx.core.widget.ImageViewCompat;
import androidx.media3.common.Player;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.RequestBuilder;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.player.PlayerColors;
import com.cappielloantonio.tempo.databinding.ItemPlayerQueueSongBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.RatingRegistry;
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@OptIn(markerClass = UnstableApi.class)
public class PlayerSongQueueAdapter extends RowDiffAdapter<PlayerSongQueueAdapter.ViewHolder> {
    private final ClickCallback click;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;
    private List<Child> songs;
    // Whether rows show their star and rating: the setting, read once per list set, not per row (UI-A10)
    private boolean showRatings = Preferences.showItemRating();
    private PlayerColors colors;

    public PlayerSongQueueAdapter(ClickCallback click) {
        this.click = click;
        this.songs = Collections.emptyList();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPlayerQueueSongBinding view = ItemPlayerQueueSongBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(view);
    }

    /** A track change: only whether each row is before the playing song changes. */
    private static final Object PLAYING_CHANGED = new Object();

    // The rows follow the player's track changes. They used to be re-drawn by the queue being read
    // again on every track change, which code health DB-1 stopped (the played rows then stayed
    // bright until something else re-drew them, emulator check H4).
    // Only the rows between the song that played and the one playing now change (UI-A5); with no
    // song known from before (the page just opened, the queue just changed), every row.
    private final Player.Listener playingListener = new Player.Listener() {
        @Override
        public void onEvents(@NonNull Player player, @NonNull Player.Events events) {
            if (!events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) return;
            int now = MediaManager.playingRow(player, songs);
            int before = playingIndex;
            playingIndex = now;
            int count = getItemCount();
            if (before < 0 || now < 0 || before >= count || now >= count) {
                notifyItemRangeChanged(0, count, PLAYING_CHANGED);
                return;
            }
            int from = Math.min(before, now);
            notifyItemRangeChanged(from, Math.abs(now - before) + 1, PLAYING_CHANGED);
        }
    };

    // The song playing when the rows were last told, or -1 when unknown (main thread)
    private int playingIndex = -1;

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(payload -> payload == PLAYING_CHANGED)) {
            showPlayed(holder);
            // A star set elsewhere isn't in the song: it's read when a row is drawn, and these rows aren't
            showStarAndRating(holder, songs.get(position));
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    /** Dims the songs before the playing one (its row: offline the player holds only some rows). */
    private void showPlayed(ViewHolder holder) {
        MediaManager.getPlayingRow(mediaBrowserListenableFuture, songs, index -> {
            float alpha = holder.getLayoutPosition() < index ? 0.2f : 1.0f;
            holder.item.queueSongTitleTextView.setAlpha(alpha);
            holder.item.queueSongSubtitleTextView.setAlpha(alpha);
            holder.item.ratingIndicatorImageView.setAlpha(alpha);
        });
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        Child song = songs.get(position);

        holder.item.queueSongTitleTextView.setText(song.getTitle());
        holder.item.queueSongSubtitleTextView.setText(
                holder.itemView.getContext().getString(
                        R.string.song_subtitle_formatter,
                        song.getArtist(),
                        MediaText.getReadableDurationString(song.getDuration(), false),
                        MediaText.getReadableAudioQualityString(song)
                )
        );

        RequestBuilder<Drawable> thumbnail = CustomGlideRequest.Builder
                        .from(holder.itemView.getContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                        .build()
                        .sizeMultiplier(0.1f);

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .thumbnail(thumbnail)
                .into(holder.item.queueSongCoverImageView);

        if (colors != null) {
            holder.item.queueSongTitleTextView.setTextColor(colors.getInk());
            holder.item.queueSongSubtitleTextView.setTextColor(colors.getInkSecondary());
            ImageViewCompat.setImageTintList(holder.item.queueSongHolderImage, ColorStateList.valueOf(colors.getInkSecondary()));
        }

        showPlayed(holder);
        showStarAndRating(holder, song);
    }

    private void showStarAndRating(ViewHolder holder, Child song) {
        if (showRatings) {
            boolean isStarred = FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, song.getId(), song.getStarred() != null);
            // As the song lists: a rating set elsewhere (the playing song's sheet) isn't in the
            // stored row, so it's resolved now, as the star is (v1 review COMP-10)
            Integer rating = RatingRegistry.resolve(song.getId(), song.getUserRating());
            holder.item.ratingIndicatorImageView.setVisibility(isStarred || rating != null ? View.VISIBLE : View.GONE);

            holder.item.preferredIcon.setVisibility(isStarred ? View.VISIBLE : View.GONE);
            holder.item.ratingBarLayout.setVisibility(rating != null ? View.VISIBLE : View.GONE);

            if (rating != null) {
                RatingStars.show(rating, holder.item.oneStarIcon, holder.item.twoStarIcon,
                        holder.item.threeStarIcon, holder.item.fourStarIcon, holder.item.fiveStarIcon);
            }
        } else {
            holder.item.ratingIndicatorImageView.setVisibility(View.GONE);
        }
    }

    public List<Child> getItems() {
        return this.songs;
    }

    public void setItems(List<Child> songs) {
        // A failed request answers null, which getItemCount() then threw on during layout
        if (songs == null) songs = new ArrayList<>();
        List<Child> before = this.songs;
        boolean ratings = Preferences.showItemRating();
        boolean ratingsChanged = ratings != showRatings;
        this.songs = songs;
        showRatings = ratings;
        playingIndex = -1;
        if (ratingsChanged) {
            notifyDataSetChanged();
            return;
        }
        // Only the rows that changed; the song playing may have moved, so which rows are dimmed may too
        showRows(before, songs, Child::getId, SongHorizontalAdapter::sameRow);
        notifyItemRangeChanged(0, getItemCount(), PLAYING_CHANGED);
    }

    @Override
    public int getItemCount() {
        if (songs == null) {
            return 0;
        }
        return songs.size();
    }


    /** The tinted player's colours for the rows (UI refresh §4); null keeps the theme's. */
    public void setColors(PlayerColors colors) {
        this.colors = colors;
        notifyDataSetChanged();
    }

    public void setMediaBrowserListenableFuture(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        this.mediaBrowserListenableFuture = mediaBrowserListenableFuture;
    }

    /**
     * What the rows listen to on the player. The page adds it to the shared browser while it is
     * started (PlayerConnection.listen), which takes it off again when the page stops.
     */
    public Player.Listener playingListener() {
        // Tracks may have changed while the page was stopped: the first change redraws every row
        playingIndex = -1;
        return playingListener;
    }

    public Child getItem(int id) {
        return songs.get(id);
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull ViewHolder holder) {
        return new ImageView[]{holder.item.queueSongCoverImageView};
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        ItemPlayerQueueSongBinding item;

        ViewHolder(ItemPlayerQueueSongBinding item) {
            super(item.getRoot());

            this.item = item;

            item.queueSongTitleTextView.setSelected(true);
            item.queueSongSubtitleTextView.setSelected(true);

            itemView.setOnClickListener(v -> onClick());
        }

        public void onClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;

            Bundle bundle = new Bundle();
            bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(songs));
            bundle.putInt(Constants.ITEM_POSITION, position);

            click.onMediaClick(bundle);
        }
    }
}
