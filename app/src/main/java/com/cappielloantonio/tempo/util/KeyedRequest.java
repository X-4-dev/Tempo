package com.cappielloantonio.tempo.util;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One request kept for one key, such as the album or artist a page shows, so that redrawing the
 * page or coming back to it doesn't ask again. The request is sent again for a new key, or when its
 * answer isn't worth keeping: by default a null one, which every read answers when it couldn't load
 * (code health DATA-1). Every read answers, so one still unanswered is waited for, not resent.
 *
 * A repository LiveData may start out holding a placeholder (an empty list); until that is
 * replaced the request counts as unanswered. Answers are always new objects.
 */
public final class KeyedRequest<T> {
    private final Predicate<T> keep;

    private Object key;
    private LiveData<T> request;
    private boolean hadPlaceholder;
    private T placeholder;

    public KeyedRequest() {
        this(Objects::nonNull);
    }

    /** @param keep whether an answer is kept; one that isn't is asked for again on the next read */
    public KeyedRequest(Predicate<T> keep) {
        this.keep = keep;
    }

    /** The request for {@code key}: the one kept, or a new one from {@code send}. */
    public LiveData<T> get(Object key, Supplier<LiveData<T>> send) {
        if (request == null || !Objects.equals(this.key, key) || needsResend()) {
            this.key = key;
            request = send.get();
            hadPlaceholder = request.isInitialized();
            placeholder = request.getValue();
        }

        return request;
    }

    /** The answer kept for {@code key}, or null while there is none. */
    @Nullable
    public T answer(Object key) {
        if (request == null || !Objects.equals(this.key, key) || !answered()) return null;
        return request.getValue();
    }

    // A placeholder must not be null: a null answer couldn't be told from it
    private boolean answered() {
        return request.isInitialized() && (!hadPlaceholder || request.getValue() != placeholder);
    }

    private boolean needsResend() {
        return answered() && !keep.test(request.getValue());
    }
}
