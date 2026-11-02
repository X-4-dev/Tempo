package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;

/**
 * A read of the local copy into a LiveData, under the rule every read follows (SubsonicCallbacks):
 * it answers once, with the query's answer, and null when the read fails. About twenty reads spelled
 * this out each, and had drifted: on failure some answered an empty list, some null, some nothing,
 * which left their screens loading for good (code health DATA-1b).
 */
final class LocalQuery {
    private LocalQuery() {}

    interface Query<T> {
        /**
         * Runs on the library's read thread.
         *
         * @param libraryFilter the music library chosen in the app, or null for all
         */
        T run(LibraryDatabase db, @Nullable Integer libraryFilter);
    }

    /**
     * Reads {@code query} once the {@code needs} are synced.
     *
     * @param whenNotReady the answer before then (or with no library): usually an empty list, "none yet"
     */
    static <T> MutableLiveData<T> load(Query<T> query, @Nullable T whenNotReady, Stage... needs) {
        MutableLiveData<T> out = new MutableLiveData<>();
        into(out, query, whenNotReady, needs);
        return out;
    }

    /** As {@link #load}, into a LiveData the caller made (one with a placeholder). */
    static <T> void into(MutableLiveData<T> out, Query<T> query, @Nullable T whenNotReady, Stage... needs) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null;
        for (Stage stage : needs) ready = ready && library.isReady(stage);
        Integer libraryFilter = ready ? library.libraryFilter() : null;
        boolean run = ready;

        library.read(() -> run ? query.run(db, libraryFilter) : whenNotReady, out::setValue, () -> out.setValue(null));
    }
}
