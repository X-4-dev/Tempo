package com.cappielloantonio.tempo.util;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.C;
import androidx.media3.common.Player;

import com.cappielloantonio.tempo.App;

import java.util.Locale;

/**
 * The sleep timer (Tempus #617, #730): a countdown, or "end of track" (stop after the current
 * song), that fades the music out and pauses. One instance per process, on the main thread.
 *
 * The app and the playback service share the process, so the player screen starts and cancels
 * the timer here directly and the service (MediaService) does the fading and pausing, with
 * or without the screen. The state is saved, so a timer survives the process being killed: a
 * countdown resumes from its wall-clock end time.
 */
public class SleepTimerManager {

    /** The player screen: called every second while counting down, and when the state changes. */
    public interface TickListener {
        void onTick();
    }

    /** The playback service: does the fade and pause against its live player. */
    public interface ServiceActionListener {
        /** The countdown reached zero. */
        void onExpired();

        /** End of track was armed: watch the current song's position. */
        void onEndOfTrackArmed();
    }

    private static final String PREF_END_TIME_MS = "sleep_timer_end_time_ms";
    private static final String PREF_END_OF_TRACK = "sleep_timer_end_of_track";

    /**
     * How long an armed "end of track" survives the process being killed. Without a limit it came
     * back whenever the app next started, maybe days later, and stopped the first song played.
     */
    static final long END_OF_TRACK_RESTORE_WINDOW_MS = 3 * 60 * 60 * 1000L;

    static final int RESTORE_NONE = 0;
    static final int RESTORE_COUNTDOWN = 1;
    static final int RESTORE_END_OF_TRACK = 2;

    /** How long the volume takes to fade out. */
    static final long FADE_DURATION_MS = 10_000L;
    /** Volume steps in the fade. */
    static final int FADE_STEPS = 40;

    /** Where the timer's delayed work runs and what time it is: the main thread and the wall clock. */
    public interface Scheduler {
        void postDelayed(Runnable task, long delayMs);

        void remove(Runnable task);

        long now();
    }

    private static final class MainThread implements Scheduler {
        private final Handler handler = new Handler(Looper.getMainLooper());

        @Override
        public void postDelayed(Runnable task, long delayMs) {
            handler.postDelayed(task, delayMs);
        }

        @Override
        public void remove(Runnable task) {
            handler.removeCallbacks(task);
        }

        @Override
        public long now() {
            return System.currentTimeMillis();
        }
    }

    private static SleepTimerManager instance;

    private final Scheduler scheduler;
    private Runnable scheduledTick;
    private Runnable fadeStep;
    // Puts the volume back if the fade is stopped early
    @Nullable
    private Runnable fadeRestore;
    // Puts the volume back 300 ms after a finished fade has paused
    @Nullable
    private Runnable pendingRestore;
    private Runnable endOfTrackPoller;

    private long endTimeMs = 0;
    private boolean active = false;
    private boolean endOfTrack = false;

    @Nullable
    private TickListener tickListener;
    @Nullable
    private ServiceActionListener serviceActionListener;

    SleepTimerManager(Scheduler scheduler) {
        this.scheduler = scheduler;
        restoreFromPreferences();
    }

    public static SleepTimerManager getInstance() {
        if (instance == null) {
            instance = new SleepTimerManager(new MainThread());
        }
        return instance;
    }

    /** Starts (or restarts) a countdown of the given minutes. */
    public void startTimer(int minutes) {
        cancelInternal();
        endTimeMs = scheduler.now() + minutes * 60_000L;
        active = true;
        persistState();
        notifyTick();
        scheduleNextTick();
    }

    /** Arms "stop after this song". */
    public void startEndOfTrack() {
        cancelInternal();
        endOfTrack = true;
        active = true;
        // Not a countdown: saved as the time after which a restart no longer restores it
        endTimeMs = scheduler.now() + END_OF_TRACK_RESTORE_WINDOW_MS;
        persistState();
        notifyTick();
        if (serviceActionListener != null) serviceActionListener.onEndOfTrackArmed();
    }

