package com.cappielloantonio.tempo.util;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import java.util.function.Consumer;

public final class LiveDataUtils {
    private LiveDataUtils() {}

    /**
     * Calls {@code onAnswer} once with a request's answer, then stops observing. Some repository
     * requests start out holding a placeholder, an empty list, which is skipped; their answer is
     * always a new object. Observed without a lifecycle, so a request sent once is not lost when
     * the view that asked is destroyed before it answers.
     */
    public static <T> void observeAnswer(@NonNull LiveData<T> source, @NonNull Consumer<T> onAnswer) {
        final T placeholder = source.getValue();
        source.observeForever(new Observer<T>() {
            @Override
            public void onChanged(T value) {
                if (placeholder != null && value == placeholder) return;
                source.removeObserver(this);
                onAnswer.accept(value);
            }
        });
    }
}
