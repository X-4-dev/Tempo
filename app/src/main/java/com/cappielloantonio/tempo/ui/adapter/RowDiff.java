package com.cappielloantonio.tempo.ui.adapter;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Tells a list's adapter which rows a new list changed, for the adapters that can't be a
 * {@link BindingListAdapter} (several row types, two layouts): only those rows are drawn again, and
 * Glide keeps the covers in flight (code health UI-B1). On the main thread, so a very long list is
 * simply redrawn, as a list on no rows is: a list of fixed size isn't measured again for inserted rows.
 * Adapters go through {@link RowDiffAdapter}, which measures such a list again for rows added later.
 */
final class RowDiff {
    /** Lists at most this long (old and new together) are diffed. */
    static final int LIMIT = 1_000;

    private RowDiff() {
    }

    /** Call with the adapter already showing {@code after}. */
    @MainThread
    static <T> void show(@NonNull RecyclerView.Adapter<?> adapter, @NonNull List<T> before, @NonNull List<T> after,
                         @NonNull Function<T, Object> idOf, @NonNull BiPredicate<T, T> sameRow) {
        if (before.isEmpty() || after.isEmpty() || before.size() + after.size() > LIMIT) {
            adapter.notifyDataSetChanged();
            return;
        }
        DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return before.size();
            }

            @Override
            public int getNewListSize() {
                return after.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return Objects.equals(idOf.apply(before.get(oldPosition)), idOf.apply(after.get(newPosition)));
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return sameRow.test(before.get(oldPosition), after.get(newPosition));
            }
        }, false).dispatchUpdatesTo(adapter);
    }
}
