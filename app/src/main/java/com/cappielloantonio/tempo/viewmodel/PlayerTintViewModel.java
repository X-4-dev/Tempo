package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.util.AppExecutors;
import android.app.Application;
import android.graphics.Bitmap;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.FutureTarget;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.ui.player.CoverTint;
import com.cappielloantonio.tempo.ui.player.PlayerColors;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * The tinted player's colours (UI refresh §4), shared by its pages and the activity's system bars:
 * read from the current song's cover, Indigo without one. Only the latest song's answer is kept.
 */
public class PlayerTintViewModel extends AndroidViewModel {
    private static final String TAG = "PlayerTintViewModel";
    // Small enough to read fast; the quantizer needs no more
    private static final int SIZE = 64;
    private static final long LOAD_TIMEOUT_SECONDS = 10;

    /** The pixels of a cover, or null when it can't be had. Called off the main thread. */
    public interface CoverLoader {
        @Nullable
        int[] pixels(String coverArtId);
    }

    private final MutableLiveData<PlayerColors> colors = new MutableLiveData<>();
    private final Executor executor;
    private final CoverLoader loader;
    private final BooleanSupplier dataSaving;
    private final AtomicInteger generation = new AtomicInteger();

    private String lastCover;
    private Boolean lastDark;

    public PlayerTintViewModel(@NonNull Application application) {
        // One lane for every player screen, where each view model started a thread of its own
        this(application, AppExecutors.serial("player-tint"), id -> glidePixels(application, id), Preferences::isDataSavingMode);
    }

    @VisibleForTesting
    PlayerTintViewModel(@NonNull Application application, Executor executor, CoverLoader loader, BooleanSupplier dataSaving) {
        super(application);
        this.executor = executor;
        this.loader = loader;
        this.dataSaving = dataSaving;
    }

    @NonNull
    public LiveData<PlayerColors> getColors() {
        return colors;
    }

    /** The current song's cover changed (or the theme did): work out its colours. */
    public void onCover(@Nullable String coverArtId, boolean dark) {
        if (Objects.equals(coverArtId, lastCover) && Objects.equals(lastDark, dark) && colors.getValue() != null) return;
        lastCover = coverArtId;
        lastDark = dark;

        int current = generation.incrementAndGet();
        executor.execute(() -> {
            // Skipped past before its turn came: no download for a song no longer playing
            if (current != generation.get()) return;
            // Covers are off in data saving mode, so the player stays Indigo
            int[] pixels = coverArtId != null && !dataSaving.getAsBoolean() ? loader.pixels(coverArtId) : null;
            int source = pixels != null && pixels.length > 0 ? CoverTint.sourceColor(pixels) : CoverTint.FALLBACK;
            PlayerColors result = CoverTint.colors(source, dark);
            // A newer song asked meanwhile: its answer is the one to show
            if (current == generation.get()) colors.postValue(result);
        });
    }

    private static int[] glidePixels(Application application, String coverArtId) {
        FutureTarget<Bitmap> target = Glide.with(application).asBitmap().load(com.cappielloantonio.tempo.util.MediaUrls.cover(coverArtId, SIZE, true)).submit(SIZE, SIZE);
        try {
            // A slow server leaves the player in the last colours rather than holding the next song's back
            Bitmap bitmap = target.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
            bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
            return pixels;
        } catch (Exception e) {
            Log.w(TAG, "No cover colours for " + coverArtId, e);
            return null;
        } finally {
            Glide.with(application).clear(target);
        }
    }

    @Override
    protected void onCleared() {
        // The lane is shared with the next player screen's model (AppExecutors.serial), so it is not
        // shut down here: that broke the next activity's player (EP-3). Work still queued is skipped.
        generation.incrementAndGet();
        super.onCleared();
    }
}
