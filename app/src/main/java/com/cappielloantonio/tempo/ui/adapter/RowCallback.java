package com.cappielloantonio.tempo.ui.adapter;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;

import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** The paged lists' comparison: rows are the same item by id, and look the same by {@code sameRow}. */
final class RowCallback<T> extends DiffUtil.ItemCallback<T> {
    private final Function<T, Object> idOf;
    private final BiPredicate<T, T> sameRow;

    RowCallback(@NonNull Function<T, Object> idOf, @NonNull BiPredicate<T, T> sameRow) {
        this.idOf = idOf;
        this.sameRow = sameRow;
    }

    @Override
    public boolean areItemsTheSame(@NonNull T oldItem, @NonNull T newItem) {
        return Objects.equals(idOf.apply(oldItem), idOf.apply(newItem));
    }

    @Override
    public boolean areContentsTheSame(@NonNull T oldItem, @NonNull T newItem) {
        return sameRow.test(oldItem, newItem);
    }
}
