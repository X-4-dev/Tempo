package com.cappielloantonio.tempo.util;

import android.os.Handler;

/**
 * Runs {@code tick} every {@code intervalMs} while told playback is on, with at most one tick
 * pending at any time, and none after {@link #stop()}. For a progress bar that follows the player.
 * The mini player used to make a new handler and a new self-reposting runnable on every start and
 * cancel only the newest, so earlier chains kept ticking in the background (code health UI-C1).
 */
public final class ProgressTicker {
    private final Handler handler;
    private final long intervalMs;
    private final Runnable tick;
    private final Runnable repeating = new Runnable() {
        @Override
        public void run() {
            tick.run();
            handler.postDelayed(this, intervalMs);
        }
    };

    public ProgressTicker(Handler handler, long intervalMs, Runnable tick) {
        this.handler = handler;
        this.intervalMs = intervalMs;
        this.tick = tick;
    }

    /** Ticks from {@code intervalMs} from now while {@code isPlaying}; stops ticking otherwise. */
    public void playing(boolean isPlaying) {
        handler.removeCallbacks(repeating);
        if (isPlaying) handler.postDelayed(repeating, intervalMs);
    }

    /** No more ticks until {@link #playing(boolean)} says playback is on again. */
    public void stop() {
        handler.removeCallbacks(repeating);
    }
}
