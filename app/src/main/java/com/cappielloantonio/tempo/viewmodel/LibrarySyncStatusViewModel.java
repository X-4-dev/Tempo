package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryCounts;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SyncStateRow;

import java.util.function.Consumer;

/**
 * The local library's sync state and size, read off the main thread, for the pages that show them
 * (code health UI-C6: fragments don't query the library's DAOs). Each read answers on the main thread.
 */
public class LibrarySyncStatusViewModel extends AndroidViewModel {
    /** The sync state, with the library's counts. */
    public static final class Snapshot {
        @Nullable
        public final SyncStateRow state;
        @Nullable
        public final LibraryCounts counts;

        Snapshot(@Nullable SyncStateRow state, @Nullable LibraryCounts counts) {
            this.state = state;
            this.counts = counts;
        }
    }

    public LibrarySyncStatusViewModel(@NonNull Application application) {
        super(application);
    }

    /** The signed-in library's state and counts; {@code onResult} gets null with no library open, or a failed read. */
    public void readSnapshot(@NonNull Consumer<Snapshot> onResult) {
        LibraryDatabase db = LocalLibrary.get().database();
        if (db == null) {
            onResult.accept(null);
            return;
        }
        LocalLibrary.get().read(() -> new Snapshot(db.syncDao().state(), db.browseDao().counts()), onResult, () -> onResult.accept(null));
    }

    /** The signed-in library's state, null before a first sync; {@code onNone} with no library open, or a failed read. */
    public void readState(@NonNull Consumer<SyncStateRow> onResult, @NonNull Runnable onNone) {
        LibraryDatabase db = LocalLibrary.get().database();
        if (db == null) {
            onNone.run();
            return;
        }
        LocalLibrary.get().read(() -> db.syncDao().state(), onResult, onNone);
    }

    /** As {@link #readState(Consumer, Runnable)}, for that login's library; nothing is called if it can't be opened. */
    public void readState(@NonNull String serverId, @NonNull String user, @NonNull Consumer<SyncStateRow> onResult, @NonNull Runnable onFailure) {
        LibraryDatabase db = LocalLibrary.get().databaseFor(serverId, user);
        if (db == null) return;
        LocalLibrary.get().read(() -> db.syncDao().state(), onResult, onFailure);
    }
}
