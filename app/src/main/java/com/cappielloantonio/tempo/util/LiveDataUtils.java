package com.cappielloantonio.tempo.util;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import java.util.function.Consumer;

public final class LiveDataUtils {
    private LiveDataUtils() {}

    /**
     * Calls {@code onAnswer} once with a request's answer, then stops observing. Some repository
     * requests start out holding a placeholder, such as an empty list or null, which is skipped;
     * their answer is always a new object. Observed without a lifecycle, so a request sent once is
     * not lost when the view that asked is destroyed before it answers. Every read answers, null
     * when it couldn't load (code health DATA-1), so the observer always ends: {@code onAnswer} must
     * take null.
     */
    public static <T> void observeAnswer(@NonNull LiveData<T> source, @NonNull Consumer<T> onAnswer) {
        source.observeForever(new AnswerObserver<>(source, onAnswer));
    }

    /**
     * As {@link #observeAnswer(LiveData, Consumer)}, for an answer that only matters while
     * {@code owner} is alive, such as a tap that starts playback from a screen: the observer goes
     * with the owner if it is destroyed first.
     */
    public static <T> void observeAnswer(@NonNull LiveData<T> source, @NonNull LifecycleOwner owner, @NonNull Consumer<T> onAnswer) {
        source.observe(owner, new AnswerObserver<>(source, onAnswer));
    }

    /**
     * Calls {@code onValue} once with the first value {@code source} delivers while {@code owner} is
     * active, the one it holds already included (a cached answer), then stops observing. For a tap
     * that acts on data: observing on every tap ran the action again on each later value (UI-B3).
     */
    public static <T> void observeFirst(@NonNull LiveData<T> source, @NonNull LifecycleOwner owner, @NonNull Consumer<T> onValue) {
        source.observe(owner, new Observer<T>() {
            @Override
            public void onChanged(T value) {
                source.removeObserver(this);
                onValue.accept(value);
            }
        });
    }

    /**
     * As {@link #observeFirst(LiveData, LifecycleOwner, Consumer)}, without a lifecycle: for a tap
     * whose action must happen even if the screen goes first (it turned while a sheet's songs were
     * read). The value it already holds counts; {@code onValue} must not touch the screen.
     */
    public static <T> void observeFirst(@NonNull LiveData<T> source, @NonNull Consumer<T> onValue) {
        source.observeForever(new Observer<T>() {
            @Override
            public void onChanged(T value) {
                source.removeObserver(this);
                onValue.accept(value);
            }
        });
    }

    private static final class AnswerObserver<T> implements Observer<T> {
        private final LiveData<T> source;
        private final Consumer<T> onAnswer;
        private final T placeholder;
        // LiveData first hands a new observer its current value: at once when observed forever or
        // with an active owner, otherwise when the owner becomes active. Only that first delivery
        // can be the placeholder, so a later one is the answer even when it equals the placeholder
        // (a null answer to a request whose placeholder is null). isInitialized, not a null check:
        // new MutableLiveData<>(null) holds a null placeholder.
        private boolean placeholderPending;

        AnswerObserver(LiveData<T> source, Consumer<T> onAnswer) {
            this.source = source;
            this.onAnswer = onAnswer;
            this.placeholderPending = source.isInitialized();
            this.placeholder = source.getValue();
        }

        @Override
        public void onChanged(T value) {
            if (placeholderPending) {
                placeholderPending = false;
                // An owner that became active only after the answer came gets the answer first.
                // A null answer to a null placeholder can't be told apart then, and is skipped.
                if (value == placeholder) return;
            }
            source.removeObserver(this);
            onAnswer.accept(value);
        }
    }
}
