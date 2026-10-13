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
     * not lost when the view that asked is destroyed before it answers.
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

    private static final class AnswerObserver<T> implements Observer<T> {
        private final LiveData<T> source;
        private final Consumer<T> onAnswer;
        private final boolean hasPlaceholder;
        private final T placeholder;

        AnswerObserver(LiveData<T> source, Consumer<T> onAnswer) {
            this.source = source;
            this.onAnswer = onAnswer;
            // isInitialized, not a null check: a source built with new MutableLiveData<>(null) holds
            // a null placeholder, which would otherwise be taken for the answer.
            this.hasPlaceholder = source.isInitialized();
            this.placeholder = source.getValue();
        }

        @Override
        public void onChanged(T value) {
            if (hasPlaceholder && value == placeholder) return;
            source.removeObserver(this);
            onAnswer.accept(value);
        }
    }
}
