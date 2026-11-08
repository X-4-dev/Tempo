package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHorizontalTrackBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.DiscTitle;
import com.cappielloantonio.tempo.util.AppExecutors;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.service.DownloadChanges;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.RatingRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.Objects;
import java.util.Optional;

@UnstableApi
public class SongHorizontalAdapter extends RecyclerView.Adapter<SongHorizontalAdapter.ViewHolder> {
    private static final Object DOWNLOAD_MARK = new Object();

    private RecyclerView list;
    private final Runnable redrawDownloadMarks = () -> notifyItemRangeChanged(0, getItemCount(), DOWNLOAD_MARK);
    private final View.OnAttachStateChangeListener onScreen = new View.OnAttachStateChangeListener() {
        @Override
        public void onViewAttachedToWindow(@NonNull View list) {
            DownloadChanges.listen(redrawDownloadMarks);
            // Back on screen: something may have changed while it was away
            redrawDownloadMarks.run();
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull View list) {
            DownloadChanges.stop(redrawDownloadMarks);
        }
    };

    private final ClickCallback click;
    private final boolean showCoverArt;
    private final boolean showAlbum;
    // Read by the filter's thread too (disc titles, in the diff it works out)
    private volatile AlbumID3 album;
    // Each row's place in the list before its cover (Your top songs, owner 2026-10-31)
    private boolean showRanks;
    // The first row's rank: a later page of the ranking (SamplePages) goes on from the one before
    private volatile int firstRank = 1;
    private volatile int shownFirstRank = 1;

    // The list as it was set (getItems), before any sort
    private List<Child> songsFull;
    // Read by the differ's thread too (the diff it works out)
    private volatile List<Child> songs;
    // The order chosen with sort(), kept for the lists set after it; null keeps theirs
    private volatile String order;
    // Whether rows show their star and rating: the setting, read once per list set, not per row (UI-A10)
    private boolean showRatings = Preferences.showItemRating();
    // Each setItems moves it; a list worked out for an older one is dropped (main thread only)
    private int generation;

    /**
     * Works out a new list's diff from the rows shown, off the main thread. It used to be done on
     * the thread of a Filter nothing used any more (code health UI-A7). Tests replace both.
     */
    @VisibleForTesting
    static Executor differ = AppExecutors.serial("song-rows-diff");
    @VisibleForTesting
    static Executor mainThread = AppExecutors.main();

    private void publish(Published published) {
        if (published.generation != generation) return;
        List<Child> old = songs;
        List<Child> fresh = published.fresh;
        DiffUtil.DiffResult worked = published.diff;
        // Sorted since it was worked out: sorted again, so its diff is worked out again too
        if (!Objects.equals(published.order, order)) {
            fresh = sorted(fresh, order);
            worked = null;
        }
        int oldFirstRank = shownFirstRank;
        shownFirstRank = published.firstRank;
        // From no rows there's nothing to keep, and a list of fixed size (Home's) isn't
        // measured again for inserted ones: laid out empty, it kept no height and showed none
        if (old.isEmpty()) {
            songs = fresh;
            notifyDataSetChanged();
            return;
        }
        // Only the rows that changed: redrawing every row (a page appended, the server's user
        // fields) recycled them all, and Glide cancelled the covers in flight and fetched them again.
        // Rows shown since the diff was worked out (a sort) need a new one.
        DiffUtil.DiffResult diff = published.old == old && published.oldFirstRank == oldFirstRank && worked != null
                ? worked
                : diff(old, oldFirstRank, fresh, published.firstRank);
        songs = fresh;
        diff.dispatchUpdatesTo(SongHorizontalAdapter.this);
        // A list of a fixed size isn't measured again for inserted or removed rows
        if (list != null && old.size() != fresh.size()) list.requestLayout();
    }

    /** A list set: the rows to show, sorted by {@code order}, and the diff from the rows shown when it was set. */
    private static final class Published {
        final int generation;
        final String order;
        final List<Child> old;
        final int oldFirstRank;
        final List<Child> fresh;
        final int firstRank;
        final DiffUtil.DiffResult diff; // null when there were no rows to diff from