    /** Cancels the timer, and any fade in progress. Safe to call when nothing is running. */
    public void cancelTimer() {
        cancelInternal();
        notifyTick();
    }

    public boolean isActive() {
        return active;
    }

    public boolean isEndOfTrack() {
        return active && endOfTrack;
    }

    /** The countdown's time left as "M:SS"; empty when there's no countdown. */
    public String getRemainingFormatted() {
        if (!active || endOfTrack) return "";
        return formatRemaining(Math.max(0, endTimeMs - scheduler.now()));
    }

    static String formatRemaining(long ms) {
        // Rounded up, so the label reads 0:01 (not 0:00) in the last second
        long seconds = (ms + 999) / 1000;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** Attaches the player screen; it is told the current state at once. Pass null in onStop. */
    public void setTickListener(@Nullable TickListener listener) {
        this.tickListener = listener;
        if (listener != null) listener.onTick();
    }

    /** Attaches the playback service; pass null when it is destroyed. */
    public void setServiceActionListener(@Nullable ServiceActionListener listener) {
        this.serviceActionListener = listener;
    }

    // -------------------------------------------------------------------------
    // Fade-out and end-of-track (driven by the service)
    // -------------------------------------------------------------------------

    /**
     * Lowers the volume to zero over {@link #FADE_DURATION_MS}, then cancels the timer, pauses and
     * puts the starting volume back.
     */
    public void startFadeOutThenPause(Player player) {
        stopFade();
        // The last fade's volume first, or this one would start from (and put back) zero
        if (pendingRestore != null) {
            Runnable restore = pendingRestore;
            scheduler.remove(restore);
            restore.run();
        }
        final float startVolume = player.getVolume();
        final long stepMs = FADE_DURATION_MS / FADE_STEPS;
        final Runnable restore = () -> player.setVolume(startVolume);

        fadeRestore = restore;
        fadeStep = new Runnable() {
            int step = 0;

            @Override
            public void run() {
                step++;
                player.setVolume(fadeVolume(startVolume, step, FADE_STEPS));
                if (step < FADE_STEPS) {
                    scheduler.postDelayed(this, stepMs);
                } else {
                    fadeStep = null;
                    fadeRestore = null;
                    cancelTimer();
                    player.pause();
                    pendingRestore = () -> {
                        pendingRestore = null;
                        restore.run();
                    };
                    scheduler.postDelayed(pendingRestore, 300);
                }
            }
        };
        scheduler.postDelayed(fadeStep, 0);
    }

    /** The volume after [step] of [steps], fading linearly from [startVolume] to zero. */
    static float fadeVolume(float startVolume, int step, int steps) {
        return Math.max(0f, startVolume * (1f - (float) step / steps));
    }

    /**
     * While end of track is armed, checks the position every 500 ms and starts the fade when
     * {@link #FADE_DURATION_MS} or less of the song is left, in real time at the current speed.
     */
    public void armEndOfTrackFadePoller(Player player) {
        stopEndOfTrackPoller();

        endOfTrackPoller = new Runnable() {
            @Override
            public void run() {
                if (!isEndOfTrack()) return;

                long duration = player.getDuration();
                if (duration > 0 && duration != C.TIME_UNSET) {
                    long remaining = realTimeLeftMs(duration, player.getCurrentPosition(), player.getPlaybackParameters().speed);
                    if (remaining >= 1 && remaining <= FADE_DURATION_MS) {
                        endOfTrackPoller = null;
                        startFadeOutThenPause(player);
                        return;
                    }
                }
                scheduler.postDelayed(this, 500);
            }
        };
        scheduler.postDelayed(endOfTrackPoller, 0);
    }

    /**
     * Wall-clock time left in a song: faster playback leaves less (1.5x turns 15 s of song into
     * 10 s), so the fade starts in time to end with the song.
     */
    static long realTimeLeftMs(long durationMs, long positionMs, float speed) {
        long left = durationMs - positionMs;
        return speed > 0f ? (long) (left / speed) : left;
    }

    /** The service's player is going away: stop watching and fading it (the timer itself stays). */
    public void detachPlayer() {
        stopEndOfTrackPoller();
        stopFade();
        // A finished fade's volume restore would otherwise reach the released player
        if (pendingRestore != null) {
            scheduler.remove(pendingRestore);
            pendingRestore = null;
        }
    }

    public void stopEndOfTrackPoller() {
        if (endOfTrackPoller != null) {
            scheduler.remove(endOfTrackPoller);
            endOfTrackPoller = null;
        }
    }

    // -------------------------------------------------------------------------
    // Internal
    // -------------------------------------------------------------------------

    /** Stops a fade in progress and puts the volume back. */
    private void stopFade() {
        if (fadeStep != null) {
            scheduler.remove(fadeStep);
            fadeStep = null;
        }
        if (fadeRestore != null) {
            Runnable restore = fadeRestore;
            fadeRestore = null;
            restore.run();
        }
    }

    /** Whether a fade is lowering the volume. */
    @VisibleForTesting
    boolean isFading() {
        return fadeStep != null;
    }

    private void cancelInternal() {
        active = false;
        endOfTrack = false;
        endTimeMs = 0;
        if (scheduledTick != null) {
            scheduler.remove(scheduledTick);
            scheduledTick = null;
        }
        stopEndOfTrackPoller();
        stopFade();
        clearPersistedState();
    }

    private void notifyTick() {
        if (tickListener != null) tickListener.onTick();
    }

    private void scheduleNextTick() {
        scheduledTick = () -> {
            if (!active || endOfTrack) return;

            if (endTimeMs - scheduler.now() <= 0) {
                // Stays active through the fade, so the screen shows it until the music stops
                scheduledTick = null;
                if (serviceActionListener != null) {
                    serviceActionListener.onExpired();
                } else {
                    cancelTimer();
                }
            } else {
                scheduleNextTick();
            }
            notifyTick();
        };
        scheduler.postDelayed(scheduledTick, 1000);
    }

    // -------------------------------------------------------------------------
    // Persistence (survives the process being killed)
    // -------------------------------------------------------------------------

    private void persistState() {
        SharedPreferences prefs = getPrefs();
        if (prefs == null) return;
        prefs.edit()
                .putLong(PREF_END_TIME_MS, endTimeMs)
                .putBoolean(PREF_END_OF_TRACK, endOfTrack)
                .apply();
    }

    private void clearPersistedState() {
        SharedPreferences prefs = getPrefs();
        if (prefs == null) return;
        prefs.edit()
                .remove(PREF_END_TIME_MS)
                .remove(PREF_END_OF_TRACK)
                .apply();
    }

    private void restoreFromPreferences() {
        SharedPreferences prefs = getPrefs();
        if (prefs == null) return;

        boolean savedEndOfTrack = prefs.getBoolean(PREF_END_OF_TRACK, false);
        long savedEndTime = prefs.getLong(PREF_END_TIME_MS, 0);

        switch (restoredMode(savedEndOfTrack, savedEndTime, scheduler.now())) {
            case RESTORE_END_OF_TRACK:
                endOfTrack = true;
                endTimeMs = savedEndTime;
                active = true;
                break;
            case RESTORE_COUNTDOWN:
                endTimeMs = savedEndTime;
                active = true;
                scheduleNextTick();
                break;
            default:
                // Ran out while the process was dead (or none was set)
                clearPersistedState();
        }
    }

    /** What a saved timer comes back as at [now]: either mode only until its saved end time. */
    static int restoredMode(boolean savedEndOfTrack, long savedEndTime, long now) {
        if (savedEndTime <= now) return RESTORE_NONE;
        return savedEndOfTrack ? RESTORE_END_OF_TRACK : RESTORE_COUNTDOWN;
    }

    @Nullable
    private SharedPreferences getPrefs() {
        try {
            return App.getInstance().getPreferences();
        } catch (Exception e) {
            return null;
        }
    }
}
