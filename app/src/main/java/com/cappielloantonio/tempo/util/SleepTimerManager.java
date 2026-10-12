package com.cappielloantonio.tempo.util;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Player;

import com.cappielloantonio.tempo.App;

import java.util.Locale;

/**
 * The sleep timer (Tempus #617, #730): a countdown, or "end of track" (stop after the current
 * song), that fades the music out and pauses. One instance per process, on the main thread.
 *
 * The app and the playback service share the process, so the player screen starts and cancels
 * the timer here directly and the service (BasePlaybackService) does the fading and pausing, with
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

    /** How long the volume takes to fade out. */
    static final long FADE_DURATION_MS = 10_000L;
    /** Volume steps in the fade. */
    static final int FADE_STEPS = 40;

    private static SleepTimerManager instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable scheduledTick;
    private Runnable fadeStep;
    // The player being faded and its volume before the fade, to restore if the fade is stopped
    @Nullable
    private Player fadePlayer;
    private float fadeStartVolume = 1f;
    private Runnable endOfTrackPoller;

    private long endTimeMs = 0;
    private boolean active = false;
    private boolean endOfTrack = false;

    @Nullable
    private TickListener tickListener;
    @Nullable
    private ServiceActionListener serviceActionListener;

    private SleepTimerManager() {
        restoreFromPreferences();
    }

    public static SleepTimerManager getInstance() {
        if (instance == null) {
            instance = new SleepTimerManager();
        }
        return instance;
    }

    /** Starts (or restarts) a countdown of the given minutes. */
    public void startTimer(int minutes) {
        cancelInternal();
        endTimeMs = System.currentTimeMillis() + minutes * 60_000L;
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
        return formatRemaining(Math.max(0, endTimeMs - System.currentTimeMillis()));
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
     * puts the volume back. Starts from the player's current volume (ReplayGain sets it), and
     * restores that, not full volume.
     */
    public void startFadeOutThenPause(Player player) {
        stopFade();
        final float startVolume = player.getVolume();
        final long stepMs = FADE_DURATION_MS / FADE_STEPS;

        fadePlayer = player;
        fadeStartVolume = startVolume;
        fadeStep = new Runnable() {
            int step = 0;

            @Override
            public void run() {
                step++;
                player.setVolume(fadeVolume(startVolume, step, FADE_STEPS));
                if (step < FADE_STEPS) {
                    handler.postDelayed(this, stepMs);
                } else {
                    fadeStep = null;
                    fadePlayer = null;
                    cancelTimer();
                    player.pause();
                    handler.postDelayed(() -> player.setVolume(startVolume), 300);
                }
            }
        };
        handler.post(fadeStep);
    }

    /** The volume after [step] of [steps], fading linearly from [startVolume] to zero. */
    static float fadeVolume(float startVolume, int step, int steps) {
        return Math.max(0f, startVolume * (1f - (float) step / steps));
    }

    /**
     * While end of track is armed, checks the position every 500 ms and starts the fade when
     * {@link #FADE_DURATION_MS} or less of the song is left.
     */
    public void armEndOfTrackFadePoller(Player player) {
        stopEndOfTrackPoller();

        endOfTrackPoller = new Runnable() {
            @Override
            public void run() {
                if (!isEndOfTrack()) return;

                long duration = player.getDuration();
                if (duration > 0 && duration != C.TIME_UNSET) {
                    long remaining = duration - player.getCurrentPosition();
                    if (remaining >= 1 && remaining <= FADE_DURATION_MS) {
                        endOfTrackPoller = null;
                        startFadeOutThenPause(player);
                        return;
                    }
                }
                handler.postDelayed(this, 500);
            }
        };
        handler.post(endOfTrackPoller);
    }

    /** The service's player is going away: stop watching and fading it (the timer itself stays). */
    public void detachPlayer() {
        stopEndOfTrackPoller();
        stopFade();
    }

    public void stopEndOfTrackPoller() {
        if (endOfTrackPoller != null) {
            handler.removeCallbacks(endOfTrackPoller);
            endOfTrackPoller = null;
        }
    }

    // -------------------------------------------------------------------------
    // Internal
    // -------------------------------------------------------------------------

    /** Stops a fade in progress and puts the volume back where it started. */
    private void stopFade() {
        if (fadeStep != null) {
            handler.removeCallbacks(fadeStep);
            fadeStep = null;
        }
        if (fadePlayer != null) {
            fadePlayer.setVolume(fadeStartVolume);
            fadePlayer = null;
        }
    }

    private void cancelInternal() {
        active = false;
        endOfTrack = false;
        endTimeMs = 0;
        if (scheduledTick != null) {
            handler.removeCallbacks(scheduledTick);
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

            if (endTimeMs - System.currentTimeMillis() <= 0) {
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
        handler.postDelayed(scheduledTick, 1000);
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

        if (savedEndOfTrack) {
            endOfTrack = true;
            active = true;
        } else if (savedEndTime > System.currentTimeMillis()) {
            endTimeMs = savedEndTime;
            active = true;
            scheduleNextTick();
        } else {
            // Ran out while the process was dead
            clearPersistedState();
        }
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
