package com.cappielloantonio.tempo.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.util.AppExecutors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The skeleton most of the app's lists shared (code health UI-B1): one row layout bound to one kind
 * of item, a list set as a whole, taps that look the row's item up (or do nothing while the list is
 * changing under the finger), and covers loaded at the list's priority.
 *
 * <p>Lists of one kind may share a pool of rows (Home's album carousels): a tap reads the item from the
 * list showing the row. The handlers a row gets in {@link #onCreated} stay its maker's, so only lists
 * whose adapters tap the same way (the same callback and flags) may share one.
 *
 * <p>A new list is diffed by {@link #idOf} and {@link #sameContents}, so only the rows that changed are
 * drawn again: these lists used to redraw every row ({@code notifyDataSetChanged}), and Glide then
 * cancelled the covers in flight and asked for them again. A short list is diffed at once; a long one
 * off the main thread, the rows changing when it is done, a list set meanwhile winning. A list set on
 * no rows, or no rows set, redraws everything: a list of fixed size (Home's carousels) isn't measured
 * again for inserted rows, so laid out empty it would keep no height.
 */
public abstract class BindingListAdapter<T, VB extends ViewBinding> extends RecyclerView.Adapter<BindingListAdapter.Holder<VB>> {
    private final List<RecyclerView> lists = new ArrayList<>();

    /** A row: its binding, built once. */
    public static class Holder<VB extends ViewBinding> extends RecyclerView.ViewHolder {
        public final VB item;

        public Holder(@NonNull VB item) {
            super(item.getRoot());
            this.item = item;
        }
    }

    /** Lists at most this long (old and new together) are diffed on the main thread, at once. */
    static final int DIFF_AT_ONCE_LIMIT = 300;

    /** Works out long lists' diffs. Tests replace it and {@link #mainThread}. */
    @VisibleForTesting
    static Executor differ = AppExecutors.serial("list-diff");
    @VisibleForTesting
    static Executor mainThread = AppExecutors.main();

    private List<T> items = Collections.emptyList();
    // Each setItems moves it, and only setItems: a diff worked out for an older list is dropped. A
    // row moved or removed, or a sort, meanwhile doesn't drop the list: every local change moved it
    // too, so the new list was lost (v1 review COMP-5). Main thread only
    private int generation;
    // The order chosen with a sort, kept for the lists set after it (sortRows, shuffleRows); null keeps theirs
    @Nullable
    private Comparator<? super T> order;

    // ---- What each list says ---------------------------------------------------------------------

    /** Inflates one row. */
    @NonNull
    protected abstract VB inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent);

    /** Shows {@code item} on a row (made or recycled). */
    protected abstract void bind(@NonNull Holder<VB> holder, @NonNull T item);

    /** Once per row made: its click listeners, what never changes. */
    protected void onCreated(@NonNull Holder<VB> holder) {
    }

    /** What makes two items the same row (an id). */
    @Nullable
    protected abstract Object idOf(@NonNull T item);

    /**
     * Whether a row showing {@code before} shows {@code after} the same. By default only the same
     * object does, so a row of a list fetched again is bound again (its covers stay in Glide's memory).
     */
    protected boolean sameContents(@NonNull T before, @NonNull T after) {
        return before == after;
    }

    /** The covers on a row, cleared when it is recycled so a row off screen holds no bitmap. */
    @NonNull
    protected ImageView[] covers(@NonNull Holder<VB> holder) {
        return new ImageView[0];
    }

    // ---- The list --------------------------------------------------------------------------------

    /** Shows {@code list} (null is an empty list: a failed request answers null). A copy is kept. */
    @MainThread
    public void setItems(@Nullable List<T> list) {
        List<T> fresh = list != null ? new ArrayList<>(list) : new ArrayList<>();
        // In the order chosen with a sort: a refresh showed the server's order again while the Sort
        // button still named the chosen one (v1 review COMP-6)
        if (order != null) fresh.sort(order);
        Comparator<? super T> sortedBy = order;
        List<T> old = items;
        int asked = ++generation;
        if (old.isEmpty() || fresh.isEmpty()) {
            items = fresh;
            notifyDataSetChanged();
            return;
        }
        if (old.size() + fresh.size() <= DIFF_AT_ONCE_LIMIT) {
            DiffUtil.DiffResult diff = diff(old, fresh);
            items = fresh;
            show(diff, old.size());
            return;
        }
        differ.execute(() -> {
            DiffUtil.DiffResult diff = diff(old, fresh);
            mainThread.execute(() -> {
                if (asked != generation) return;
                // Sorted since (a sort as the list came): in that order
                boolean resorted = order != null && order != sortedBy;
                if (resorted) fresh.sort(order);
                // Rows changed since the diff was worked out (a row removed or moved, a sort): worked out again
                int before = items.size();
                DiffUtil.DiffResult apply = items == old && !resorted ? diff : diff(items, fresh);
                items = fresh;
                show(apply, before);
            });
        });
    }

    // A diff only inserts and removes rows, and a list of a fixed size isn't measured again for those:
    // one that wraps its rows kept its height, the new row cut off or a gap under a shorter list
    private void show(DiffUtil.DiffResult diff, int rowsBefore) {
        diff.dispatchUpdatesTo(this);
        if (rowsBefore != items.size()) for (RecyclerView list : lists) list.requestLayout();
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        lists.add(recyclerView);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        lists.remove(recyclerView);
    }

    /** The items shown. Don't change it: set a new list. */
    @NonNull
    public List<T> getItems() {
        return Collections.unmodifiableList(items);
    }

    public T getItem(int position) {
        return items.get(position);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    /**
     * Shows the same items in another order (a sort): every row is drawn again at once, as a sort
     * always did, rather than animating each move.
     */
    @MainThread
    protected void showReordered(@NonNull List<T> reordered) {
        items = new ArrayList<>(reordered);
        notifyDataSetChanged();
    }

    /**
     * Sorts the rows by {@code by}, and every list set from now on (a refresh) the same (v1 review
     * COMP-6). Null keeps the order lists come in, from the next one on.
     */
    @MainThread
    protected void sortRows(@Nullable Comparator<? super T> by) {
        order = by;
        if (by == null) return;
        List<T> sorted = new ArrayList<>(items);
        sorted.sort(by);
        showReordered(sorted);
    }

    /**
     * Shuffles the rows once. A list set later keeps the shuffled places of the rows it still has, its
     * new rows last, rather than shuffling again under the finger or going back to the server's order.
     */
    @MainThread
    protected void shuffleRows() {
        List<T> shuffled = new ArrayList<>(items);
        Collections.shuffle(shuffled);
        Map<Object, Integer> places = new HashMap<>();
        for (int i = 0; i < shuffled.size(); i++) places.putIfAbsent(idOf(shuffled.get(i)), i);
        order = Comparator.comparingInt(item -> {
            Integer place = places.get(idOf(item));
            return place != null ? place : Integer.MAX_VALUE;
        });
        showReordered(shuffled);
    }

    /**
     * Removes the row at {@code position} at once (a row swiped away, a download removed): the one
     * change a list makes without being set again.
     */
    @MainThread
    protected void removeAt(int position) {
        if (position < 0 || position >= items.size()) return;
        List<T> fewer = new ArrayList<>(items);
        fewer.remove(position);
        items = fewer;
        notifyItemRemoved(position);
    }

    /**
     * Moves a dragged row to {@code to}, the rows it passed closing up, as notifyItemMoved draws it (a
     * fast drag can pass several): the list isn't set again until it is dropped, and then nothing
     * differs, so the rows drawn must already be the list.
     */
    @MainThread
    public final void moveItem(int from, int to) {
        if (from < 0 || to < 0 || from >= items.size() || to >= items.size()) return;
        List<T> moved = new ArrayList<>(items);
        moved.add(to, moved.remove(from));
        items = moved;
        notifyItemMoved(from, to);
    }

    private DiffUtil.DiffResult diff(List<T> old, List<T> fresh) {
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
                return Objects.equals(idOf(old.get(oldPosition)), idOf(fresh.get(newPosition)));
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return sameContents(old.get(oldPosition), fresh.get(newPosition));
            }
        }, false);
    }

    // ---- Rows ------------------------------------------------------------------------------------

    @NonNull
    @Override
    public final Holder<VB> onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Holder<VB> holder = new Holder<>(inflate(LayoutInflater.from(parent.getContext()), parent));
        onCreated(holder);
        return holder;
    }

    @Override
    public final void onBindViewHolder(@NonNull Holder<VB> holder, int position) {
        bind(holder, items.get(position));
    }

    @Override
    public void onViewRecycled(@NonNull Holder<VB> holder) {
        super.onViewRecycled(holder);
        // Through the application's Glide: a row recycled as its screen is destroyed can't ask that screen's
        for (ImageView cover : covers(holder)) Glide.with(cover.getContext().getApplicationContext()).clear(cover);
    }

    /**
     * The item on {@code holder}'s row, or null while the row has no place in the list (tapped as the
     * list changed: an item removed, a refresh; looking it up then threw).
     */
    @Nullable
    @SuppressWarnings("unchecked")
    protected final T itemAt(@NonNull RecyclerView.ViewHolder holder) {
        int position = holder.getBindingAdapterPosition();
        // The list now showing the row: lists of one kind may share their rows' views (a pool, Home's
        // album carousels), so the row may have been made by another adapter than the one showing it
        RecyclerView.Adapter<?> showing = holder.getBindingAdapter();
        List<T> shown = showing instanceof BindingListAdapter ? ((BindingListAdapter<T, ?>) showing).items : items;
        return position == RecyclerView.NO_POSITION || position >= shown.size() ? null : shown.get(position);
    }

    /** A tap on {@code view} hands the row's item to {@code onTap}. */
    protected final void onTap(@NonNull Holder<VB> holder, @NonNull View view, @NonNull Consumer<T> onTap) {
        view.setOnClickListener(v -> {
            T item = itemAt(holder);
            if (item != null) onTap.accept(item);
        });
    }

    /** A long press on {@code view} hands the row's item to {@code onPress}, which says whether it took it. */
    protected final void onLongPress(@NonNull Holder<VB> holder, @NonNull View view, @NonNull Predicate<T> onPress) {
        view.setOnLongClickListener(v -> {
            T item = itemAt(holder);
            return item != null && onPress.test(item);
        });
    }

    /** Loads a cover into {@code view} at this list's priority (CoverPriority). */
    protected final void cover(@NonNull Holder<VB> holder, @Nullable String coverArtId, @NonNull CustomGlideRequest.ResourceType type, @NonNull ImageView view) {
        CustomGlideRequest.Builder.from(holder, coverArtId, type).build().into(view);
    }
}
