package com.cappielloantonio.tempo.util;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.Observer;

import java.util.function.Supplier;

/**
 * A section of a page held by its view model (code health VM-5): the list on show, how to ask for it
 * and whether it must be asked for again. The view model takes no LifecycleOwner: the page observes
 * this, and a request's answers reach it only while the page does, as they did when the view model
 * observed the request with the page's owner. An answer that comes while no page is showing is
 * kept by the request and delivered when one observes again.
 *
 * Each request replaces the one before it, so an older answer can't overwrite a newer one, whichever
 * comes back first.
 */
public final class Section<T> extends MediatorLiveData<T> {
    @Nullable
    private final Supplier<LiveData<T>> request;
    @Nullable
    private final MusicFolderScope scope;
    @Nullable
    private LiveData<?> source;
    private boolean stale;

    /** Filled through {@link #show}. */
    public Section() {
        this(null, null);
    }

    /** Filled through {@link #show}; {@link #setter} drops an answer for a music library left since. */
    public Section(@Nullable MusicFolderScope scope) {
        this(null, scope);
    }

    public Section(@NonNull Supplier<LiveData<T>> request) {
        this(request, null);
    }

    public Section(@Nullable Supplier<LiveData<T>> request, @Nullable MusicFolderScope scope) {
        this.request = request;
        this.scope = scope;
    }

    /**
     * Whether the content must be asked for: never answered, couldn't be loaded (null: asked again
     * on the next visit), or stale since {@link #markStale}. Clears the stale mark.
     */
    @MainThread
    public boolean needed() {
        boolean wasStale = stale;
        stale = false;
        return wasStale || getValue() == null;
    }

    /** Sends the request if {@link #needed}; returns this, for the page to observe. */
    @MainThread
    @NonNull
    public Section<T> ask() {
        if (needed()) refresh();
        return this;
    }

    /** Sends the request now; what's on show stays until its answer replaces it. */
    @MainThread
    public void refresh() {
        if (request == null) throw new IllegalStateException("This section is filled through show()");
        show(request.get(), setter());
    }

    /** The content was read under a music library left since: read again on the next ask. */
    @MainThread
    public void markStale() {
        stale = true;
    }

    /** A section read again in place is no longer stale: the next visit doesn't read it a second time. */
    @MainThread
    public void clearStale() {
        stale = false;
    }

    /** Follows {@code answers} instead of the request before it, handing each value to {@code onAnswer}. */
    @MainThread
    public <S> void show(@NonNull LiveData<S> answers, @NonNull Observer<? super S> onAnswer) {
        if (source != null) removeSource(source);
        source = answers;
        addSource(answers, onAnswer);
    }

    /** Stores an answer here, unless the music library has changed since this was called. */
    @MainThread
    @NonNull
    public Observer<T> setter() {
        return scope != null ? scope.setIfCurrent(this) : this::setValue;
    }
}
