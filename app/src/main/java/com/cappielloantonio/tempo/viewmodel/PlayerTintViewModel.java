package com.cappielloantonio.tempo.viewmodel;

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
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.ui.player.CoverTint;
import com.cappielloantonio.tempo.ui.player.PlayerColors;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The tinted player's colours (UI refresh §4), shared by its pages and the activity's system bars:
 * read from the current song's cover, Indigo without one. Only the latest song's answer is kept.
 */
public class PlayerTintViewModel extends AndroidViewModel {
    private static final String TAG = "PlayerTintViewModel";
    // Small enough to read fast; the quantizer needs no more
    private static final int SIZE = 64;

    /** The pixels of a cover, or null when it can't be had. Called off the main thread. */
    public interface CoverLoader {
        @Nullable
        int[] pixels(String coverArtId);
    }

    private final MutableLiveData<PlayerColors> colors = new MutableLiveData<>();
    private final Executor executor;
    private final CoverLoader loader;
    private final AtomicInteger generation = new AtomicInteger();

    private String lastCover;
    private Boolean lastDark;

    public PlayerTintViewModel(@NonNull Application application) {
        this(application, Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "PlayerTint");
            thread.setDaemon(true);
            return thread;
        }), id -> glidePixels(application, id));
    }

    @VisibleForTesting
    PlayerTintViewModel(@NonNull Application application, Executor executor, CoverLoader loader) {
        super(application);
        this.executor = executor;
        this.loader = loader;
    }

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
            int[] pixels = coverArtId != null ? loader.pixels(coverArtId) : null;
            int source = pixels != null && pixels.length > 0 ? CoverTint.sourceColor(pixels) : CoverTint.FALLBACK;
            PlayerColors result = CoverTint.colors(source, dark);
            // A newer song asked meanwhile: its answer is the one to show
            if (current == generation.get()) colors.postValue(result);
        });
    }

    private static int[] glidePixels(Application application, String coverArtId) {
        try {
            Bitmap bitmap = Glide.with(application).asBitmap().load(CustomGlideRequest.createUrl(coverArtId, SIZE)).submit(SIZE, SIZE).get();
            int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
            bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
            return pixels;
        } catch (Exception e) {
            Log.w(TAG, "No cover colours for " + coverArtId, e);
            return null;
        }
    }
}