        Published(int generation, String order, List<Child> old, int oldFirstRank, List<Child> fresh, int firstRank, DiffUtil.DiffResult diff) {
            this.generation = generation;
            this.order = order;
            this.old = old;
            this.oldFirstRank = oldFirstRank;
            this.fresh = fresh;
            this.firstRank = firstRank;
            this.diff = diff;
        }
    }

    private DiffUtil.DiffResult diff(List<Child> old, int oldFirstRank, List<Child> fresh, int freshFirstRank) {
        // Once per list, not per comparison: each was a pass over the whole list
        boolean discTitles = hasDiscTitles();
        boolean oldLabels = severalDiscs(old) || discTitles;
        boolean freshLabels = severalDiscs(fresh) || discTitles;
        boolean ranks = showRanks;
        return DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return old.size();
            }

            @Override
            public int getNewListSize() {
                return fresh.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return Objects.equals(old.get(oldPosition).getId(), fresh.get(newPosition).getId());
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return sameRow(old.get(oldPosition), fresh.get(newPosition))
                        && (oldLabels && startsDisc(old, oldPosition)) == (freshLabels && startsDisc(fresh, newPosition))
                        && (!ranks || (oldPosition == newPosition && oldFirstRank == freshFirstRank));
            }
        }, false);
    }

    /** Whether two songs (one id) show the same row: Child has no equals, and lists come as new objects. */
    static boolean sameRow(Child a, Child b) {
        return a == b || (Objects.equals(a.getTitle(), b.getTitle())
                && Objects.equals(a.getArtist(), b.getArtist())
                && Objects.equals(a.getAlbum(), b.getAlbum())
                && Objects.equals(a.getDuration(), b.getDuration())
                && Objects.equals(a.getTrack(), b.getTrack())
                && Objects.equals(a.getDiscNumber(), b.getDiscNumber())
                && Objects.equals(a.getCoverArtId(), b.getCoverArtId())
                && (a.getStarred() == null) == (b.getStarred() == null)
                && Objects.equals(a.getUserRating(), b.getUserRating())
                // What the quality line is made of, rather than the line itself, built twice per comparison
                && Objects.equals(a.getBitrate(), b.getBitrate())
                && Objects.equals(a.getBitDepth(), b.getBitDepth())
                && Objects.equals(a.getSamplingRate(), b.getSamplingRate())
                && Objects.equals(a.getSuffix(), b.getSuffix()));
    }

    /** Whether a disc starts at this row, where its label shows: each disc sits on its own panel on the album page. */
    public boolean startsDiscAt(int position) {
        return position >= 0 && position < songs.size() && startsDisc(songs, position);
    }

    /**
     * Whether the row shows its disc's label ("Disc 2"): only where a disc starts, and only when the
     * album has more than one; a single disc's tracks need no heading (owner, 2026-10-28).
     */
    private boolean showsDiscLabel(List<Child> list, int position) {
        return startsDisc(list, position) && (severalDiscs(list) || hasDiscTitles());
    }

    // A disc with its own title ("Bonus tracks") keeps its label even when it is the only one
    private boolean hasDiscTitles() {
        if (album == null || album.getDiscTitles() == null) return false;
        for (DiscTitle title : album.getDiscTitles()) if (title.getTitle() != null && !title.getTitle().isEmpty()) return true;
        return false;
    }

    private static boolean severalDiscs(List<Child> list) {
        Integer first = null;
        for (Child song : list) {
            Integer disc = song.getDiscNumber();
            if (disc == null) continue;
            if (first == null) first = disc;
            else if (!first.equals(disc)) return true;
        }
        return false;
    }

    /** Whether the row at [position] of [list] opens a disc (its header shows on album pages). */
    private boolean startsDisc(List<Child> list, int position) {
        if (showCoverArt) return false;
        if (position == 0) return true;
        Integer previous = list.get(position - 1).getDiscNumber();
        Integer current = list.get(position).getDiscNumber();
        return previous != null && current != null && previous < current;
    }

    public SongHorizontalAdapter(ClickCallback click, boolean showCoverArt, boolean showAlbum, AlbumID3 album) {
        this.click = click;
        this.showCoverArt = showCoverArt;
        this.showAlbum = showAlbum;
        this.songs = Collections.emptyList();
        this.songsFull = Collections.emptyList();
        this.album = album;
    }

    /** Numbers the rows 1, 2, 3… before their covers, for a list that is a ranking. */
    public void setShowRanks(boolean showRanks) {
        this.showRanks = showRanks;
    }

    /** The first row's rank from the next {@link #setItems} on: a later page goes on from the one before. */
    public void setFirstRank(int firstRank) {
        this.firstRank = firstRank;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemHorizontalTrackBinding view = ItemHorizontalTrackBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(view);
    }

    private void showDownloadMark(ViewHolder holder, Child song) {
        boolean downloaded = DownloadUtil.isDownloadedIfTracked(song.getId());
        holder.item.searchResultDownloadIndicatorImageView.setVisibility(downloaded ? View.VISIBLE : View.GONE);
    }

    // Rows on show follow finished and removed downloads: a row read its mark only when bound. Only
    // while on screen: the signal is static, and onDetachedFromRecyclerView doesn't come for a page
    // that goes, so listening until then kept the page's whole view tree
    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        list = recyclerView;
        recyclerView.addOnAttachStateChangeListener(onScreen);
        if (recyclerView.isAttachedToWindow()) DownloadChanges.listen(redrawDownloadMarks);
        FavoriteRegistry.listen(starChanged);
        RatingRegistry.listen(ratingChanged);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        list = null;
        recyclerView.removeOnAttachStateChangeListener(onScreen);
        DownloadChanges.stop(redrawDownloadMarks);
        FavoriteRegistry.unlisten(starChanged);
        RatingRegistry.unlisten(ratingChanged);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        // Payloads add up between layouts: any number of marks and stars is still only those
        boolean partly = !payloads.isEmpty();
        for (Object payload : payloads) partly &= payload == DOWNLOAD_MARK || payload == STAR;
        if (!partly) {
            onBindViewHolder(holder, position);
            return;
        }
        if (payloads.contains(DOWNLOAD_MARK)) showDownloadMark(holder, songs.get(position));
        if (payloads.contains(STAR) && showRatings) {
            bindStar(holder, songs.get(position));
            bindRating(holder, songs.get(position));
        }
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        Child song = songs.get(position);

        holder.item.searchResultSongTitleTextView.setText(song.getTitle());

        // On an album page the header already names the artist, so a row by that artist would
        // repeat it on every line: its length sits on the right and the second line keeps only the
        // audio quality, when that is shown. Compilations still name each row's artist.
        boolean byTheAlbumsArtist = album != null && song.getArtist() != null && song.getArtist().equals(album.getArtist());
        holder.item.trackDurationTextView.setVisibility(byTheAlbumsArtist ? View.VISIBLE : View.GONE);
        if (byTheAlbumsArtist) {
            String quality = MediaText.getReadableAudioQualityString(song).trim();
            if (quality.startsWith("·")) quality = quality.substring(1).trim();
            holder.item.trackDurationTextView.setText(MediaText.getReadableDurationString(song.getDuration(), false));
            holder.item.searchResultSongSubtitleTextView.setText(quality);
            holder.item.searchResultSongSubtitleTextView.setVisibility(quality.isEmpty() ? View.GONE : View.VISIBLE);
        } else {
            holder.item.searchResultSongSubtitleTextView.setVisibility(View.VISIBLE);
            holder.item.searchResultSongSubtitleTextView.setText(
                    holder.itemView.getContext().getString(
                            R.string.song_subtitle_formatter,
                            this.showAlbum ?
                                    song.getAlbum() :
                                    song.getArtist(),
                            MediaText.getReadableDurationString(song.getDuration(), false),
                            MediaText.getReadableAudioQualityString(song)
                    )
            );
        }

        holder.item.trackNumberTextView.setText(MediaText.getReadableTrackNumber(holder.itemView.getContext(), song.getTrack()));

        holder.item.rankTextView.setVisibility(showRanks ? View.VISIBLE : View.GONE);
        if (showRanks) holder.item.rankTextView.setText(String.valueOf(shownFirstRank + position));

        showDownloadMark(holder, song);

        if (showCoverArt) CustomGlideRequest.Builder
                .from(holder, song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(holder.item.songCoverImageView);

        holder.item.trackNumberTextView.setVisibility(showCoverArt ? View.INVISIBLE : View.VISIBLE);
        holder.item.songCoverImageView.setVisibility(showCoverArt ? View.VISIBLE : View.INVISIBLE);

        if (showsDiscLabel(songs, position)) {
            holder.item.differentDiskDividerSector.setVisibility(View.VISIBLE);

            if (songs.get(position).getDiscNumber() != null && !Objects.requireNonNull(songs.get(position).getDiscNumber()).toString().isBlank()) {
                holder.item.discTitleTextView.setText(holder.itemView.getContext().getString(R.string.disc_titleless, songs.get(position).getDiscNumber().toString()));
            } else {
                holder.item.discTitleTextView.setText(null);
            }

            if (album != null && album.getDiscTitles() != null) {
                Optional<DiscTitle> discTitle = album.getDiscTitles().stream().filter(title -> Objects.equals(title.getDisc(), songs.get(position).getDiscNumber())).findFirst();

                if (discTitle.isPresent() && discTitle.get().getDisc() != null && discTitle.get().getTitle() != null && !discTitle.get().getTitle().isEmpty()) {
                    holder.item.discTitleTextView.setText(holder.itemView.getContext().getString(R.string.disc_titlefull, discTitle.get().getDisc().toString() , discTitle.get().getTitle()));
                }
            }
        } else {
            // Rows are recycled, so every bind sets what the last song on this view may have changed
            holder.item.differentDiskDividerSector.setVisibility(View.GONE);
        }

        if (showRatings) {
            bindStar(holder, song);
            bindRating(holder, song);
        } else {
            holder.item.ratingIndicatorImageView.setVisibility(View.GONE);
        }
    }

    // The row's star, as resolved now (the server's, under the user's own stars on their way)
    private void bindStar(ViewHolder holder, Child song) {
        boolean isStarred = FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, song.getId(), song.getStarred() != null);
        holder.item.ratingIndicatorImageView.setVisibility(isStarred || rating(song) != null ? View.VISIBLE : View.GONE);
        holder.item.preferredIcon.setVisibility(isStarred ? View.VISIBLE : View.GONE);
    }

    // The row's rating as it stands now: the list holds the songs as they were read
    private static Integer rating(Child song) {
        return RatingRegistry.resolve(song.getId(), song.getUserRating());
    }

    private void bindRating(ViewHolder holder, Child song) {
        Integer rating = rating(song);
        holder.item.ratingBarLayout.setVisibility(rating != null ? View.VISIBLE : View.GONE);
        if (rating != null) {
            RatingStars.show(rating, holder.item.oneStarIcon, holder.item.twoStarIcon,
                    holder.item.threeStarIcon, holder.item.fourStarIcon, holder.item.fiveStarIcon);
        }
    }

    /*
     * A star changed elsewhere (a row's sheet, the player) redraws the rows showing that song while
     * this list is on screen (code health LIB-D1, J8): before, a shown list kept the old star until
     * the row was bound again.
     */
    private static final Object STAR = new Object();
    private final FavoriteRegistry.Listener starChanged = (kind, id) -> {
        if (kind == FavoriteRegistry.Kind.SONG) AppExecutors.main().execute(() -> {
            if (list != null) redrawStar(id);
        });
    };

    // A rating given elsewhere (the row's sheet, Y17): the stars sit in the same place on the row
    private final RatingRegistry.Listener ratingChanged = id -> AppExecutors.main().execute(() -> {
        if (list != null) redrawStar(id);
    });

    @VisibleForTesting
    void redrawStar(String id) {
        List<Child> shown = songs;
        for (int i = 0; i < shown.size(); i++) {
            if (Objects.equals(shown.get(i).getId(), id)) notifyItemChanged(i, STAR);
        }
    }

    @Override
    public int getItemCount() {
        return songs.size();
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        super.onViewRecycled(holder);
        // Let the cover's bitmap go while the row waits in the pool
        Glide.with(holder.itemView).clear(holder.item.songCoverImageView);
    }

    /**
     * The album page's album, as it comes (passed in, the local copy, then with the server's user
     * fields): the rows are redrawn only if what they take from it, the artist and disc titles, changed.
     */
    public void setAlbum(AlbumID3 album) {
        boolean redraw = !Objects.equals(artistOf(this.album), artistOf(album)) || !discTitlesOf(this.album).equals(discTitlesOf(album));
        this.album = album;
        if (redraw) notifyItemRangeChanged(0, getItemCount());
    }

    private static String artistOf(AlbumID3 album) {
        return album != null ? album.getArtist() : null;
    }

    private static List<String> discTitlesOf(AlbumID3 album) {
        List<String> titles = new ArrayList<>();
        if (album != null && album.getDiscTitles() != null) {
            for (DiscTitle title : album.getDiscTitles()) titles.add(title.getDisc() + ":" + title.getTitle());
        }
        return titles;
    }

    /**
     * Shows {@code songs}, in the order chosen with {@link #sort} if there is one. From rows already
     * shown, the diff is worked out off the main thread and the rows change once it has been.
     */
    public void setItems(List<Child> songs) {
        List<Child> set = songs != null ? songs : Collections.emptyList();
        this.songsFull = set;
        showRatings = Preferences.showItemRating();
        int asked = ++generation;
        String by = order;
        List<Child> shown = this.songs;
        int shownRank = shownFirstRank;
        int rank = firstRank;
        if (shown.isEmpty()) {
            publish(new Published(asked, by, shown, shownRank, sorted(set, by), rank, null));
            return;
        }
        differ.execute(() -> {
            List<Child> fresh = sorted(set, by);
            Published published = new Published(asked, by, shown, shownRank, fresh, rank, diff(shown, shownRank, fresh, rank));
            mainThread.execute(() -> publish(published));
        });
    }

    /** Every song set, in the order it came (a page opens the search with them). */
    public List<Child> getItems() {
        return songsFull;
    }

    // There's no getItemViewType override. It returned the position, so no row view could be
    // reused for another song, and scrolling a large list kept inflating new rows until it ran
    // out of memory.


    public Child getItem(int id) {
        return songs.get(id);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        ItemHorizontalTrackBinding item;

        ViewHolder(ItemHorizontalTrackBinding item) {
            super(item.getRoot());

            this.item = item;

            item.searchResultSongTitleTextView.setSelected(true);
            item.searchResultSongSubtitleTextView.setSelected(true);

            itemView.setOnClickListener(v -> onClick());
            itemView.setOnLongClickListener(v -> onLongClick());

            item.searchResultSongMoreButton.setOnClickListener(v -> onLongClick());
        }

        public void onClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;

            Bundle bundle = new Bundle();
            bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(MusicUtil.limitPlayableMedia(songs, position)));
            bundle.putInt(Constants.ITEM_POSITION, MusicUtil.getPlayableMediaPosition(songs, position));

            click.onMediaClick(bundle);
        }

        private boolean onLongClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return false;

            Bundle bundle = new Bundle();
            // A plain Child: a Download or Chronology row parcels its id alone (v1 review DATA-3)
            bundle.putParcelable(Constants.TRACK_OBJECT, songs.get(position).forBundle());

            click.onMediaLongClick(bundle);

            return true;
        }
    }

    /** Sorts the rows, and the lists set from now on, by {@code order} (a Constants.MEDIA_ order). */
    public void sort(String order) {
        this.order = order;
        // A sorted copy, shown once sorted: the differ's thread must never see the rows half sorted
        songs = sorted(songs, order);
        notifyDataSetChanged();
    }

    // A song without a title goes last: it threw before (UI-A7)
    // Always a copy, so the adapter never shares a caller's list (a caller shuffling it reordered
    // the rows; v1 review VM-1)
    private static List<Child> sorted(List<Child> songs, String order) {
        List<Child> sorted = new ArrayList<>(songs);
        if (order == null) return sorted;
        switch (order) {
            case Constants.MEDIA_BY_TITLE:
                sorted.sort(Comparator.comparing(Child::getTitle, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.MEDIA_MOST_RECENTLY_STARRED:
                sorted.sort(Comparator.comparing(Child::getStarred, Comparator.nullsLast(Comparator.reverseOrder())));
                break;
            case Constants.MEDIA_LEAST_RECENTLY_STARRED:
                sorted.sort(Comparator.comparing(Child::getStarred, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
        }
        return sorted;
    }
}
